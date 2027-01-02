package dev.akinova.zero.ultraft;

import dev.akinova.zero.api.item.Recipes;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Campfire;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;

/** Larger charges live in the real cooking slot, including across chunk saves. */
final class Campfires implements Listener {
    private final Stations stations;

    Campfires(Stations stations) {
        this.stations = stations;
    }

    static int free(Campfire fire) {
        for (int i = 0; i < fire.getSize(); i++) if (Stock.empty(fire.getItem(i))) return i;
        return -1;
    }

    // BlockCookEvent has no slot index. Require a unique due slot, never guess by material.
    static int finished(Campfire fire, ItemStack source) {
        int due = -1;
        for (int i = 0; i < fire.getSize(); i++) {
            if (fire.getCookTime(i) < fire.getCookTimeTotal(i) || !source.equals(fire.getItem(i)))
                continue;
            if (due >= 0) return -1;
            due = i;
        }
        return due;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void insert(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK
                || event.getHand() == null
                || event.getClickedBlock() == null
                || !(event.getClickedBlock().getBlockData()
                        instanceof org.bukkit.block.data.type.Campfire)
                || Stock.empty(event.getItem())
                || event.getPlayer().isSneaking()) return;
        try {
            var block = event.getClickedBlock();
            ItemStack held = event.getItem();
            // Vanilla inserts one. Intercept only custom charges that require more than one.
            NamespacedKey candidate = null;
            for (var entry : stations.recipes.entrySet()) {
                var active = entry.getValue();
                if (active.spec().kind() != Recipes.Kind.CAMPFIRE) continue;
                Cost cost = ((Policy) active.rules()).costs().get('A');
                if (cost != null
                        && cost.minimum() > 1
                        && active.matchers().get('A').test(held.clone())) {
                    candidate = entry.getKey();
                    break;
                }
            }
            if (candidate == null) return;
            var selection =
                    stations.select(
                            (Campfire) block.getState(), candidate, new ItemStack[] {held.clone()});
            if (selection == Selection.PASS || selection == Selection.OTHER_DEVICE) return;
            if (selection == Selection.DENY) {
                event.setCancelled(true);
                return;
            }
            var cost = selection.policy().costs().get('A');
            if (cost == null || cost.minimum() == 1) return;
            event.setCancelled(true);
            var player = event.getPlayer();
            if (player.getGameMode() != GameMode.SURVIVAL
                    && player.getGameMode() != GameMode.CREATIVE) return;
            var fire = (Campfire) block.getState();
            int slot = free(fire);
            if (slot < 0) return;
            var charge = held.asQuantity(cost.minimum());
            if (!stations.work.start(fire, slot, selection, new ItemStack[] {charge})) return;
            if (!selection.unchanged(stations, stations.machines.read(block))
                    || !held.equals(player.getInventory().getItem(event.getHand()))) return;
            fire.setItem(slot, charge);
            fire.setCookTime(slot, 0);
            fire.setCookTimeTotal(slot, selection.active().spec().ticks());
            if (fire.update(false, false) && player.getGameMode() != GameMode.CREATIVE)
                player.getInventory()
                        .setItem(
                                event.getHand(),
                                held.getAmount() == cost.minimum()
                                        ? null
                                        : held.asQuantity(held.getAmount() - cost.minimum()));
        } catch (RuntimeException ex) {
            event.setCancelled(true);
            stations.failed("campfire insertion", ex);
        }
    }
}
