package dev.akinova.zero.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.akinova.zero.Zero;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import dev.akinova.zero.platform.paper.PaperPlatform;
import dev.akinova.zero.testfixtures.demo.TestPlugin;
import dev.akinova.zero.testfixtures.signal.SignalConsumer;
import dev.akinova.zero.testfixtures.signal.SignalState;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import org.bukkit.plugin.PluginDescriptionFile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

class ZeroSignalIntegrationTest {

    private ServerMock server;
    private TestPlugin plugin;
    private Zero zero;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        plugin =
                MockBukkit.loadWith(
                        TestPlugin.class,
                        new PluginDescriptionFile(
                                "ZeroSignal", "1.0.0", TestPlugin.class.getName()));
        SignalState.EVENTS.clear();
        SignalState.INSTANCE = null;
        SignalState.FAIL_CLEANUP = false;
        SignalConsumer.INSTANCE = null;
    }

    @AfterEach
    void tearDown() {
        if (zero != null) {
            zero.close();
        }
        MockBukkit.unmock();
    }

    @Test
    void injectsTheScopeAndDisposesTheGraph() {
        zero =
                Zero.builder(plugin, PaperPlatform.create(plugin))
                        .scan("dev.akinova.zero.testfixtures.signal")
                        .enable();

        SignalState state = SignalState.INSTANCE;
        assertThat(state).isNotNull();
        assertThat(state.signals()).isSameAs(zero.signals());
        assertThat(SignalConsumer.INSTANCE.state()).isSameAs(state);
        assertThat(SignalState.EVENTS).contains("effect:stock=10");

        state.stock().set(5);
        assertThat(SignalState.EVENTS).contains("effect:stock=5");

        zero.close();
        assertThat(SignalState.EVENTS).contains("preDestroy", "effect:stock=0", "cleanup");
        assertThatThrownBy(() -> state.stock().set(1))
                .isInstanceOf(ZeroException.class)
                .satisfies(
                        failure ->
                                assertThat(((ZeroException) failure).code())
                                        .isSameAs(ErrorCode.SIGNAL_DISPOSED));
    }

    @Test
    void logsDisposalFailuresWithTheSignalCode() {
        List<LogRecord> records = new CopyOnWriteArrayList<>();
        Handler handler =
                new Handler() {
                    @Override
                    public void publish(LogRecord record) {
                        records.add(record);
                    }

                    @Override
                    public void flush() {}

                    @Override
                    public void close() {}
                };
        plugin.getLogger().addHandler(handler);
        try {
            zero =
                    Zero.builder(plugin, PaperPlatform.create(plugin))
                            .scan("dev.akinova.zero.testfixtures.signal")
                            .enable();
            assertThat(SignalState.EVENTS).contains("effect:stock=10");

            SignalState.FAIL_CLEANUP = true;
            zero.close();
        } finally {
            plugin.getLogger().removeHandler(handler);
        }

        assertThat(records)
                .anySatisfy(
                        record ->
                                assertThat(record.getMessage())
                                        .contains(ErrorCode.SIGNAL_DISPOSE_FAILED.code()));
    }
}
