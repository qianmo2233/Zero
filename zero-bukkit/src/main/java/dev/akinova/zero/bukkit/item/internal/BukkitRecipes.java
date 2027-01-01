package dev.akinova.zero.bukkit.item.internal;

import dev.akinova.zero.api.item.*;
import dev.akinova.zero.api.item.spi.ItemRenderer;
import dev.akinova.zero.kernel.runtime.*;
import dev.akinova.zero.kernel.runtime.spi.RuntimeBackend;
import io.papermc.paper.event.server.ServerResourcesReloadedEvent;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import org.bukkit.*;
import org.bukkit.event.*;
import org.bukkit.inventory.Recipe;
import org.bukkit.plugin.Plugin;

/** One plugin's global-thread native registrations and region-readable active definitions. */
public final class BukkitRecipes implements Recipes.Registry, Listener {
    private final Plugin plugin;
    private final RuntimeBackend runtime;
    private final ItemRenderer renderer;
    private final ItemMarker marker;
    private final Recipes.Extension extension;
    private final Map<NamespacedKey, Handle> handles = new LinkedHashMap<>();
    private final Map<NamespacedKey, Recipes.Active> live = new ConcurrentHashMap<>();
    private AutoCloseable listener;
    private boolean closed;

    public BukkitRecipes(
            Plugin plugin,
            RuntimeBackend runtime,
            ItemRenderer renderer,
            Recipes.Extension extension) {
        this.plugin = plugin;
        this.runtime = runtime;
        this.renderer = renderer;
        marker = ItemMarker.forPlugin(plugin);
        this.extension = extension;
        runtime.registerListener(this);
    }

    private void check() {
        if (!runtime.isGlobalThread())
            throw new ZeroException(
                    ErrorCode.LIFECYCLE_OFF_THREAD, "Recipes require the global thread");
        if (closed) throw new ZeroException(ErrorCode.LIFECYCLE_CLOSED, "Recipe registry closed");
    }

    @Override
    public Recipes.Registration register(String path, Recipes.Spec spec) {
        check();
        NamespacedKey key = new NamespacedKey(plugin, path);
        if (path.isBlank() || handles.containsKey(key) || plugin.getServer().hasRecipe(key))
            throw new IllegalArgumentException("Invalid or duplicate recipe " + key);
        Recipe nativeRecipe = prepare(key, spec);
        Handle handle = new Handle(key, nativeRecipe, spec);
        add(key, spec, nativeRecipe);
        handle.observed = plugin.getServer().getRecipe(key);
        handles.put(key, handle);
        return handle;
    }

    private Recipe prepare(NamespacedKey key, Recipes.Spec spec) {
        if (spec.rules().isPresent()) {
            if (extension == null || !extension.supports(spec.rules().orElseThrow()))
                throw new IllegalArgumentException("Missing recipe extension for " + key);
            if (listener == null)
                listener =
                        Objects.requireNonNull(
                                extension.install(plugin, Collections.unmodifiableMap(live)));
        }
        return NativeRecipes.compile(key, spec, renderer, marker);
    }

    private void activate(NamespacedKey key, Recipes.Spec spec, Recipe nativeRecipe) {
        if (spec.rules().isEmpty()) live.remove(key);
        else live.put(key, new Recipes.Active(spec, renderer, marker, nativeRecipe.getResult()));
    }

    private void add(NamespacedKey key, Recipes.Spec spec, Recipe nativeRecipe) {
        activate(key, spec, nativeRecipe);
        try {
            if (!plugin.getServer().addRecipe(nativeRecipe))
                throw new IllegalStateException("Failed to add " + key);
        } catch (RuntimeException | Error failure) {
            live.remove(key);
            throw failure;
        }
    }

    @EventHandler
    public void resourcesReloaded(ServerResourcesReloadedEvent event) {
        check();
        for (Handle handle : List.copyOf(handles.values())) {
            NamespacedKey key = handle.key;
            if (!plugin.getServer().hasRecipe(key)) {
                try {
                    handle.nativeRecipe = prepare(key, handle.spec);
                    add(key, handle.spec, handle.nativeRecipe);
                    handle.observed = plugin.getServer().getRecipe(key);
                } catch (RuntimeException failure) {
                    plugin.getLogger().log(Level.WARNING, "Failed to restore " + key, failure);
                }
            } else if (!handle.ownsCurrent()) {
                live.remove(key);
                handles.remove(key);
                plugin.getLogger().warning("Recipe now owned by another source: " + key);
            }
        }
    }

    @Override
    public void close() {
        if (closed) return;
        check();
        for (Handle handle : List.copyOf(handles.values())) {
            try {
                handle.close();
            } catch (RuntimeException ex) {
                plugin.getLogger().log(Level.WARNING, "Removing " + handle.key, ex);
            }
        }
        closed = true;
        runtime.unregisterListener(this);
        if (listener != null)
            try {
                listener.close();
            } catch (Exception ex) {
                throw new IllegalStateException("Removing recipe extension", ex);
            }
    }

    private final class Handle implements Recipes.Registration {
        private final NamespacedKey key;
        private Recipe nativeRecipe;
        private Recipe observed;
        private Recipes.Spec spec;

        private Handle(NamespacedKey key, Recipe recipe, Recipes.Spec spec) {
            this.key = key;
            nativeRecipe = recipe;
            this.spec = spec;
        }

        @Override
        public NamespacedKey key() {
            return key;
        }

        private boolean ownsCurrent() {
            Recipe current = plugin.getServer().getRecipe(key);
            return RecipeIdentity.matches(observed, current);
        }

        @Override
        public void replace(Recipes.Spec replacement) {
            check();
            if (handles.get(key) != this) throw new IllegalStateException("Closed recipe " + key);
            Recipe next = prepare(key, replacement);
            Server server = plugin.getServer();
            boolean existing = server.hasRecipe(key);
            if (existing && !ownsCurrent())
                throw new IllegalStateException("Foreign recipe " + key);
            if (existing
                    && spec.sameNativeDefinition(replacement)
                    && nativeRecipe.getResult().equals(next.getResult())) {
                activate(key, replacement, next);
                spec = replacement;
                return;
            }
            if (existing && !server.removeRecipe(key))
                throw new IllegalStateException("Cannot replace " + key);
            try {
                add(key, replacement, next);
                spec = replacement;
                nativeRecipe = next;
                observed = server.getRecipe(key);
            } catch (RuntimeException | Error failure) {
                if (existing)
                    try {
                        add(key, spec, nativeRecipe);
                    } catch (RuntimeException | Error rollback) {
                        failure.addSuppressed(rollback);
                    }
                throw failure;
            }
        }

        @Override
        public void close() {
            if (handles.get(key) != this) return;
            check();
            if (ownsCurrent() && !plugin.getServer().removeRecipe(key))
                throw new IllegalStateException("Cannot unregister " + key);
            handles.remove(key);
            live.remove(key);
        }
    }
}
