package dev.akinova.zero.particle;

import static dev.akinova.zero.api.particle.Particles.*;
import static java.lang.Math.*;

import dev.akinova.zero.api.particle.*;
import java.util.*;
import java.util.function.DoubleFunction;
import org.bukkit.Particle;

/**
 * Pure factories for plugin authors. Register extension() once per ZeroBuilder. All descriptions
 * are reusable across sessions. No static engine or registration.
 *
 * @since 0.13.0
 */
public final class ZeroParticle {
    static final int DEFAULT_LIVE = 8192, DEFAULT_DRAWS = 4096;

    private ZeroParticle() {}

    public static final Part DISK = new Part("vortex/disk");
    public static final Part OUTER_EMITTER = new Part("outer");
    public static final Part CORE = new Part("vortex/core");
    public static final Part COLLAPSE = new Part("collapse");

    public static Particles.Extension extension() {
        return extension(DEFAULT_LIVE, DEFAULT_DRAWS, 65536);
    }

    /** Limits are per playback. Visual samples and collision/event state have separate budgets. */
    public static Particles.Extension extension(
            int liveParticles, int drawsPerTick, int eventHistory) {
        Animation.positive(liveParticles);
        Animation.positive(drawsPerTick);
        Animation.positive(eventHistory);
        return () -> new ParticleEngine(liveParticles, drawsPerTick, eventHistory);
    }

    public static Vec vec(double x, double y, double z) {
        return new Vec(x, y, z);
    }

    public static DoubleFunction<Vec> curve(DoubleFunction<Vec> function) {
        return Objects.requireNonNull(function);
    }

    public static DoubleFunction<Vec> bezier(Vec start, Vec control, Vec end) {
        return t -> start.lerp(control, t).lerp(control.lerp(end, t), t);
    }

    public static double smooth(double t) {
        return t * t * (3 - 2 * t);
    }

    public static double bounce(double restitution) {
        if (Animation.finite(restitution) < 0 || restitution > 1)
            throw new IllegalArgumentException("Restitution must be between zero and one");
        return restitution;
    }

    private static Animation group(Animation.Kind kind, Effect<?>... parts) {
        var children = new LinkedHashMap<String, Animation>();
        for (int i = 0; i < parts.length; i++) children.put("part" + i, Animation.from(parts[i]));
        return new Animation(kind, children, new Animation.Config());
    }

    public static Animation parallel(Effect<?>... layers) {
        return group(Animation.Kind.PARALLEL, layers);
    }

    public static Animation sequence(Effect<?>... steps) {
        return group(Animation.Kind.SEQUENCE, steps);
    }

    public static Animation delay(int ticks) {
        return parallel().durationTicks(ticks);
    }

    public static Animation repeat(Effect<?> effect) {
        Animation child = Animation.from(effect);
        return group(Animation.Kind.REPEAT, child).everyTicks(child.ticks());
    }

    public static Animation frame(int ticks, Painter painter) {
        return Animation.node(
                Animation.Kind.FRAME,
                c -> {
                    c.duration = Animation.positive(ticks);
                    c.painter = Objects.requireNonNull(painter);
                });
    }

    public static Animation emitter(Particle particle) {
        return emitter(point(particle));
    }

    public static Animation emitter(Shape shape) {
        shape.validate();
        return Animation.node(
                Animation.Kind.EMIT,
                c -> {
                    c.shape = shape;
                    c.duration = 20;
                });
    }

    public static Animation projectile(Particle particle) {
        return emitter(particle)
                .with(
                        c -> {
                            c.projectile = true;
                            c.duration = 0;
                            c.lifetime = 100;
                            c.velocity = i -> vec(0, 0, 1);
                        });
    }

    public static Animation aura(Particle particle) {
        Shape glow = point(particle);
        return frame(
                60,
                (tick, t, out) -> {
                    for (int i = 0; i < 24; i++) {
                        double a = TAU * i / 24 + tick * 0.09;
                        out.accept(vec(cos(a), 0.35 + 0.23 * sin(3 * a + TAU * t), sin(a)), glow);
                    }
                });
    }

    public static Animation spiral(Particle particle) {
        Shape glow = point(particle);
        return frame(
                40,
                (tick, t, out) -> {
                    for (int i = 0; i < 28; i++) {
                        double h = i / 28.0, a = 2 * TAU * (h - t);
                        out.accept(vec(cos(a), h * 2, sin(a)), glow);
                    }
                });
    }

