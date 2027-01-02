package dev.akinova.zero.ultraft;

import dev.akinova.zero.api.item.Recipes;
import java.util.*;
import java.util.logging.Level;
import org.bukkit.Keyed;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.TileState;
import org.bukkit.event.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.plugin.Plugin;

final class Stations implements AutoCloseable {
    final Plugin plugin;
    final MachineStore machines;
    final WorkOrder work;
    final NativeRecipes originals;
    final Map<NamespacedKey, Recipes.Active> recipes;
    private final List<Listener> listeners;

    Stations(Plugin plugin, Map<NamespacedKey, Recipes.Active> recipes) {
        this(
                plugin,
                recipes,
                new MachineStore(plugin, Map.of(), Map.of(), (p, v) -> null, (p, v) -> null));
    }

    Stations(Plugin plugin, Map<NamespacedKey, Recipes.Active> recipes, MachineStore machines) {
        this.machines = machines;
        this.work = new WorkOrder(plugin);
        this.originals = new NativeRecipes(plugin.getServer(), recipes.keySet());
        this.plugin = plugin;
        this.recipes = recipes;
        listeners =
                List.of(
                        originals,
                        new PlayerStations(this),
                        new EquipmentStations(this),
                        new Brewing(this),
                        new Campfires(this));
        try {
            for (Listener listener : listeners)
                plugin.getServer().getPluginManager().registerEvents(listener, plugin);
        } catch (RuntimeException | Error failure) {
            close();
            throw failure;
        }
    }

    Recipes.Active find(Recipe recipe) {
        return recipe instanceof Keyed keyed ? recipes.get(keyed.getKey()) : null;
    }

    // Only consider a foreign event when there is an applicable device selector.
    boolean relevant(TileState tile, NamespacedKey nativeKey) {
        if (nativeKey != null && recipes.containsKey(nativeKey) || machines.hasBindings(tile))
            return true;
        for (var active : recipes.values()) {
            if (!Selection.accepts(tile.getType(), active.spec().kind())) continue;
            if (tile.getType() == Material.BREWING_STAND
                    || !((Policy) active.rules()).targets().generic()) return true;
        }
        return false;
    }

    Selection select(TileState tile, NamespacedKey nativeKey, ItemStack[] inputs) {
        Machine preview = machines.inspect(tile);
        Selection selected = Selection.choose(recipes, preview, nativeKey, inputs, null);
        if (selected.active() != null && preview.id().isEmpty()) {
            Machine initialized = machines.read(tile.getBlock());
            return new Selection(
                    selected.key(),
                    selected.active(),
                    initialized,
                    selected.rank(),
                    selected.slots());
        }
        return selected;
    }

    void failed(String operation, RuntimeException failure) {
        plugin.getLogger().log(Level.WARNING, "Ultraft " + operation + " failed", failure);
    }

    @Override
    public void close() {
        for (Listener listener : listeners) HandlerList.unregisterAll(listener);
    }
}
