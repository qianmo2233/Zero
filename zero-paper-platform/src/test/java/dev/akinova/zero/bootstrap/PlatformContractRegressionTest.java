package dev.akinova.zero.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.akinova.zero.Zero;
import dev.akinova.zero.api.entry.Platform;
import dev.akinova.zero.api.runtime.execution.ExecutionService;
import dev.akinova.zero.api.runtime.selection.SelectionService;
import dev.akinova.zero.bukkit.runtime.execution.internal.BukkitExecutionService;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import dev.akinova.zero.platform.paper.PaperPlatform;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;

/** Platform.close() owns the execution service and selection lifetime promised by {@code Zero}. */
class PlatformContractRegressionTest {

    private ServerMock server;
    private PluginMock plugin;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        plugin = MockBukkit.createMockPlugin("ZeroPlatformContract");
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    void platformCloseClosesTheExecutionServiceAndSelectionService() {
        Platform platform = PaperPlatform.create(plugin);
        ExecutionService executors = platform.execution();
        SelectionService selection = platform.selection();

        platform.close();

        assertThatThrownBy(() -> executors.global().execute(() -> {}))
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        failure ->
                                assertThat(failure.code()).isEqualTo(ErrorCode.LIFECYCLE_CLOSED));
        assertThatThrownBy(selection::onlinePlayers)
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        failure ->
                                assertThat(failure.code()).isEqualTo(ErrorCode.LIFECYCLE_CLOSED));
    }

    @Test
    void runtimeClosesAnAutoCloseableExecutionServiceEvenWhenThePlatformForgets() {
        Platform delegate = PaperPlatform.create(plugin);
        BukkitExecutionService tracked = new BukkitExecutionService(plugin, delegate.runtime());
        Platform leaking =
                (Platform)
                        Proxy.newProxyInstance(
                                Platform.class.getClassLoader(),
                                new Class<?>[] {Platform.class},
                                (proxy, method, arguments) -> {
                                    if (method.getName().equals("execution")) {
                                        return tracked;
                                    }
                                    if (method.getName().equals("close")) {
                                        delegate.close();
                                        return null;
                                    }
                                    try {
                                        return method.invoke(delegate, arguments);
                                    } catch (InvocationTargetException failure) {
                                        throw failure.getCause();
                                    }
                                });
        Zero zero = Zero.builder(plugin, leaking).enable();
        ExecutionService executors = zero.executors();
        AtomicInteger runs = new AtomicInteger();

        zero.close();

        assertThatThrownBy(() -> executors.global().execute(runs::incrementAndGet))
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        failure ->
                                assertThat(failure.code()).isEqualTo(ErrorCode.LIFECYCLE_CLOSED));
        server.getScheduler().performTicks(2);
        assertThat(runs).hasValue(0);
    }

    @Test
    void aSelectionCapturedBeforeZeroCloseRejectsLiveOperations() {
        Zero zero = Zero.builder(plugin, PaperPlatform.create(plugin)).enable();
        SelectionService selection = zero.selection();

        zero.close();

        assertThatThrownBy(selection::onlinePlayers)
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        failure ->
                                assertThat(failure.code()).isEqualTo(ErrorCode.LIFECYCLE_CLOSED));
    }
}
