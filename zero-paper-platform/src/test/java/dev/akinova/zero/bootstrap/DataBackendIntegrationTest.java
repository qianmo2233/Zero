package dev.akinova.zero.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;

import dev.akinova.zero.Zero;
import dev.akinova.zero.kernel.data.DataStore;
import dev.akinova.zero.kernel.data.Entity;
import dev.akinova.zero.kernel.data.Repository;
import dev.akinova.zero.kernel.data.spi.DataBackend;
import dev.akinova.zero.kernel.data.spi.DataBackendContext;
import dev.akinova.zero.platform.paper.PaperPlatform;
import dev.akinova.zero.testfixtures.progressive.CountingPlatform;
import dev.akinova.zero.testfixtures.progressive.PlainPlugin;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.bukkit.plugin.PluginDescriptionFile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

class DataBackendIntegrationTest {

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
                                "ZeroBackend", "1.0.0", PlainPlugin.class.getName()));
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
    void customBackendReplacesThePlatformStoreAndFollowsZeroLifecycle() {
        CountingPlatform platform = new CountingPlatform(PaperPlatform.create(plugin));
        AtomicInteger opened = new AtomicInteger();
        AtomicInteger closed = new AtomicInteger();
        AtomicInteger attached = new AtomicInteger();
        AtomicReference<DataBackendContext> captured = new AtomicReference<>();
        DataBackend backend =
                new DataBackend() {
                    @Override
                    public void attach(DataBackendContext context) {
                        attached.incrementAndGet();
                        captured.set(context);
                    }

                    @Override
                    public DataStore open(DataBackendContext context) {
                        opened.incrementAndGet();
                        assertThat(context).isSameAs(captured.get());
                        return new StubStore(closed);
                    }
                };

        zero =
                Zero.builder(plugin, platform)
                        .data("custom-data")
                        .dataFlushTimeout(Duration.ofMillis(1234))
                        .dataBackend(backend)
                        .enable();

        assertThat(opened).hasValue(0);
        assertThat(attached).hasValue(1);
        assertThat(captured.get()).isNotNull();
        assertThat(platform.dataStore).hasValue(0);
        assertThat(plugin.getDataFolder().toPath().resolve("custom-data")).doesNotExist();

        DataStore store = zero.dataStore();
        assertThat(opened).hasValue(1);
        assertThat(attached).hasValue(1);
        assertThat(platform.dataStore).hasValue(0);
        assertThat(zero.dataStore()).isSameAs(store);
        assertThat(captured.get().dataDirectory())
                .isEqualTo(plugin.getDataFolder().toPath().resolve("custom-data"));
        assertThat(captured.get().logger()).isEqualTo(plugin.getLogger());
        assertThat(captured.get().flushTimeout()).isEqualTo(Duration.ofMillis(1234));
        assertThat(captured.get().isServerThread()).isTrue();
        assertThat(closed).hasValue(0);

        zero.close();
        zero = null;
        assertThat(closed).hasValue(1);
        assertThat(platform.close).hasValue(1);
    }

    private static final class StubStore implements DataStore {

        private final AtomicInteger closed;

        private StubStore(AtomicInteger closed) {
            this.closed = closed;
        }

        @Override
        public <T extends Entity<ID>, ID> Repository<T, ID> repository(Class<T> type) {
            throw new UnsupportedOperationException("stub store has no repositories");
        }

        @Override
        public Transaction transaction() {
            throw new UnsupportedOperationException("stub store has no transactions");
        }

        @Override
        public void flush() {}

        @Override
        public void close() {
            closed.incrementAndGet();
        }
    }
}
