package dev.akinova.zero.platform.folia;

import dev.akinova.zero.api.command.SuggestionProvider;
import dev.akinova.zero.api.command.spi.CommandInstaller;
import dev.akinova.zero.api.config.spi.ConfigBinder;
import dev.akinova.zero.api.entry.Platform;
import dev.akinova.zero.api.item.ItemMarker;
import dev.akinova.zero.api.item.Recipes;
import dev.akinova.zero.api.item.ScopedInventory;
import dev.akinova.zero.api.item.spi.InventoryStore;
import dev.akinova.zero.api.item.spi.ItemRenderer;
import dev.akinova.zero.api.particle.Particles;
import dev.akinova.zero.api.runtime.Scheduler;
import dev.akinova.zero.api.runtime.execution.ExecutionService;
import dev.akinova.zero.api.runtime.selection.SelectionService;
import dev.akinova.zero.api.runtime.spi.ListenerRegistrar;
import dev.akinova.zero.api.text.Messages;
import dev.akinova.zero.api.ui.spi.UiBackend;
import dev.akinova.zero.kernel.command.ArgumentType;
import dev.akinova.zero.kernel.config.spi.ConfigConverter;
import dev.akinova.zero.kernel.data.DataStore;
import dev.akinova.zero.kernel.runtime.spi.RuntimeBackend;
import dev.akinova.zero.kernel.text.spi.TextBackend;
import dev.akinova.zero.platform.folia.runtime.internal.FoliaRuntimeBackend;
import dev.akinova.zero.platform.paper.PaperPlatform;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.logging.Logger;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * The Folia {@link Platform} implementation. Package-private: plugin authors use the {@link
 * FoliaPlatform} entry or its static factory; everything except scheduling and the global-thread
 * check is delegated to the Paper platform.
 */
final class FoliaPlatformImplementation implements Platform {

    private final Platform delegate;

    FoliaPlatformImplementation(JavaPlugin plugin) {
        Objects.requireNonNull(plugin, "plugin");
        this.delegate = PaperPlatform.create(plugin, new FoliaRuntimeBackend(plugin));
    }

    @Override
    public RuntimeBackend runtime() {
        return delegate.runtime();
    }

    @Override
    public Scheduler scheduler() {
        return delegate.scheduler();
    }

    @Override
    public ExecutionService execution() {
        return delegate.execution();
    }

    @Override
    public TextBackend text() {
        return delegate.text();
    }

    @Override
    public DataStore dataStore(Path directory, Logger logger, Duration flushTimeout) {
        return delegate.dataStore(directory, logger, flushTimeout);
    }

    @Override
    public ConfigBinder config(Map<Class<?>, ConfigConverter<?>> converters) {
        return delegate.config(converters);
    }

    @Override
    public CommandInstaller commands(
            Messages messages,
            Map<Class<?>, ArgumentType<?>> argumentTypes,
            Map<String, SuggestionProvider> suggestions,
            Map<String, IntSupplier> cooldownProviders) {
        return delegate.commands(messages, argumentTypes, suggestions, cooldownProviders);
    }

    @Override
    public ItemRenderer items(Messages messages, ItemMarker marker) {
        return delegate.items(messages, marker);
    }

    @Override
    public Particles particles(Particles.Extension extension) {
        return delegate.particles(extension);
    }

    @Override
    public Recipes.Registry recipes(ItemRenderer items, Recipes.Extension extension) {
        return delegate.recipes(items, extension);
    }

    @Override
    public ScopedInventory.Backend scopedInventories(
            Path directory,
            Optional<InventoryStore> store,
            Consumer<ScopedInventory.RecoveryFailure> handler) {
        return delegate.scopedInventories(directory, store, handler);
    }

    @Override
    public UiBackend ui(Messages messages, ItemRenderer itemRenderer) {
        return delegate.ui(messages, itemRenderer);
    }

    @Override
    public SelectionService selection() {
        return delegate.selection();
    }

    @Override
    public ListenerRegistrar listenerRegistrar() {
        return delegate.listenerRegistrar();
    }

    @Override
    public Object playerCacheCleanup(Consumer<UUID> purge) {
        return delegate.playerCacheCleanup(purge);
    }

    @Override
    public void close() {
        delegate.close();
    }
}
