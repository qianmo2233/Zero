package dev.akinova.zero.ultraft;

import com.destroystokyo.paper.event.inventory.PrepareResultEvent;
import dev.akinova.zero.api.item.Recipes;
import io.papermc.paper.event.player.PlayerStonecutterRecipeSelectEvent;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.view.StonecutterView;

final class PlayerStations implements Listener {
    private final Stations stations;
    private final Map<UUID, Preview> previews = new ConcurrentHashMap<>();

    PlayerStations(Stations stations) {
        this.stations = stations;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void crafting(PrepareItemCraftEvent event) {
        if (event.getView().getPlayer() instanceof Player player) {
            CraftingInventory grid = event.getInventory();
            prepare(player, event.getRecipe(), grid.getMatrix(), grid.getResult(), grid::setResult);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void other(PrepareResultEvent event) {
        if (!(event.getView().getPlayer() instanceof Player player)) return;
        if (event.getInventory() instanceof SmithingInventory smith) {
            prepare(
                    player,
                    smith.getRecipe(),
                    smithInputs(smith),
                    event.getResult(),
                    event::setResult);
        } else if (event.getView() instanceof StonecutterView stone) {
            var recipe = stoneRecipe(stone);
            var selected = stations.find(recipe);
            prepare(
                    player,
                    recipe,
                    new ItemStack[] {stone.getTopInventory().getInputItem()},
                    selected == null ? event.getResult() : selected.result(),
                    event::setResult);
        }
    }

    // Paper fires selection before installing the selected native result. Recheck the
    // view, selection and active registration on the player's thread after that write.
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void selected(PlayerStonecutterRecipeSelectEvent event) {
        Player player = event.getPlayer();
        previews.remove(player.getUniqueId());
        var active = stations.find(event.getStonecuttingRecipe());
        if (active == null) return;
        var inventory = event.getStonecutterInventory();
        player.getScheduler()
                .run(
                        stations.plugin,
                        task -> {
                            if (!(player.getOpenInventory() instanceof StonecutterView view)
                                    || !view.getTopInventory().equals(inventory)
                                    || stations.find(stoneRecipe(view)) != active) return;
                            prepare(
                                    player,
                                    stoneRecipe(view),
                                    new ItemStack[] {inventory.getInputItem()},
                                    active.result(),
                                    inventory::setResult);
                            player.updateInventory();
                        },
                        null);
    }

    private void prepare(
            Player player,
            Recipe recipe,
            ItemStack[] input,
            ItemStack base,
            Consumer<ItemStack> show) {
        previews.remove(player.getUniqueId());
        var active = stations.find(recipe);
        if (active == null || Stock.empty(base)) return;
        try {
            Craft craft = Craft.compute(active, player.getWorld(), player, input, base);
            if (craft != null) {
                previews.put(
                        player.getUniqueId(),
                        new Preview(active, base.clone(), craft.output().clone()));
                show.accept(craft.output());
                return;
            }
        } catch (RuntimeException ex) {
            stations.failed("preview", ex);
        }
        show.accept(null);
    }

    @EventHandler
    public void close(InventoryCloseEvent event) {
        previews.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void click(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)
                || event.getSlotType() != InventoryType.SlotType.RESULT
                || event.getClickedInventory() != event.getView().getTopInventory()) return;
        Inventory top = event.getView().getTopInventory();
        Recipe recipe;
        ItemStack[] grid;
        Consumer<ItemStack[]> update;
        if (top instanceof CraftingInventory table) {
            recipe = event instanceof CraftItemEvent craft ? craft.getRecipe() : table.getRecipe();
            grid = table.getMatrix();
            update = table::setMatrix;
        } else if (top instanceof SmithingInventory smith) {
            recipe = smith.getRecipe();
            grid = smithInputs(smith);
            update =
                    items -> {
                        smith.setInputTemplate(items[0]);
                        smith.setInputEquipment(items[1]);
                        smith.setInputMineral(items[2]);
                    };
        } else if (event.getView() instanceof StonecutterView stone) {
            recipe = stoneRecipe(stone);
            grid = new ItemStack[] {stone.getTopInventory().getInputItem()};
            update = items -> stone.getTopInventory().setInputItem(items[0]);
        } else return;
        Preview preview = previews.get(player.getUniqueId());
        Recipes.Active active = stations.find(recipe);
        if (preview == null && active == null) return;
        event.setCancelled(true);
        if (preview == null
                || active != preview.active
                || !preview.output.equals(event.getCurrentItem())) return;
        int target =
                switch (event.getClick()) {
                    case SHIFT_LEFT, SHIFT_RIGHT -> Delivery.SHIFT;
                    case LEFT, RIGHT -> Delivery.CURSOR;
                    case NUMBER_KEY -> event.getHotbarButton();
                    default -> -3;
                };
        if (target < Delivery.CURSOR) return;
        PlayerInventory bag = player.getInventory();
        try {
            Delivery delivery =
                    Delivery.plan(
                            active,
                            player.getWorld(),
                            player,
                            grid,
                            preview.base,
                            preview.output,
                            bag.getStorageContents(),
                            event.getCursor(),
                            target,
                            bag.getMaxStackSize());
            if (delivery.count() == 0) return;
            previews.remove(player.getUniqueId());
            top.setItem(event.getRawSlot(), null);
            update.accept(delivery.grid());
            bag.setStorageContents(delivery.storage());
            if (target == Delivery.CURSOR) event.getView().setCursor(delivery.cursor());
            player.updateInventory();
        } catch (RuntimeException ex) {
            stations.failed("player craft", ex);
        }
    }

    private static ItemStack[] smithInputs(SmithingInventory smith) {
        return new ItemStack[] {
            smith.getInputTemplate(), smith.getInputEquipment(), smith.getInputMineral()
        };
    }

    private static Recipe stoneRecipe(StonecutterView stone) {
        int index = stone.getSelectedRecipeIndex();
        var recipes = stone.getRecipes();
        return index >= 0 && index < recipes.size() ? recipes.get(index) : null;
    }

    private record Preview(Recipes.Active active, ItemStack base, ItemStack output) {}
}
