package dev.akinova.zero.api.particle;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Entity;

/**
 * Plugin-owned service. Submit from any thread using a stable location or an entity reference.
 * Static factories have no side effects. The owner closes the service on shutdown.
 *
 * @since 0.13.0
 */
public interface Particles extends AutoCloseable {
    <H extends Playback> H play(Location center, Effect<H> effect);

    <H extends Playback> H play(Entity anchor, Effect<H> effect);

    /** Parse and play one /particle command anchored at a position. @since 0.13.0 */
    default Playback play(Location center, String command) {
        return play(center, fromCommand(command));
    }

    /** Parse and play one /particle command using the entity as its source. @since 0.13.0 */
    default Playback play(Entity anchor, String command) {
        return play(anchor, fromCommand(command));
    }

    /**
     * Factory registered at configuration time and called lazily on the global thread.
     *
     * @since 0.13.0
     */
    @FunctionalInterface
    interface Extension {
        Engine open();
    }

    /**
     * One lazy engine per plugin, closed before its execution service.
     *
     * @since 0.13.0
     */
    interface Engine extends AutoCloseable {
        @Override
        void close();
    }

    @Override
    void close();

    /**
     * Parse a single Java Edition /particle command into a reusable point draw. Coordinates and
     * audience are bound at playback. No command is ever executed. Block and item payloads require
     * the platform material registry.
     *
     * @throws IllegalArgumentException for invalid syntax or unsupported options
     * @since 0.13.0
     */
    static Shape fromCommand(String command) {
        return ParticleCommand.parse(command);
    }

    static Shape point(Particle particle) {
        return Shape.of(Shape.Kind.POINT, particle, 1);
    }

    static Shape burst(Particle particle) {
        return burst(particle, 24);
    }

    static Shape burst(Particle particle, int count) {
        return point(particle).count(count).spread(0.25).speed(0.1);
    }

    static Shape line(Particle particle, double dx, double dy, double dz) {
        return Shape.of(Shape.Kind.LINE, particle, 16).end(dx, dy, dz);
    }

    static Shape ring(Particle particle) {
        return Shape.of(Shape.Kind.RING, particle, 32);
    }

    static Shape sphere(Particle particle) {
        return Shape.of(Shape.Kind.SPHERE, particle, 64);
    }
}
