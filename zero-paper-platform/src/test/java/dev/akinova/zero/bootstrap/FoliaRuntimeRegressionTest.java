package dev.akinova.zero.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.akinova.zero.Zero;
import dev.akinova.zero.api.entry.Platform;
import dev.akinova.zero.api.runtime.Ticks;
import dev.akinova.zero.bukkit.runtime.internal.TaskScheduler;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import dev.akinova.zero.platform.folia.FoliaPlatform;
import dev.akinova.zero.platform.folia.runtime.internal.FoliaRuntimeBackend;
import dev.akinova.zero.platform.folia.runtime.internal.FoliaRuntimeRules;
import dev.akinova.zero.platform.paper.PaperPlatform;
import io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.bukkit.Server;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

/** Regression coverage for the Folia shutdown and zero-delay scheduling findings. */
class FoliaRuntimeRegressionTest {

    private ServerMock server;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    void aShutdownThreadCloseRunsEveryCleanupStep() throws Exception {
        ShutdownAwareServer shutdown = new ShutdownAwareServer(server);
        JavaPlugin plugin = plugin(shutdown.proxy());
        ShutdownRecorderComponent.PRE_DESTROY.set(0);
        Zero zero =
                Zero.builder(plugin, PaperPlatform.create(plugin, new FoliaRuntimeBackend(plugin)))
                        .component(ShutdownRecorderComponent.class)
                        .enable();

        shutdown.tickThread.set(false);
        shutdown.stopping.set(true);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread shutdownThread =
                new Thread(
                        () -> {
                            try {
                                zero.close();
                            } catch (Throwable thrown) {
                                failure.set(thrown);
                            }
                        },
                        "RegionShutdownThread");
        shutdownThread.start();
        shutdownThread.join(10_000);

        assertThat(failure.get()).isNull();
        assertThat(zero.isRunning()).isFalse();
        assertThat(ShutdownRecorderComponent.PRE_DESTROY).hasValue(1);
        assertThatThrownBy(zero::scheduler)
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        thrown -> assertThat(thrown.code()).isEqualTo(ErrorCode.LIFECYCLE_CLOSED));
    }

    @Test
    void anOffThreadCloseDuringNormalOperationStillFails() throws Exception {
        ShutdownAwareServer shutdown = new ShutdownAwareServer(server);
        JavaPlugin plugin = plugin(shutdown.proxy());
        Zero zero =
                Zero.builder(plugin, PaperPlatform.create(plugin, new FoliaRuntimeBackend(plugin)))
                        .enable();
        shutdown.tickThread.set(false);
        shutdown.stopping.set(false);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread closer =
                new Thread(
                        () -> {
                            try {
                                zero.close();
                            } catch (Throwable thrown) {
                                failure.set(thrown);
                            }
                        },
                        "region-worker");
        closer.start();
        closer.join(10_000);

        assertThat(failure.get())
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        thrown ->
                                assertThat(thrown.code())
                                        .isEqualTo(ErrorCode.LIFECYCLE_OFF_THREAD));
        shutdown.tickThread.set(true);
        zero.close();
    }

    @Test
    void theFoliaServerStartupThreadCanEnableButRegionThreadsCannot() throws Exception {
        ShutdownAwareServer shutdown = new ShutdownAwareServer(server);
        // On Folia the plugin-enable thread is not the global tick thread.
        shutdown.tickThread.set(false);
        JavaPlugin plugin = plugin(shutdown.proxy());
        Platform platform = FoliaPlatform.create(plugin);
        Zero created = Zero.builder(plugin, platform).enable();
        try {
            assertThat(created.isRunning()).isTrue();

            Platform regionPlatform = FoliaPlatform.create(plugin);
            AtomicReference<Throwable> regionFailure = new AtomicReference<>();
            Thread region =
                    new Thread(
                            () -> {
                                try {
                                    Zero.builder(plugin, regionPlatform).enable();
                                } catch (Throwable failure) {
                                    regionFailure.set(failure);
                                }
                            },
                            "Folia Region Scheduler Thread #1");
            region.start();
            region.join(10_000);

            assertThat(regionFailure.get())
                    .isInstanceOfSatisfying(
                            ZeroException.class,
                            failure ->
                                    assertThat(failure.code())
                                            .isEqualTo(ErrorCode.LIFECYCLE_OFF_THREAD));
        } finally {
            shutdown.tickThread.set(true);
            created.close();
        }
    }

    @Test
    void foliaRulesNormaliseZeroDelayAndRecogniseShutdown() {
        ShutdownAwareServer shutdown = new ShutdownAwareServer(server);

        assertThat(FoliaRuntimeRules.repeatingInitialDelay(0)).isEqualTo(1);
        assertThat(FoliaRuntimeRules.repeatingInitialDelay(5)).isEqualTo(5);
        assertThat(FoliaRuntimeRules.isGlobalOrShutdownThread(shutdown.proxy())).isTrue();

        shutdown.tickThread.set(false);
        shutdown.stopping.set(true);
        assertThat(FoliaRuntimeRules.isGlobalOrShutdownThread(shutdown.proxy())).isTrue();
        shutdown.stopping.set(false);
        assertThat(FoliaRuntimeRules.isGlobalOrShutdownThread(shutdown.proxy())).isFalse();
    }

    @Test
    void aZeroDelayRepeatingTaskIsAcceptedUnderFoliaDelayRules() throws Exception {
        installFoliaDelayRules(server);
        JavaPlugin plugin = plugin(server);
        TaskScheduler scheduler = new TaskScheduler(new FoliaRuntimeBackend(plugin));

        assertThatCode(
                        () ->
                                scheduler.runRepeating(
                                        Ticks.zero(), Ticks.of(20), task -> task.cancel()))
                .doesNotThrowAnyException();
        scheduler.close();
    }

    @Test
    void aScheduledComponentWithTheDefaultZeroDelayActivatesUnderFoliaRules() throws Exception {
        installFoliaDelayRules(server);
        JavaPlugin plugin = plugin(server);
        Zero zero = null;
        try {
            zero =
                    Zero.builder(plugin, FoliaPlatform.create(plugin))
                            .component(PeriodicComponentFixture.class)
                            .enable();
            assertThat(zero.isRunning()).isTrue();
        } finally {
            if (zero != null) {
                zero.close();
            }
        }
    }

    private static void installFoliaDelayRules(ServerMock mocked)
            throws ReflectiveOperationException {
        GlobalRegionScheduler delegate = mocked.getGlobalRegionScheduler();
        GlobalRegionScheduler enforcing =
                new GlobalRegionScheduler() {
                    @Override
                    public void execute(Plugin plugin, Runnable run) {
                        delegate.execute(plugin, run);
                    }

                    @Override
                    public ScheduledTask run(Plugin plugin, Consumer<ScheduledTask> task) {
                        return delegate.run(plugin, task);
                    }

                    @Override
                    public ScheduledTask runDelayed(
                            Plugin plugin, Consumer<ScheduledTask> task, long delayTicks) {
                        if (delayTicks <= 0) {
                            throw new IllegalArgumentException("Delay ticks may not be <= 0");
                        }
                        return delegate.runDelayed(plugin, task, delayTicks);
                    }

                    @Override
                    public ScheduledTask runAtFixedRate(
                            Plugin plugin,
                            Consumer<ScheduledTask> task,
                            long initialDelayTicks,
                            long periodTicks) {
                        if (initialDelayTicks <= 0) {
                            throw new IllegalArgumentException(
                                    "Initial delay ticks may not be <= 0");
                        }
                        if (periodTicks <= 0) {
                            throw new IllegalArgumentException("Period ticks may not be <= 0");
                        }
                        return delegate.runAtFixedRate(
                                plugin, task, initialDelayTicks, periodTicks);
                    }

                    @Override
                    public void cancelTasks(Plugin plugin) {
                        delegate.cancelTasks(plugin);
                    }
                };
        Field field = ServerMock.class.getDeclaredField("foliaGlobalRegionScheduler");
        field.setAccessible(true);
        field.set(mocked, enforcing);
    }

    private JavaPlugin plugin(Server target) throws Exception {
        JavaPlugin plugin = MockBukkit.createMockPlugin("ZeroFoliaRules");
        Field server = JavaPlugin.class.getDeclaredField("server");
        server.setAccessible(true);
        server.set(plugin, target);
        return plugin;
    }

    /** A server proxy that can simulate Folia's shutdown thread and global tick thread. */
    private static final class ShutdownAwareServer {

        private final Server delegate;
        private final java.util.concurrent.atomic.AtomicBoolean tickThread =
                new java.util.concurrent.atomic.AtomicBoolean(true);
        private final java.util.concurrent.atomic.AtomicBoolean stopping =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        private final Server proxy;

        private ShutdownAwareServer(Server delegate) {
            this.delegate = delegate;
            this.proxy =
                    (Server)
                            Proxy.newProxyInstance(
                                    Server.class.getClassLoader(),
                                    new Class<?>[] {Server.class},
                                    (ignored, method, arguments) -> {
                                        if (method.getName().equals("isGlobalTickThread")) {
                                            return tickThread.get();
                                        }
                                        if (method.getName().equals("isStopping")) {
                                            return stopping.get();
                                        }
                                        try {
                                            return method.invoke(delegate, arguments);
                                        } catch (InvocationTargetException failure) {
                                            throw failure.getCause();
                                        }
                                    });
        }

        private Server proxy() {
            return proxy;
        }
    }
}