    public static Animation wings(Particle particle) {
        Shape feather = point(particle);
        return frame(
                        100,
                        (tick, t, out) -> {
                            double flap = 0.45 + 0.35 * sin(6 * PI * t);
                            for (int side = -1; side <= 1; side += 2) {
                                for (int k = 0; k < 9; k++) {
                                    double s = k / 8.0;
                                    for (int i = 1; i <= 7; i++) {
                                        double f = i / 7.0, span = (1.9 - 1.25 * s) * f;
                                        out.accept(
                                                vec(
                                                        side * span * cos(flap),
                                                        1.35
                                                                + sin(f * 1.9) * (1.3 - 2 * s)
                                                                - f * f * 0.3,
                                                        -0.24 - span * sin(flap)),
                                                feather);
                                    }
                                }
                            }
                        })
                .followYaw(true);
    }

    public static Animation trail(Particle particle) {
        return Animation.node(
                Animation.Kind.TRAIL,
                c -> {
                    c.shape = point(particle);
                    c.duration = 80;
                });
    }

    public static Animation shockwave() {
        return shockwave(Particle.CLOUD);
    }

    public static Animation shockwave(Particle particle) {
        Shape dot = point(particle);
        return frame(
                14,
                (tick, t, out) -> {
                    double r = 0.1 + 3 * t * (2 - t);
                    for (int i = 0; i < 42; i++) {
                        double a = TAU * i / 42;
                        out.accept(vec(r * cos(a), 0.12, r * sin(a)), dot);
                    }
                });
    }

    public static Animation magicCircle() {
        Shape dot = point(Particle.ENCHANT);
        Animation star =
                frame(
                                80,
                                (tick, t, out) -> {
                                    for (int i = 0; i < 6; i++) {
                                        double a = TAU * i / 6, b = a + TAU / 3;
                                        for (int j = 0; j < 12; j++)
                                            out.accept(
                                                    vec(cos(a), 0, sin(a))
                                                            .lerp(vec(cos(b), 0, sin(b)), j / 12.0),
                                                    dot);
                                    }
                                })
                        .rotate(0.035);
        return parallel(
                star, repeat(ring(Particle.END_ROD).radius(1.12)).everyTicks(3).durationTicks(80));
    }

    public static Animation blackHole() {
        var outer =
                emitter(Particle.PORTAL)
                        .durationTicks(56)
                        .lifetimeTicks(24)
                        .ratePerTick(3)
                        .along(t -> vec(cos(8 * TAU * t), 0, sin(8 * TAU * t)))
                        .velocity(i -> vec(0, (i % 3 - 1) * 0.009, 0))
                        .acceleration(p -> p.position().scale(-0.004));
        var disk =
                parallel()
                        .add(OUTER_EMITTER, outer)
                        .add(
                                new Part("inner"),
                                spiral(Particle.REVERSE_PORTAL).scale(0.55).durationTicks(80));
        var core =
                repeat(sphere(Particle.SMOKE).radius(0.23).samples(18))
                        .everyTicks(2)
                        .durationTicks(80);
        var vortex = parallel().add(new Part("disk"), disk).add(new Part("core"), core);
        return sequence()
                .add(new Part("vortex"), vortex)
                .add(COLLAPSE, shockwave(Particle.END_ROD));
    }

    public static Animation meteorShower() {
        return emitter(Particle.FLAME)
                .durationTicks(50)
                .ratePerTick(2)
                .lifetimeTicks(22)
                .offset(0, 8, 0)
                .along(t -> vec(4 * cos(37 * t), 0, 4 * sin(53 * t)))
                .velocity(i -> vec(0.08, -0.28 - (i % 7) * 0.01, 0.04))
                .gravity(0.012);
    }

    public static Animation lightning() {
        Shape spark = point(Particle.ELECTRIC_SPARK);
        return frame(
                8,
                (tick, t, out) -> {
                    Vec previous = Vec.ZERO;
                    for (int i = 1; i <= 9; i++) {
                        double a = i * 71 + tick / 2 * 19;
                        Vec next = vec(0.34 * sin(a), i * 0.7, 0.4 * cos(2 * a));
                        for (int j = 0; j < 6; j++) out.accept(previous.lerp(next, j / 6.0), spark);
                        previous = next;
                    }
                });
    }
}
