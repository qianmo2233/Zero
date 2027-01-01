package dev.akinova.zero.ultraft;

import dev.akinova.zero.api.item.Recipes;
import org.bukkit.GameMode;
import org.bukkit.block.Campfire;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;

/**
 * The vanilla insertion path always takes one. Store a larger batch in the real cooking slot, so
 * chunk saves and block destruction retain the complete input without a separate ledger.
 */
final class Campfires implements Listener {
    private final Stations stations;

    Campfires(Stations stations) {
        this.stations = stations;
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
        ItemStack held = event.getItem();
        Recipes.Active match = null;
        for (var active : stations.recipes.values()) {
            if (active.spec().kind() != Recipes.Kind.CAMPFIRE
                    || !active.matchers().get('A').test(held)) continue;
            if (match != null) {
                event.setCancelled(true);
                return;
            }
            match = active;
        }
        if (match == null) return;
        var policy = (Policy) match.rules();
        var cost = policy.costs().get('A');
        if (cost == null || cost.minimum() == 1) return;
        event.setCancelled(true);
        if (held.getAmount() < cost.minimum()) return;
        var player = event.getPlayer();
        if (player.getGameMode() != GameMode.SURVIVAL && player.getGameMode() != GameMode.CREATIVE)
            return;
        var camp = (Campfire) event.getClickedBlock().getState();
        for (int i = 0; i < camp.getSize(); i++) {
            if (!Stock.empty(camp.getItem(i))) continue;
            camp.setItem(i, held.asQuantity(cost.minimum()));
            camp.setCookTime(i, 0);
            camp.setCookTimeTotal(i, match.spec().ticks());
            if (camp.update(false, false) && player.getGameMode() != GameMode.CREATIVE) {
                player.getInventory()
                        .setItem(
                                event.getHand(),
                                held.getAmount() == cost.minimum()
                                        ? null
                                        : held.asQuantity(held.getAmount() - cost.minimum()));
            }
            return;
        }
    }
}
