package dev.akinova.zero.particle;

import dev.akinova.zero.api.particle.Effect;
import dev.akinova.zero.api.particle.Playback;
import java.util.function.UnaryOperator;

/**
 * One independent, plugin-owned animation. Controls may be submitted from any thread. Edits are
 * atomic. A failed edit leaves the previous definition and playhead intact.
 *
 * @since 0.13.0
 */
public interface EditablePlayback extends Playback {
    int tick();

    Animation definition();

    void pause();

    void resume();

    void speed(double factor);

    void edit(UnaryOperator<Animation> change);

    default void replace(Part path, Effect<?> effect) {
        edit(a -> a.replace(path, effect));
    }

    default void seekTicks(int tick) {
        seekTicks(tick, ReplayPolicy.DEDUPLICATE);
    }

    void seekTicks(int tick, ReplayPolicy policy);

    /** Number of unresolved or timed out sweeps. */
    long unresolved();
}
