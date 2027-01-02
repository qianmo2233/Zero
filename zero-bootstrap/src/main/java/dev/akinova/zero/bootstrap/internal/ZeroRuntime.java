package dev.akinova.zero.bootstrap.internal;

import dev.akinova.zero.Zero;
import dev.akinova.zero.api.command.spi.CommandInstaller;
import dev.akinova.zero.api.entry.Platform;
import dev.akinova.zero.api.item.Recipes;
import dev.akinova.zero.api.item.ScopedInventory;
import dev.akinova.zero.api.item.spi.ItemRenderer;
import dev.akinova.zero.api.particle.Particles;
import dev.akinova.zero.api.runtime.ReloadReport;
import dev.akinova.zero.api.runtime.Scheduler;
import dev.akinova.zero.api.runtime.execution.ExecutionService;
import dev.akinova.zero.api.runtime.listener.ZeroListener;
import dev.akinova.zero.api.runtime.listener.internal.TemporaryListeners;
import dev.akinova.zero.api.runtime.scope.ZeroScope;
import dev.akinova.zero.api.runtime.scope.internal.ScopeRuntime;
import dev.akinova.zero.api.runtime.selection.SelectionService;
import dev.akinova.zero.api.runtime.signal.SignalScope;
import dev.akinova.zero.api.text.Messages;
import dev.akinova.zero.api.ui.UiService;
import dev.akinova.zero.kernel.config.ConfigFile;
import dev.akinova.zero.kernel.config.ConfigModel;
import dev.akinova.zero.kernel.data.DataStore;
import dev.akinova.zero.kernel.data.Entity;
import dev.akinova.zero.kernel.data.Repository;
import dev.akinova.zero.kernel.runtime.Diagnostics;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import dev.akinova.zero.kernel.runtime.internal.ComponentScanner;
import dev.akinova.zero.kernel.runtime.internal.Container;
import dev.akinova.zero.kernel.runtime.internal.PlayerCacheRegistry;
import dev.akinova.zero.kernel.runtime.internal.RegistrationLedger;
import dev.akinova.zero.kernel.runtime.internal.ScheduledTasks;
import dev.akinova.zero.kernel.runtime.spi.RuntimeBackend;
import dev.akinova.zero.kernel.text.spi.TextBackend;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.event.Event;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * The composition root: discovers the declarations, asks the injected {@link Platform} for the
 * adapters, orders activation and reverses it on close. No business logic and no platform
 * implementation reference lives here.
 *
 * <p>Activation itself is progressive: only the declarations the plugin wrote are discovered, and
 * every other service is created by {@link ZeroServices} when a declaration injects it or the
 * plugin calls the matching accessor. A builder with no scan and no declaration creates a runtime
 * with nothing but the container and the scheduler.
 */
public final class ZeroRuntime {

    private static final String PREFIX = "[Zero] ";

    private final JavaPlugin plugin;
    private final Platform platform;
    private final ZeroSettings settings;
    private final ZeroServices services;
    private final RuntimeBackend backend;
    private final Scheduler scheduler;
    private final Diagnostics diagnostics = new Diagnostics();
    private final RegistrationLedger ledger = new RegistrationLedger();
    private final ComponentScanner scanner = new ComponentScanner();
    private final RuntimeConfigs configs;
    private final RecipeDeclarations recipes;
    private final ScopeRuntime scopes;
    private ScopedInventory.Backend inventories;

    private Container container;
    private ScheduledTasks.Schedules schedules;
    private TemporaryListeners temporaryListeners;
    private CommandInstaller commandInstaller;
    private volatile boolean running;
    private volatile boolean closing;
    private volatile boolean closed;
    private volatile Thread closingThread;

