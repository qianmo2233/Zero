package dev.akinova.zero.api.runtime;

import java.time.Duration;
import java.util.Objects;

/**
 * A duration measured in Minecraft ticks (20 per second).
 *
 * <p>Every conversion rejects non-finite and overflowing input instead of silently producing a
 * value that cannot be represented. All accepted values are non-negative and convert to an exact,
 * non-negative {@link Duration}.
 *
 * <p>Thread affinity: {@link dev.akinova.zero.kernel.runtime.spi.Affinity#CALLER}.
 *
 * @since 0.1.0
 */
public record Ticks(long value) {

    /** The number of nanoseconds in one tick. */
    private static final long NANOS_PER_TICK = 50_000_000L;

    /** The number of Minecraft ticks in one second. */
    private static final double TICKS_PER_SECOND = 20.0;

    public Ticks {
        if (value < 0) {
            throw new IllegalArgumentException("Ticks must not be negative: " + value);
        }
    }

    /** Creates a value from a tick count. */
    public static Ticks of(long ticks) {
        return new Ticks(ticks);
    }

    /**
     * Creates a value from seconds, rounded to the nearest tick.
     *
     * @param seconds a finite, non-negative number of seconds
     * @return the rounded tick count
     * @throws IllegalArgumentException when {@code seconds} is negative, NaN, infinite or too large
     *     to represent as a tick count
     */
    public static Ticks ofSeconds(double seconds) {
        if (!Double.isFinite(seconds) || seconds < 0) {
            throw new IllegalArgumentException(
                    "Seconds must be finite and not negative: " + seconds);
        }
        double ticks = seconds * TICKS_PER_SECOND;
        if (!Double.isFinite(ticks) || ticks > Long.MAX_VALUE) {
            throw new IllegalArgumentException("Seconds are too large: " + seconds);
        }
        return new Ticks(Math.round(ticks));
    }

    /**
     * Creates a value from a duration, rounded to the nearest tick.
     *
     * @param duration the duration
     * @return the rounded tick count
     * @throws IllegalArgumentException when the duration is negative or too large to represent as a
     *     tick count
     * @since 0.2.0
     */
    public static Ticks of(Duration duration) {
        Objects.requireNonNull(duration, "duration");
        if (duration.isNegative()) {
            throw new IllegalArgumentException("Duration must not be negative: " + duration);
        }
        long seconds = duration.getSeconds();
        if (seconds > Long.MAX_VALUE / 20L - 1L) {
            throw new IllegalArgumentException("Duration is too large: " + duration);
        }
        long ticks = seconds * 20L;
        // 0 nanoseconds rounds to 0 and 999_999_999 nanoseconds rounds to 20 ticks.
        long extra = Math.round(duration.getNano() / (double) NANOS_PER_TICK);
        try {
            return new Ticks(Math.addExact(ticks, extra));
        } catch (ArithmeticException overflow) {
            throw new IllegalArgumentException("Duration is too large: " + duration, overflow);
        }
    }

    /**
     * This value as a duration; one tick is 50 milliseconds. The conversion never overflows.
     *
     * @return the equivalent duration
     * @since 0.2.0
     */
    public Duration toDuration() {
        return Duration.ofSeconds(value / 20L, (value % 20L) * NANOS_PER_TICK);
    }

    /** Zero ticks. */
    public static Ticks zero() {
        return new Ticks(0);
    }
}
