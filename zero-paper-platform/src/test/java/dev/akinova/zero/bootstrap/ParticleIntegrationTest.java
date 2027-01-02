package dev.akinova.zero.bootstrap;

import static dev.akinova.zero.api.particle.Particles.*;
import static org.assertj.core.api.Assertions.*;

import dev.akinova.zero.Zero;
import dev.akinova.zero.ZeroBuilder;
import dev.akinova.zero.api.particle.*;
import dev.akinova.zero.platform.paper.PaperPlatform;
import dev.akinova.zero.testfixtures.demo.TestPlugin;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.plugin.PluginDescriptionFile;
import org.junit.jupiter.api.*;
import org.mockbukkit.mockbukkit.*;

class ParticleIntegrationTest {
    private ServerMock server;
    private ZeroBuilder builder;
    private Zero zero;
    private Location origin;
    private final AtomicInteger opened = new AtomicInteger();
    private final AtomicInteger closed = new AtomicInteger();
    private final AtomicInteger accepted = new AtomicInteger();
    private final AtomicInteger failures = new AtomicInteger();

    @BeforeEach
    void setup() {
        server = MockBukkit.mock();
        TestPlugin plugin =
                MockBukkit.loadWith(
                        TestPlugin.class,
                        new PluginDescriptionFile(
                                "ParticleIntegration", "1.0.0", TestPlugin.class.getName()));
        builder = Zero.builder(plugin, PaperPlatform.create(plugin));
        origin = server.addSimpleWorld("demo").getSpawnLocation();
    }

    @AfterEach
    void shutdown() {
        if (zero != null) zero.close();
        MockBukkit.unmock();
    }

    private final Effect<Playback> request =
            ctx -> {
                ctx.initialize(e -> accepted.incrementAndGet(), err -> failures.incrementAndGet());
                return new Playback() {
                    public State state() {
                        return State.PENDING;
                    }

                    public void stop() {}
                };
            };

    private Particles.Engine engine() {
        opened.incrementAndGet();
        return closed::incrementAndGet;
    }

    @Test
    void isolatedLazyService() {
        zero = builder.particleExtension(this::engine).enable();
        var fx = zero.particles();
        var first = fx.play(origin, ring(Particle.FLAME));
        first.stop();
        first.stop();
        assertThat(first.state()).isEqualTo(Playback.State.STOPPED);
        assertThat(opened.get()).isZero();
        fx.play(origin, request);
        fx.play(origin, request);
        assertThat(opened.get()).isZero();
        server.getScheduler().performTicks(3);
        assertThat(opened.get()).isOne();
        assertThat(accepted.get()).isEqualTo(2);
        fx.play(origin, request);
        assertThat(accepted.get()).isEqualTo(3);
        zero.close();
        zero.close();
        assertThat(closed.get()).isOne();
        assertThatThrownBy(() -> fx.play(origin, request)).hasMessageContaining("closed");
    }

    @Test
    void missingExtensionAndBadDataFailBeforeScheduling() {
        zero = builder.enable();
        assertThatThrownBy(() -> zero.particles().play(origin, request))
                .hasMessageContaining("particleExtension");
        assertThatThrownBy(() -> zero.particles().play(origin, point(Particle.DUST)))
                .hasMessageContaining("Missing data");
    }

    @Test
    void rollbackAndRetry() {
        zero =
                builder.particleExtension(
                                () -> {
                                    if (opened.incrementAndGet() == 1)
                                        throw new IllegalStateException("factory failure");
                                    return closed::incrementAndGet;
                                })
                        .enable();
        var fx = zero.particles();
        fx.play(origin, request);
        fx.play(origin, request);
        server.getScheduler().performTicks(2);
        assertThat(failures.get()).isEqualTo(2);
        fx.play(origin, request);
        server.getScheduler().performTicks(2);
        assertThat(accepted.get()).isOne();
        assertThat(opened.get()).isEqualTo(2);
    }

    @Test
    void closingWhileQueuedDoesNotOpen() {
        zero = builder.particleExtension(this::engine).enable();
        zero.particles().play(origin, request);
        zero.close();
        server.getScheduler().performTicks(2);
        assertThat(opened.get()).isZero();
        assertThat(failures.get()).isOne();
    }

    @Test
    void twoFirstRequestsShareOneInitialization() throws Exception {
        zero = builder.particleExtension(this::engine).enable();
        var fx = zero.particles();
        var start = new java.util.concurrent.CyclicBarrier(2);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Playback> first =
                    () -> {
                        start.await(3, java.util.concurrent.TimeUnit.SECONDS);
                        return fx.play(origin, request);
                    };
            var a = pool.submit(first);
            var b = pool.submit(first);
            assertThat(a.get()).isNotSameAs(b.get());
        }
        server.getScheduler().performTicks(3);
        assertThat(opened.get()).isOne();
        assertThat(accepted.get()).isEqualTo(2);
    }
}