    public ZeroRuntime(JavaPlugin plugin, Platform platform, ZeroSettings settings) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.platform = Objects.requireNonNull(platform, "platform");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.backend = platform.runtime();
        this.scheduler = platform.scheduler();
        Path dataFolder = plugin.getDataFolder().toPath();
        this.services =
                new ZeroServices(
                        plugin,
                        platform,
                        backend,
                        RuntimeSupport.namespace(plugin),
                        settings.localeFallback(),
                        RuntimeSupport.localeResolver(settings),
                        dataFolder.resolve(settings.messagesDirectory()),
                        dataFolder.resolve(settings.dataDirectory()),
                        settings.dataFlushTimeout(),
                        settings.dataBackend(),
                        settings.itemRenderer(),
                        settings.particleExtension(),
                        this::reportSignalFailure);
        this.configs = new RuntimeConfigs(platform, settings);
        this.recipes =
                new RecipeDeclarations(platform, services, backend, settings.recipeExtension());
        this.scopes =
                new ScopeRuntime(
                        backend::isGlobalThread,
                        plugin.getLogger(),
                        scheduler,
                        platform::listenerRegistrar,
                        services::signals,
                        this::bindScopedCommand);
    }

    public void enable(Zero zero) {
        Objects.requireNonNull(zero, "zero");
        if (running || closed) {
            throw new IllegalStateException("This Zero runtime has already been started or closed");
        }
        if (!backend.isGlobalThread()) {
            throw new ZeroException(
                    ErrorCode.LIFECYCLE_OFF_THREAD,
                    "Zero.enable() must be called from the server global thread");
        }
        long started = System.nanoTime();
        int scanned = 0;
        int components = 0;
        int configCount = 0;
        int commands = 0;
        int routes = 0;
        int listeners = 0;
        int scheduled = 0;
        try {
            inventories = InventoryActivation.install(plugin, platform, settings, scopes, ledger);
            List<String> classNames =
                    settings.scanPrefixes().isEmpty()
                            ? List.of()
                            : scanner.classNames(
                                    RuntimeSupport.pluginLocation(plugin), settings.scanPrefixes());
            scanned = classNames.size();
            ClassLoader classLoader = plugin.getClass().getClassLoader();
            ZeroDeclarations declarations =
                    ZeroDeclarations.resolve(
                            classNames,
                            settings.explicitComponents(),
                            settings.explicitCommands(),
                            settings.explicitConfigs(),
                            scanner,
                            classLoader,
                            diagnostics);
            diagnostics.throwIfAny();
            components = declarations.components().size();
            configCount = declarations.configs().size();
            commands = declarations.commands().size();

            container = new Container(declarations.components(), diagnostics);
            // The UI shutdown is a fixed ledger entry: it runs even if the UI never initialises,
            // and it keeps the pre-0.8.0 close ordering when the UI is created lazily later.
            ledger.add("ui", services::shutdownUi);
            ledger.add("recipes", recipes::close);
            registerExternals(zero);
            configs.bindDeclared(declarations.configs(), container);
            container.instantiateComponents();
            // Commands are managed instances too: create them before the player-cache scan so
            // @PlayerCache, @Scheduled and Listener declarations on a command class share one
            // consistent ownership model.
            routes = installCommands(declarations.commands());
            recipes.discover(container.managedInstances());
            registerPlayerCaches();
            listeners = registerListeners();
            schedules =
                    ScheduledTasks.register(
                            container.managedInstances(),
                            backend,
                            ledger,
                            plugin.getLogger(),
                            settings.scheduleProviders());
            scheduled = schedules.size();

            running = true;
            long elapsed = (System.nanoTime() - started) / 1_000_000L;
            plugin.getLogger()
                    .info(
                            PREFIX
                                    + "Scanned "
                                    + scanned
                                    + " classes in "
                                    + elapsed
                                    + " ms: "
                                    + components
                                    + " components, "
                                    + configCount
                                    + " configs, "
                                    + commands
                                    + " commands ("
                                    + routes
                                    + " routes), "
                                    + listeners
                                    + " listeners, "
                                    + scheduled
                                    + " scheduled tasks.");
        } catch (RuntimeException | Error failure) {
            try {
                rollback();
            } catch (RuntimeException | Error rollbackFailure) {
                failure.addSuppressed(rollbackFailure);
            }
            throw failure;
        }
    }

    public ScopedInventory.Backend inventories() {
        ensureOpen();
        if (inventories == null)
            throw new IllegalStateException("Enable scopedInventories() on ZeroBuilder first");
        return inventories;
    }

    public Particles particles() {
        return services.particles();
    }

    public Recipes.Registry recipes() {
        ensureOpen();
        return recipes.registry();
    }

    public Scheduler scheduler() {
        ensureOpen();
        return scheduler;
    }

    /** The execution service owned by this runtime. */
    public ExecutionService execution() {
        ensureOpen();
        return services.execution();
    }

    public UiService ui() {
        ensureOpen();
        return services.ui();
    }

    /** The selection service owned by this runtime. */
    public SelectionService selection() {
        ensureOpen();
        return services.selection();
    }

    /** The root signal scope owned by this runtime. */
    public SignalScope signals() {
        ensureOpen();
        return services.signals();
    }

    /** Opens a top-level resource scope owned by this runtime. */
    public ZeroScope scope() {
        ensureOpen();
        return scopes.open();
    }

    /** Opens a named top-level resource scope owned by this runtime. */
    public ZeroScope scope(String name) {
        ensureOpen();
        Objects.requireNonNull(name, "name");
        return scopes.open(name);
    }

    /**
     * The builder for a temporary listener. The registry and its ledger entry are created on first
     * use, so a plugin that never builds one pays nothing. Registration and close both run on the
     * global thread, which is what makes the first-use creation race-free.
     */
    public <E extends Event> ZeroListener.Builder<E> listener(Class<E> eventType) {
        ensureOpen();
        Objects.requireNonNull(eventType, "eventType");
        TemporaryListeners registry;
        synchronized (this) {
            if (temporaryListeners == null) {
                temporaryListeners =
                        TemporaryListeners.create(
                                platform.listenerRegistrar(),
                                scheduler,
                                backend::isGlobalThread,
                                plugin.getLogger());
                ledger.add("temporary listeners", temporaryListeners::close);
            }
            registry = temporaryListeners;
        }
        return registry.builder(eventType);
    }

    /** The item renderer owned by this runtime. */
    public ItemRenderer itemRenderer() {
        ensureOpen();
        return services.items();
    }

    /** The data store owned by this runtime. */
    public DataStore dataStore() {
        ensureOpen();
        return services.dataStore();
    }

    /**
     * The configuration model for a {@code @ConfigFile} class. A discovered model is returned from
     * its bound snapshot; an undiscovered one is bound on demand on the global thread and joins
     * {@link #reload()}.
     */
    public <T extends ConfigModel> T config(Class<T> type) {
        ensureOpen();
        Objects.requireNonNull(type, "type");
        if (!ConfigModel.class.isAssignableFrom(type)
                || !type.isAnnotationPresent(ConfigFile.class)) {
            throw new IllegalArgumentException(
                    type.getName() + " is not a @ConfigFile configuration model");
        }
        ConfigModel bound = configs.get(type);
        if (bound != null) {
            return type.cast(bound);
        }
        if (!backend.isGlobalThread()) {
            throw new ZeroException(
                    ErrorCode.LIFECYCLE_OFF_THREAD,
                    "Zero.config("
                            + type.getSimpleName()
                            + ") must bind an undiscovered model on the server main thread");
        }
        if (closing) {
            throw new ZeroException(
                    ErrorCode.LIFECYCLE_CLOSED,
                    "cannot bind " + type.getName() + " while Zero is closing");
        }
        return type.cast(configs.bindOnDemand(type, container));
    }

    /** The repository for an entity type, opened lazily. */
    public <T extends Entity<ID>, ID> Repository<T, ID> data(Class<T> type) {
        ensureOpen();
        return dataStore().repository(type);
    }

    public Messages messages() {
        ensureOpen();
        return services.messages();
    }

    public JavaPlugin plugin() {
        return plugin;
    }

    public Logger logger() {
        return plugin.getLogger();
    }

    public boolean isRunning() {
        return running && !closed;
    }

    /**
     * Reloads catalogs, then each bound model, then the key-bound schedules. Model and schedule
     * failures are collected independently. Validation preserves old values on failure, while a
     * failing reload hook leaves the installed values intact. Catalog warnings go to the log.
     */
    public ReloadReport reload() {
        ensureOpen();
        if (!backend.isGlobalThread()) {
            throw new ZeroException(
                    ErrorCode.LIFECYCLE_OFF_THREAD,
                    "Zero.reload() must be called from the server main thread");
        }
        if (closing) {
            throw new ZeroException(
                    ErrorCode.LIFECYCLE_CLOSED, "Zero.reload() is not available while closing");
        }
        if (schedules == null) {
            throw new ZeroException(
                    ErrorCode.LIFECYCLE_CLOSED,
                    "Zero.reload() is not available before activation completes");
        }
        return configs.reload(services.messages(), schedules, recipes, plugin.getLogger());
    }

    public void close() {
        if (closed) {
            return;
        }
        if (closing) {
            // Only the global thread that started this close may re-enter it from a cleanup
            // callback. A second thread must not report success while cleanup is still running.
            if (Thread.currentThread() != closingThread || !backend.isGlobalThread()) {
                throw new ZeroException(
                        ErrorCode.LIFECYCLE_OFF_THREAD,
                        "Zero.close() must be called from the server main thread");
            }
            return;
        }
        if (!backend.isGlobalThread()) {
            throw new ZeroException(
                    ErrorCode.LIFECYCLE_OFF_THREAD,
                    "Zero.close() must be called from the server main thread");
        }
        closing = true;
        closingThread = Thread.currentThread();
        running = false;
        services.markClosing();
        try {
            closeEverything();
        } finally {
            closed = true;
            closing = false;
            closingThread = null;
        }
    }

    /**
     * Runs every cleanup step even when an earlier one fails, and keeps the first failure primary
     * so a secondary close error cannot hide the original shutdown error.
     */
    private void closeEverything() {
        Throwable failure = null;
        try {
            services.closeParticles();
        } catch (RuntimeException | Error closeFailure) {
            failure = closeFailure;
        }
        List<ZeroScope.Failure> scopeFailures = List.of();
        try {
            scopeFailures = scopes.closeAll();
        } catch (RuntimeException | Error closeFailure) {
            failure = RuntimeFailures.chain(failure, closeFailure);
        }
        List<RegistrationLedger.Failure> ledgerFailures = List.of();
        try {
            ledgerFailures = ledger.closeAll();
        } catch (RuntimeException | Error closeFailure) {
            failure = RuntimeFailures.chain(failure, closeFailure);
        }
        List<Container.Failure> containerFailures = List.of();
        try {
            containerFailures = container == null ? List.of() : container.close();
        } catch (RuntimeException | Error closeFailure) {
            failure = RuntimeFailures.chain(failure, closeFailure);
        }
        RuntimeFailures.logScopes(plugin.getLogger(), scopeFailures);
        RuntimeFailures.logClose(plugin.getLogger(), ledgerFailures, containerFailures);
        try {
            services.closeSignals();
        } catch (RuntimeException | Error closeFailure) {
            failure = RuntimeFailures.chain(failure, closeFailure);
        }
        try {
            services.closeExecution();
        } catch (RuntimeException | Error closeFailure) {
            failure = RuntimeFailures.chain(failure, closeFailure);
        }
        try {
            services.closeDataStore();
        } catch (RuntimeException | Error closeFailure) {
            failure = RuntimeFailures.chain(failure, closeFailure);
        }
        try {
            platform.close();
        } catch (RuntimeException | Error closeFailure) {
            failure = RuntimeFailures.chain(failure, closeFailure);
        }
        if (failure != null) {
            RuntimeFailures.rethrow(failure);
        }
    }

    private int installCommands(List<Class<?>> commandClasses) {
        if (commandClasses.isEmpty()) {
            return 0;
        }
        List<Object> commandInstances = new ArrayList<>();
        for (Class<?> commandClass : commandClasses) {
            commandInstances.add(container.create(commandClass));
        }
        return commands().install(commandInstances);
    }

    private synchronized CommandInstaller commands() {
        if (commandInstaller == null) {
            CommandInstaller installer =
                    platform.commands(
                            services.messages(),
                            settings.argumentTypes(),
                            settings.suggestions(),
                            settings.cooldownProviders());
            ledger.add("commands", installer::uninstallAll);
            commandInstaller = installer;
        }
        return commandInstaller;
    }

    private Runnable bindScopedCommand(Object commandInstance) {
        CommandInstaller.Registration registration = commands().register(commandInstance);
        return registration::unregister;
    }

    private void registerExternals(Zero zero) {
        container.registerSingleton(JavaPlugin.class, plugin);
        container.registerSingleton(RuntimeBackend.class, backend);
        container.registerSingleton(Scheduler.class, scheduler);
        container.registerSingleton(Logger.class, plugin.getLogger());
        container.registerSingleton(Zero.class, zero);
        container.registerSupplier(TextBackend.class, services::textBackend);
        container.registerSupplier(Messages.class, services::messages);
        container.registerSupplier(ItemRenderer.class, services::items);
        container.registerSupplier(Particles.class, services::particles);
        container.registerSupplier(UiService.class, services::ui);
        container.registerSupplier(ExecutionService.class, services::execution);
        container.registerSupplier(SelectionService.class, services::selection);
        container.registerSupplier(DataStore.class, services::dataStore);
        container.registerSupplier(SignalScope.class, services::signals);
    }

    private int registerListeners() {
        int count = 0;
        for (Object instance : container.managedInstances()) {
            if (instance instanceof Listener listener) {
                backend.registerListener(listener);
                ledger.add(
                        "listener " + instance.getClass().getName(),
                        () -> backend.unregisterListener(listener));
                count++;
            }
        }
        return count;
    }

    private void registerPlayerCaches() {
        PlayerCacheRegistry registry =
                PlayerCacheRegistry.create(container.managedInstances(), diagnostics);
        diagnostics.throwIfAny();
        if (registry.size() == 0) {
            return;
        }
        Object listener = platform.playerCacheCleanup(uuid -> purgePlayerCache(registry, uuid));
        backend.registerListener(listener);
        ledger.add("player caches", () -> backend.unregisterListener(listener));
    }

    /**
     * Purges a quitting player's cache entries. On Folia the quit event is delivered on a region
     * thread, where closing a {@code ZeroScope} is rejected; the purge is handed to the global
     * context, and if the scheduler is already closed (server stopping) it runs on this thread,
     * where the shutdown-safe global check still allows the close.
     */
    private void purgePlayerCache(PlayerCacheRegistry registry, UUID playerId) {
        if (backend.isGlobalThread()) {
            registry.purge(playerId, plugin.getLogger());
            return;
        }
        try {
            scheduler.sync(() -> registry.purge(playerId, plugin.getLogger()));
        } catch (RuntimeException schedulerClosed) {
            plugin.getLogger()
                    .log(
                            Level.WARNING,
                            PREFIX
                                    + ErrorCode.CONTAINER_PLAYER_CACHE_CLEANUP_FAILED.tag()
                                    + " player cache purge could not be scheduled; purging on the"
                                    + " event thread",
                            schedulerClosed);
            registry.purge(playerId, plugin.getLogger());
        }
    }

    private void rollback() {
        running = false;
        services.markClosing();
        try {
            closeEverything();
        } finally {
            closed = true;
        }
    }

    private void reportSignalFailure(Throwable failure) {
        plugin.getLogger()
                .log(
                        Level.WARNING,
                        PREFIX + "signal graph failure: " + failure.getMessage(),
                        failure);
    }

    private void ensureOpen() {
        if (closed) {
            throw new ZeroException(ErrorCode.LIFECYCLE_CLOSED, "Zero has been closed");
        }
    }
}
