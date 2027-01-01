package dev.akinova.zero.ultraft;

import dev.akinova.zero.api.item.Recipes;
import java.util.*;
import org.bukkit.Location;
import org.bukkit.block.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;

final class EquipmentStations implements Listener {
    private final Stations stations;

    EquipmentStations(Stations stations) {
        this.stations = stations;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void cook(BlockCookEvent event) {
        Recipes.Active active = stations.find(event.getRecipe());
        if (active == null) return;
        Block block = event.getBlock();
        try {
            var craft =
                    Craft.compute(
                            active,
                            block.getWorld(),
                            null,
                            new ItemStack[] {event.getSource()},
                            event.getResult());
            if (active.spec().kind() == Recipes.Kind.CAMPFIRE) {
                // Paper clears and ejects exactly the slot whose source was supplied. Never
                // guess an index by comparing stacks: several slots can finish in one tick.
                if (craft == null) {
                    event.setResult(event.getSource().clone());
                    return;
                }
                event.setResult(craft.output());
                Location above = block.getLocation().add(.5, 1, .5);
                if (craft.remaining()[0] != null) drop(above, craft.remaining()[0]);
                craft.overflow().forEach(stack -> drop(above, stack));
                return;
            }
            event.setCancelled(true);
            if (craft == null || !(block.getState() instanceof Furnace furnace)) return;
            FurnaceInventory inventory = furnace.getSnapshotInventory();
            if (!event.getSource().equals(inventory.getSmelting())) return;
            var result = new ItemStack[] {Stock.copy(inventory.getResult())};
            if (Stock.insert(result, craft.output(), inventory.getMaxStackSize()) != 0) return;
            inventory.setSmelting(craft.remaining()[0]);
            inventory.setResult(result[0]);
            CookingRecipe<?> recipe = event.getRecipe();
            furnace.setRecipeUsedCount(recipe, furnace.getRecipeUsedCount(recipe.getKey()) + 1);
            furnace.setCookTime((short) 0);
            if (furnace.update(false, false))
                craft.overflow().forEach(item -> drop(block.getLocation().add(.5, 1, .5), item));
        } catch (RuntimeException ex) {
            event.setCancelled(true);
            stations.failed("cooking", ex);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void automatic(CrafterCraftEvent event) {
        var active = stations.find(event.getRecipe());
        if (active == null) return;
        event.setCancelled(true);
        Block block = event.getBlock();
        try {
            if (!(block.getState() instanceof Crafter crafter)) return;
            Inventory source = crafter.getInventory();
            ItemStack[] before = Stock.copy(source.getContents());
            var craft = Craft.compute(active, block.getWorld(), null, before, event.getResult());
            if (craft == null) return;
            String direction =
                    ((org.bukkit.block.data.type.Crafter) block.getBlockData())
                            .getOrientation()
                            .name();
            BlockFace face = BlockFace.valueOf(direction.substring(0, direction.indexOf('_')));
            Block next = block.getRelative(face);
            if (!stations.plugin.getServer().isOwnedByCurrentRegion(next)
                    || !next.getWorld().isChunkLoaded(next.getX() >> 4, next.getZ() >> 4)) return;
            List<ItemStack> eject = new ArrayList<>();
            List<ItemStack> output = new ArrayList<>();
            output.add(craft.output());
            output.addAll(craft.overflow());
            BlockState state = next.getState();
            Inventory destination =
                    state instanceof Container container ? container.getInventory() : null;
            if (destination != null && !safeTarget(destination.getType())) return;
            ItemStack[] target =
                    destination == null ? null : Stock.copy(destination.getStorageContents());
            ItemStack[] original = destination == null ? null : Stock.copy(target);
            for (ItemStack product : output) {
                if (destination == null) {
                    eject.add(product);
                    continue;
                }
                var move = new InventoryMoveItemEvent(source, product.clone(), destination, true);
                if (!move.callEvent()) return;
                ItemStack moved = move.getItem();
                if (!Stock.fits(moved)) return;
                int left =
                        state instanceof Crafter receiver
                                ? Stock.distribute(target, moved, receiver::isSlotDisabled)
                                : Stock.insert(target, moved, destination.getMaxStackSize());
                if (left > 0) eject.add(moved.asQuantity(left));
            }
            if (!Arrays.equals(before, Stock.copy(source.getContents()))) return;
            if (destination != null
                    && !Arrays.equals(original, Stock.copy(destination.getStorageContents())))
                return;
            writeChanges(source, before, craft.remaining());
            if (destination != null) writeChanges(destination, original, target);
            Location mouth =
                    block.getLocation().add(.5, .5, .5).add(face.getDirection().multiply(.75));
            eject.forEach(stack -> drop(mouth, stack));
        } catch (RuntimeException ex) {
            stations.failed("automatic craft", ex);
        }
    }

    // Even setting null in an empty crafter slot re-enables it on Paper. Preserve
    // disabled slots by writing only cells that actually changed.
    static void writeChanges(Inventory inventory, ItemStack[] before, ItemStack[] after) {
        for (int i = 0; i < before.length; i++) {
            if (!Objects.equals(before[i], after[i])) inventory.setItem(i, after[i]);
        }
    }

    private static boolean safeTarget(InventoryType type) {
        return switch (type) {
            case CHEST, BARREL, HOPPER, DISPENSER, DROPPER, CRAFTER -> true;
            default -> false;
        };
    }

    static void drop(Location point, ItemStack stack) {
        point.getWorld().dropItem(point, stack.clone());
    }
}
