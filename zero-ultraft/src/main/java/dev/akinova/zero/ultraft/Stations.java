package dev.akinova.zero.ultraft;

import dev.akinova.zero.api.item.Recipes;
import java.util.*;
import java.util.logging.Level;
import org.bukkit.Keyed;
import org.bukkit.NamespacedKey;
import org.bukkit.event.*;
import org.bukkit.inventory.Recipe;
import org.bukkit.plugin.Plugin;

final class Stations implements AutoCloseable {
    final Plugin plugin;
    final Map<NamespacedKey, Recipes.Active> recipes;
    private final List<Listener> listeners;

    Stations(Plugin plugin, Map<NamespacedKey, Recipes.Active> recipes) {
        this.plugin = plugin;
        this.recipes = recipes;
        listeners =
                List.of(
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

    void failed(String operation, RuntimeException failure) {
        plugin.getLogger().log(Level.WARNING, "Ultraft " + operation + " failed", failure);
    }

    @Override
    public void close() {
        for (Listener listener : listeners) HandlerList.unregisterAll(listener);
    }
}
