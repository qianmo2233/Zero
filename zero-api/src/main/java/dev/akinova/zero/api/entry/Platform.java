package dev.akinova.zero.api.entry;

import dev.akinova.zero.api.command.SuggestionProvider;
import dev.akinova.zero.api.command.spi.CommandInstaller;
import dev.akinova.zero.api.config.spi.ConfigBinder;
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
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.logging.Logger;

/**
 * Creates the platform adapters used by one {@code Zero} instance. A plugin can implement a {@link
 * PlatformFactory}, override {@code ZeroPlugin.platform()} or pass a platform to {@code
 * Zero.builder(plugin, platform)}.
 *
 * <p>Audience: platform integrators.
 *
 * <p>Lifecycle: the runtime obtains {@link #runtime()} and {@link #scheduler()} during
 * construction. Other adapters are requested when needed by declarations, injection or accessors.
 * The runtime may request a new configuration binder for each model bound on demand. It calls
 * {@link #close()} after closing any open data store.
 *
 * <p>Thread affinity: GLOBAL for construction, activation, configuration binding, opening the data
 * store, UI creation and close. Lazy calls to {@link #text()}, {@link #items(Messages,
 * ItemMarker)}, {@link #selection()} and {@link #execution()} may originate on the calling thread.
 * Each returned adapter has its own thread contract.
 *
 * @since 0.5.0
 */
public interface Platform {

    /** The scheduling, listener-registration and logging port. */
    RuntimeBackend runtime();

    /** The public scheduler facade bound to {@link #runtime()}. */
    Scheduler scheduler();

    /**
     * Creates the execution service: context-bound executors for global, asynchronous, region and
     * entity work. The platform owns the returned service and must close it inside {@link #close()}
     * before closing the scheduler. The composition root also closes the service as a safety net
     * when it implements {@link AutoCloseable}; the built-in service does, so a custom platform
     * that forgets it cannot leak queued work. The built-in Paper/Folia platform follows this
     * contract.
     *
     * <p>Thread affinity: the call may run on the calling thread; each returned executor has its
     * own contract.
     *
     * @return the execution service owned by this platform
     * @since 0.9.0
     */
    ExecutionService execution();

    /** The catalog loading and text rendering port. */
    TextBackend text();

    /**
     * Opens the data store on the global thread. The runtime owns the returned store. The built-in
     * JSON adapter applies {@code flushTimeout} to flush and transaction commit.
     */
    DataStore dataStore(Path directory, Logger logger, Duration flushTimeout);

    /** Creates the configuration binder for the declared converter table. */
    ConfigBinder config(Map<Class<?>, ConfigConverter<?>> converters);

    /** Creates the command installer for the declared argument, suggestion and policy tables. */
    CommandInstaller commands(
            Messages messages,
            Map<Class<?>, ArgumentType<?>> argumentTypes,
            Map<String, SuggestionProvider> suggestions,
            Map<String, IntSupplier> cooldownProviders);

    /** Creates the default item renderer for the given catalog facade and marker. */
    ItemRenderer items(Messages messages, ItemMarker marker);

    /**
     * Creates the plugin-owned native registry on first use, on the global thread.
     *
     * @since 0.11.0
     */
    default Recipes.Registry recipes(ItemRenderer items, Recipes.Extension extension) {
        throw new UnsupportedOperationException("This platform does not support recipes");
    }

    /**
     * Installs scoped inventory handling on the global thread. The runtime owns an injected store.
     * The backend owns its default store.
     *
     * @since 0.12.0
     */
    default ScopedInventory.Backend scopedInventories(
            Path directory,
            Optional<InventoryStore> store,
            Consumer<ScopedInventory.RecoveryFailure> handler) {
        throw new UnsupportedOperationException(
                "This platform does not support scoped inventories");
    }

    /**
     * Creates the lightweight particle service. The optional extension is opened lazily.
     *
     * @since 0.13.0
     */
    default Particles particles(Particles.Extension extension) {
        throw new UnsupportedOperationException("This platform does not support particles");
    }

    /** Creates the UI backend for the given catalog facade and item renderer. */
    UiBackend ui(Messages messages, ItemRenderer itemRenderer);

    /**
     * Creates the selection service: live player, entity and chunk queries plus UUID-backed
     * handles. The returned service performs server reads on the caller's thread and enforces the
     * global-thread contract documented by {@link SelectionService}.
     *
     * @return the selection service owned by this platform
     * @since 0.6.0
     */
    SelectionService selection();

    /**
     * Creates the per-event registration port used by {@code Zero#listener(Class)}. The runtime
     * owns the temporary listeners and removes every remaining registration before it calls {@link
     * #close()}.
     *
     * <p>Thread affinity: called on the calling thread when the first temporary listener is built;
     * the returned port enforces the global thread for registration itself.
     *
     * @return the registration port bound to this platform's plugin
     * @since 0.9.0
     */
    ListenerRegistrar listenerRegistrar();

    /**
     * Creates the server listener that purges a quitting player's cached entries. The returned
     * object is passed to {@link RuntimeBackend#registerListener(Object)} by the composition root.
     */
    Object playerCacheCleanup(Consumer<UUID> purge);

    /**
     * Releases platform-owned resources: the selection service, the execution service created by
     * {@link #execution()} and the scheduler with its tasks. The composition root calls this once
     * after the data store has been closed; repeated calls must be idempotent.
     *
     * @since 0.1.0
     */
    default void close() {}
}
