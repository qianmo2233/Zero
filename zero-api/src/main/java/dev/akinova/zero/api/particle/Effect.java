package dev.akinova.zero.api.particle;

import dev.akinova.zero.api.runtime.execution.ExecutionService;
import dev.akinova.zero.api.runtime.execution.Executor;
import java.util.function.Consumer;
import org.bukkit.Location;

/**
 * Reusable description. Each call creates an independent playback on the supplied owner. Plugin
 * authors normally call Particles.play. Scheduling is caller-safe.
 *
 * @since 0.13.0
 */
@FunctionalInterface
public interface Effect<H extends Playback> {
    H start(Context context);

    /**
     * A single play target. Read origin and draw on the anchor executor only.
     *
     * @since 0.13.0
     */
    interface Context {
        Executor anchor();

        /** Lets projectiles ignore the actor they were fired from. */
        default boolean isAnchor(org.bukkit.entity.Entity entity) {
            return false;
        }

        Location origin();

        ExecutionService executors();

        Playback once(Shape shape);

        void draw(Location location, Shape shape);

        /** Requests the owner's shared extension on its global context without blocking. */
        void initialize(Consumer<Particles.Engine> ready, Consumer<Throwable> failed);
    }
}
