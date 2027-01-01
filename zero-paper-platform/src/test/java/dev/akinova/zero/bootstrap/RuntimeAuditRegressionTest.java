package dev.akinova.zero.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import dev.akinova.zero.Zero;
import dev.akinova.zero.ZeroBuilder;
import dev.akinova.zero.api.runtime.Ticks;
import dev.akinova.zero.api.runtime.scope.ZeroScope;
import dev.akinova.zero.api.runtime.signal.Signal;
import dev.akinova.zero.api.runtime.signal.SignalScope;
import dev.akinova.zero.bootstrap.runtimeonly.RuntimeOnlyCommand;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import dev.akinova.zero.testfixtures.progressive.PlainPlugin;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.bukkit.plugin.PluginDescriptionFile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

/** Regression coverage for the runtime audit findings that need a full composition root. */
class RuntimeAuditRegressionTest {

    private ServerMock server;
    private PlainPlugin plugin;
    private Zero zero;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        plugin =
                MockBukkit.loadWith(
                        PlainPlugin.class,
                        new PluginDescriptionFile(
                                "ZeroRuntimeAudit", "1.0.0", PlainPlugin.class.getName()));
    }

    @AfterEach
    void tearDown() {
        if (zero != null) {
            zero.close();
            zero = null;
        }
        MockBukkit.unmock();
    }

    @Test
    void enableOffTheGlobalThreadIsRejectedBeforeActivation() throws Exception {
        AtomicReference<Zero> created = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread thread =
                new Thread(
                        () -> {
                            try {
                                created.set(Zero.builder(plugin).enable());
                            } catch (Throwable thrown) {
                                failure.set(thrown);
                            }
                        },
                        "off-thread-enable");
        thread.start();
        thread.join(10_000);

        assertThat(failure.get())
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        zeroFailure ->
                                assertThat(zeroFailure.code())
                                        .isEqualTo(ErrorCode.LIFECYCLE_OFF_THREAD));
        assertThat(created.get()).isNull();
    }

    @Test
    void closingZeroInsideASignalEffectRunsEveryCleanupStep() {
        zero = Zero.builder(plugin).enable();
        Path lock = plugin.getDataFolder().toPath().resolve("data").resolve(".lock");
        zero.dataStore();
        assertThat(Files.exists(lock)).isTrue();
        SignalScope root = zero.signals();
        Signal<Integer> trigger = root.state(0);
        AtomicReference<Throwable> closeFailure = new AtomicReference<>();
        root.effect(
                ref -> {
                    if (ref.watch(trigger) == 1) {
                        closeFailure.set(catchThrowable(zero::close));
                    }
                });

        trigger.set(1);

        assertThat(closeFailure.get()).isNull();
        assertThat(zero.isRunning()).isFalse();
        assertThat(root.isClosed()).isTrue();
        assertThat(Files.exists(lock)).isFalse();
        assertThatThrownBy(zero::scheduler)
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        failure ->
                                assertThat(failure.code()).isEqualTo(ErrorCode.LIFECYCLE_CLOSED));
        zero = null;
    }

    @Test
    void reloadWhileClosingIsRejected() {
        zero = Zero.builder(plugin).enable();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        ZeroScope scope = zero.scope("reload-during-close");
        scope.onClose(() -> failure.set(catchThrowable(zero::reload)));

        zero.close();
        Zero closed = zero;
        zero = null;

        assertThat(failure.get())
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        zeroFailure ->
                                assertThat(zeroFailure.code())
                                        .isEqualTo(ErrorCode.LIFECYCLE_CLOSED));
        assertThat(closed.isRunning()).isFalse();
    }

    @Test
    void anOffThreadCloseDuringShutdownFailsWithTheThreadCode() throws Exception {
        zero = Zero.builder(plugin).enable();
        ZeroScope scope = zero.scope("blocking");
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch attempt = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(1);
        scope.onClose(
                () -> {
                    entered.countDown();
                    try {
                        attempt.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                });

        AtomicReference<Throwable> asyncFailure = new AtomicReference<>();
        AtomicBoolean asyncReturned = new AtomicBoolean();
        Thread closer =
                new Thread(
                        () -> {
                            try {
                                entered.await(5, TimeUnit.SECONDS);
                                try {
                                    zero.close();
                                    asyncReturned.set(true);
                                } catch (Throwable failure) {
                                    asyncFailure.set(failure);
                                }
                            } catch (InterruptedException interrupted) {
                                Thread.currentThread().interrupt();
                            } finally {
                                attempt.countDown();
                                finished.countDown();
                            }
                        },
                        "off-thread-close");
        closer.start();

        zero.close();
        closer.join(5_000);
        zero = null;

        assertThat(finished.getCount()).isZero();
        assertThat(asyncReturned).isFalse();
        assertThat(asyncFailure.get())
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        failure ->
                                assertThat(failure.code())
                                        .isEqualTo(ErrorCode.LIFECYCLE_OFF_THREAD));
    }

    @Test
    void aRuntimeOnlyCommandInTheScannedPackageIsSkippedAndInstalledByAScope() {
        ZeroBuilder builder = Zero.builder(plugin).scan("dev.akinova.zero.bootstrap.runtimeonly");
        zero = builder.enable();
        assertThat(server.getCommandMap().getCommand("runtimeonly")).isNull();

        RuntimeOnlyCommand command = new RuntimeOnlyCommand(7);
        ZeroScope scope = zero.scope("round-7");
        scope.command(command);

        org.bukkit.command.Command root = server.getCommandMap().getCommand("runtimeonly");
        assertThat(root).isNotNull();
        assertThat(root.execute(server.getConsoleSender(), "runtimeonly", new String[] {"run"}))
                .isTrue();
        assertThat(RuntimeOnlyCommand.runs()).isEqualTo(1);

        assertThatThrownBy(() -> Zero.builder(plugin).command(RuntimeOnlyCommand.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("runtimeOnly");

        scope.close();
        assertThat(server.getCommandMap().getCommand("runtimeonly")).isNull();
    }

    @Test
    void overriddenLifecycleCallbacksRunOnceInARunningRuntime() {
        BaseLifecycleComponent.RUNS.set(0);
        zero = Zero.builder(plugin).component(OverridingLifecycleComponent.class).enable();
        zero.close();
        zero = null;

        assertThat(BaseLifecycleComponent.RUNS).hasValue(1);
    }

    @Test
    void scopeCloseInsideItsOwnSignalEffectDisposesTheSignalGraph() {
        zero = Zero.builder(plugin).enable();
        ZeroScope scope = zero.scope("signal-close");
        SignalScope signals = scope.signals();
        Signal<Integer> value = signals.state(0);
        int[] runs = new int[1];
        signals.effect(
                ref -> {
                    if (ref.watch(value) == 1) {
                        scope.close();
                    }
                    runs[0]++;
                });

        value.set(1);

        assertThat(scope.isClosed()).isTrue();
        assertThat(signals.isClosed()).isTrue();
        assertThat(runs[0]).isEqualTo(2);
        assertThatThrownBy(() -> value.set(2))
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        failure -> assertThat(failure.code()).isEqualTo(ErrorCode.SIGNAL_DISPOSED));
        zero = null;
    }

    @Test
    void aCommandInstanceOwnsTheSamePlayerCacheLifetimeAsAComponent() {
        zero = Zero.builder(plugin).command(ManagedCacheCommand.class).enable();
        org.mockbukkit.mockbukkit.entity.PlayerMock player = server.addPlayer("Cached");
        ManagedCacheCommand.INSTANCE.sessions.put(player.getUniqueId(), "session");

        server.getPluginManager()
                .callEvent(
                        new org.bukkit.event.player.PlayerQuitEvent(
                                player, net.kyori.adventure.text.Component.empty(), null));

        assertThat(ManagedCacheCommand.INSTANCE.sessions).isEmpty();
    }

    @Test
    void aSchedulerTaskScheduledBeforeCloseNeverRuns() {
        zero = Zero.builder(plugin).enable();
        AtomicBoolean ran = new AtomicBoolean();
        zero.scheduler().runLater(Ticks.of(1), () -> ran.set(true));

        zero.close();
        zero = null;
        server.getScheduler().performTicks(3);

        assertThat(ran).isFalse();
    }
}
