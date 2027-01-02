package dev.akinova.zero.benchmarks;

import static dev.akinova.zero.api.particle.Particles.sphere;
import static dev.akinova.zero.particle.ZeroParticle.*;

import dev.akinova.zero.api.particle.Shape;
import dev.akinova.zero.particle.Animation;
import dev.akinova.zero.particle.Vec;

import org.bukkit.Particle;
import org.openjdk.jmh.annotations.*;
import org.openjdk.jmh.infra.Blackhole;

import java.util.concurrent.TimeUnit;

/** CPU-only paths, deliberately excluding scheduling, world reads and packets. */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
public class ParticleBenchmark {
    private final Shape globe = sphere(Particle.FLAME).samples(256).radius(3);
    private final Animation field =
            emitter(Particle.SNOWFLAKE)
                    .durationTicks(60)
                    .lifetimeTicks(20)
                    .ratePerTick(8)
                    .velocity(n -> vec(Math.sin(n), 0.2, Math.cos(n)))
                    .gravity(0.02);
    private final Animation timeline =
            sequence(magicCircle(), parallel(field, wings(Particle.END_ROD)));

    @Benchmark
    public void sphere256(Blackhole sink) {
        globe.sample(
                (x, y, z) -> {
                    sink.consume(x);
                    sink.consume(y);
                    sink.consume(z);
                });
    }

    @Benchmark
    public Vec integrate256() {
        Vec position = Vec.ZERO;
        Vec velocity = vec(0.2, 0.35, 0.1);
        for (int i = 0; i < 256; i++) {
            velocity = velocity.add(position.scale(-0.02));
            position = position.add(velocity);
        }
        return position;
    }

    @Benchmark
    public void seekToFrame120(Blackhole sink) {
        timeline.preview(120, (v, shape) -> sink.consume(v));
    }
}
