package dev.akinova.zero.api.particle;

import java.util.Optional;

/**
 * One play request owned by the plugin. Safe to inspect or stop from any thread.
 *
 * @since 0.13.0
 */
public interface Playback {
    /**
     * Observed status. The last three states are terminal.
     *
     * @since 0.13.0
     */
    enum State {
        PENDING,
        RUNNING,
        PAUSED,
        FINISHED,
        STOPPED,
        FAILED
    }

    State state();

    /** Idempotent. Already emitted client particles expire naturally. */
    void stop();

    default Optional<Throwable> failure() {
        return Optional.empty();
    }

    default boolean done() {
        return switch (state()) {
            case FINISHED, STOPPED, FAILED -> true;
            default -> false;
        };
    }
}
