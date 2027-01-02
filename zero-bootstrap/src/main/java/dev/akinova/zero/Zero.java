package dev.akinova.zero;

import dev.akinova.zero.api.entry.Platform;
import dev.akinova.zero.api.entry.PlatformFactory;
import dev.akinova.zero.api.item.Recipes;
import dev.akinova.zero.api.item.ScopedInventory;
import dev.akinova.zero.api.item.spi.ItemRenderer;
import dev.akinova.zero.api.particle.Particles;
import dev.akinova.zero.api.runtime.ReloadReport;
import dev.akinova.zero.api.runtime.Scheduler;
import dev.akinova.zero.api.runtime.execution.Execution;
import dev.akinova.zero.api.runtime.execution.ExecutionService;
import dev.akinova.zero.api.runtime.listener.ZeroListener;
import dev.akinova.zero.api.runtime.scope.ZeroScope;
import dev.akinova.zero.api.runtime.selection.SelectionService;
import dev.akinova.zero.api.runtime.signal.SignalScope;
import dev.akinova.zero.api.text.Messages;
import dev.akinova.zero.api.ui.UiService;
import dev.akinova.zero.bootstrap.internal.ZeroRuntime;
import dev.akinova.zero.kernel.config.ConfigModel;
import dev.akinova.zero.kernel.data.DataStore;
import dev.akinova.zero.kernel.data.Entity;
import dev.akinova.zero.kernel.data.Repository;
import java.util.Objects;
import java.util.logging.Logger;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * The entry point of Zero. Each plugin owns its own instance. {@code ZeroPlugin} in the Paper
 * platform package wraps this class for automatic startup and shutdown; a plugin that keeps its own
 * lifecycle calls {@link #builder(JavaPlugin, Platform)} in {@code onEnable} and {@link #close()}
 * in {@code onDisable}. {@link #builder(JavaPlugin)} resolves a plugin-carried {@link
 * PlatformFactory}.
 *
 * <p>Choose declarations before {@link ZeroBuilder#enable()}. Register individual types with {@link
 * ZeroBuilder#command(Class)}, {@link ZeroBuilder#component(Class)} or {@link
 * ZeroBuilder#config(Class)}, or add a package with {@link ZeroBuilder#scan(String)}. A manual
 * builder with no declarations skips scanning. The runtime and scheduler are created during
 * startup. Other services initialize when a declaration, injection or accessor needs them.
 *
 * <p>Thread affinity: {@link dev.akinova.zero.kernel.runtime.spi.Affinity#GLOBAL} for construction,
 * enable, reload, close, repository access and the first use that creates the UI, data store or an
 * undeclared configuration model. Other accessors may run on the calling thread. Use each returned
 * service according to its own thread contract.
 *
 * @since 0.1.0
 */
public final class Zero {
    /**
     * Begins a player inventory request. Open on the global thread.
     *
     * @since 0.12.0
     */
    public ScopedInventory.Builder inventory(Player player) {
        return runtime.inventories().inventory(player);
    }

    /**
     * Retries this owner's pending inventory recovery without opening a new session.
     *
     * @since 0.12.0
     */
    public Execution<Boolean> retryInventoryRecovery(Player player) {
        return runtime.inventories().retryInventoryRecovery(player);
    }

    /**
     * Returns the plugin-owned recipe registry. Call on the global thread. Registrations survive
     * configuration reloads unless opted in and are removed on close.
     *
     * @since 0.11.0
     */
    public Recipes.Registry recipes() {
        return runtime.recipes();
    }

    /**
     * Plugin-scoped playback. May be obtained from any thread. No engine starts on lookup.
     *
     * @since 0.13.0
     */
    public Particles particles() {
        return runtime.particles();
    }

    private final ZeroRuntime runtime;

    Zero(ZeroRuntime runtime) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
    }

    /**
     * Starts building a Zero instance for a plugin that carries its own platform factory.
     *
     * <p>This is the progressive entry for an ordinary {@link JavaPlugin}: the class implements
     * {@link PlatformFactory}, and this overload resolves it. No scan and no declaration is
     * required; the returned builder can add declarations one at a time or hand the whole package
     * to {@link ZeroBuilder#scan(String)}. A plugin that does not implement the factory passes its
     * platform to {@link #builder(JavaPlugin, Platform)} instead.
     *
     * <pre>{@code
     * public final class MyPlugin extends JavaPlugin implements PlatformFactory {
     *     private Zero zero;
     *
     *     @Override
     *     public Platform create() {
     *         return PaperPlatform.create(this);
     *     }
     *
     *     @Override
     *     public void onEnable() {
     *         zero = Zero.builder(this).command(ShopCommand.class).enable();
     *     }
     * }
     * }</pre>
     *
     * @param plugin the host plugin, which must implement {@link PlatformFactory}
     * @return a single-use builder
     * @throws IllegalStateException when the plugin implements no platform factory
     * @since 0.8.0
     */
    public static ZeroBuilder builder(JavaPlugin plugin) {
        Objects.requireNonNull(plugin, "plugin");
        return builder(plugin, platformOf(plugin));
    }

    /**
     * Starts building a Zero instance for the given plugin and platform.
     *
     * @param plugin the host plugin
     * @param platform the platform implementation to wire
     * @return a single-use builder
     * @since 0.5.0
     */
    public static ZeroBuilder builder(JavaPlugin plugin, Platform platform) {
        return new ZeroBuilder(
                Objects.requireNonNull(plugin, "plugin"),
                Objects.requireNonNull(platform, "platform"));
    }

    /**
     * Resolves the platform a plugin carries through {@link PlatformFactory}. The progressive
     * {@link #builder(JavaPlugin)} entry uses this check.
     */
    static Platform platformOf(JavaPlugin plugin) {
        if (plugin instanceof PlatformFactory factory) {
            return factory.create();
        }
        throw new IllegalStateException(
                plugin.getClass().getName()
                        + " must implement PlatformFactory or supply an explicit platform"
                        + " (Zero.builder(plugin, platform))");
    }

    /**
     * Returns the UI facade. Its first use creates the backend on the global thread. Use the global
     * thread for UI operations.
     */
    public UiService ui() {
        return runtime.ui();
    }

    /** The scheduler owned by this instance. */
    public Scheduler scheduler() {
        return runtime.scheduler();
    }

    /**
     * The execution service owned by this instance: explicit global, asynchronous, region and
     * entity contexts plus non-blocking result chains. The same calls work on Paper and Folia; a
     * region or entity executor grants ownership of that chunk or entity only.
     *
     * <p>Obtaining the service is caller-safe. {@code global()} is the Paper main thread or the
     * Folia global region thread; {@code region(...)} owns a chunk; {@code entity(...)} follows one
     * entity; {@code async()} is a worker pool. There is no {@code main()} executor and no blocking
     * join. {@link #close()} cancels outstanding work.
     *
     * @return the execution service
     * @since 0.9.0
     */
    public ExecutionService executors() {
        return runtime.execution();
    }

    /**
     * The selection service owned by this instance: live player, entity and chunk queries plus
     * UUID-backed handles. Evaluate live selections and resolve handles on the global thread.
     *
     * @return the selection service
     * @since 0.6.0
     */
    public SelectionService selection() {
        return runtime.selection();
    }

    /**
     * The root signal scope owned by this instance: writable state, derived values, effects and
     * asynchronous signals. It is the same scope injected into components. Child scopes are created
     * with {@link SignalScope#fork()} and closed by their owner; the root scope itself is disposed
     * by {@link #close()}.
     *
     * @return the root signal scope
     * @since 0.7.0
     */
    public SignalScope signals() {
        return runtime.signals();
    }

    /**
     * Opens a top-level resource scope owned by this instance. Register listeners, tasks, commands
     * and closeable resources through the scope and close it when their common lifetime ends. This
     * instance closes every remaining top-level scope during {@link #close()}; closing one scope
     * does not affect another.
     *
     * <p>Thread affinity: the server global thread. On Folia, a callback running on a region thread
     * must hand the close to the global context explicitly with {@code
     * zero.executors().global().execute(scope::close)}.
     *
     * @return a new top-level scope
     * @throws dev.akinova.zero.kernel.runtime.ZeroException with {@code ZERO-5001} off the global
     *     thread or {@code ZERO-5002} after close
     * @since 0.10.0
     */
    public ZeroScope scope() {
        return runtime.scope();
    }

    /**
     * Opens a named top-level resource scope. The name is a diagnostic label used in cleanup
     * failure paths and scope-owned signal names; it need not be unique.
     *
     * <p>Thread affinity: the server global thread.
     *
     * @param name the scope label
     * @return a new top-level scope
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank
     * @throws dev.akinova.zero.kernel.runtime.ZeroException with {@code ZERO-5001} off the global
     *     thread or {@code ZERO-5002} after close
     * @since 0.10.0
     */
    public ZeroScope scope(String name) {
        return runtime.scope(name);
    }

    /**
     * Starts building a temporary listener for one event type. The returned builder is not
     * registered until {@link ZeroListener#register()} runs, and its handler decides whether the
     * listener removes itself after the first handled event.
     *
     * <pre>{@code
     * ZeroListener listener = zero.listener(PlayerInteractEvent.class)
     *         .filter(event -> event.getPlayer().equals(target) && event.getClickedBlock() != null)
     *         .eventHandler(event -> {
     *             event.getPlayer().sendMessage(Component.text("Block selected."));
     *             return true;
     *         })
     *         .build();
     * listener.register();
     * }</pre>
     *
     * <p>Use a component that implements a listener interface for listeners that live as long as
     * the plugin; use this method for the next matching event. The {@code Zero} instance owns every
     * temporary listener: {@link #close()} unregisters the ones that are still registered.
     *
     * <p>Thread affinity: building may run on any thread. Registration requires the server global
     * thread and fails with {@code ZERO-5001} otherwise; use after {@link #close()} fails with
     * {@code ZERO-5002}.
     *
     * @param eventType a concrete Bukkit event class
     * @param <E> the event type
     * @return a builder bound to this instance
     * @throws NullPointerException if {@code eventType} is {@code null}
     * @throws IllegalArgumentException when the class is not a Bukkit event
     * @since 0.9.0
     */
    public <E extends Event> ZeroListener.Builder<E> listener(Class<E> eventType) {
        return runtime.listener(eventType);
    }

    /**
     * Returns the same bound model on each call. To inject a model at startup, declare it with
     * {@link ZeroBuilder#config(Class)} or scan its package before enabling. Otherwise, the first
     * call binds it on the global thread and adds it to subsequent {@link #reload()} calls.
     *
     * @param type the configuration class annotated with {@code @ConfigFile}
     * @param <T> the configuration type
     * @return the bound model
     * @since 0.2.0
     */
    public <T extends ConfigModel> T config(Class<T> type) {
        return runtime.config(type);
    }

    /**
     * Returns the shared store for transactions and explicit flushes. First use opens the data
     * directory on the global thread. Leave shutdown to {@link #close()}.
     *
     * @return the data store
     * @since 0.2.0
     */
    public DataStore dataStore() {
        return runtime.dataStore();
    }

    /**
     * Returns the repository for an entity type. Use the global thread for this method and
     * repository operations. First access loads the entire JSON table synchronously.
     *
     * @param type the entity class annotated with {@code @Table}
     * @param <T> the entity type
     * @param <ID> the identifier type
     * @return the repository bound to this instance
     */
    public <T extends Entity<ID>, ID> Repository<T, ID> data(Class<T> type) {
        return runtime.data(type);
    }

    /** Returns the plugin's message facade. First use loads catalogs on the calling thread. */
    public Messages messages() {
        return runtime.messages();
    }

    /** The item renderer owned by this instance. */
    public ItemRenderer items() {
        return runtime.itemRenderer();
    }

    /** The host plugin. */
    public JavaPlugin plugin() {
        return runtime.plugin();
    }

    /** The plugin-scoped logger used by the library. */
    public Logger logger() {
        return runtime.logger();
    }

    /** Whether the instance is activated and has not been closed. */
    public boolean isRunning() {
        return runtime.isRunning();
    }

    /**
     * Reloads catalogs and bound configuration models on the global thread, then restarts tasks
     * whose delay or period uses a provider key. Other tasks and existing components remain in
     * place.
     *
     * <p>Model failures are independent. Validation failures preserve the previous values. If
     * {@code onReload()} throws, the new values remain installed. A failed timing provider leaves
     * the previous schedule running. Check the server log separately for catalog warnings.
     *
     * @return counts and diagnostics for this reload
     * @since 0.4.0
     */
    public ReloadReport reload() {
        return runtime.reload();
    }

    /**
     * Releases registrations and components, disposes the root signal scope and closes the data
     * store and platform. The built-in JSON store writes all open tables synchronously. Call this
     * on the global thread. Repeated calls have no effect.
     *
     * <p>On Folia, {@code onDisable} runs on the server's shutdown thread instead of the global
     * tick thread; while the server is stopping that context is accepted, so every cleanup step
     * still runs. An off-thread close during normal operation still fails with {@code ZERO-5001}.
     * Closing from inside a signal effect is allowed: the signal scope is marked closed immediately
     * and its node disposal completes at the end of the current dispatch.
     */
    public void close() {
        runtime.close();
    }
}
