package dev.akinova.zero.api.runtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class TicksTest {

    @Test
    void convertsSecondsAndRejectsNegativeValues() {
        assertThat(Ticks.ofSeconds(1.5).value()).isEqualTo(30);
        assertThat(Ticks.zero().value()).isZero();
        assertThatThrownBy(() -> Ticks.of(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Ticks.ofSeconds(-1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void convertsDurationsBothWays() {
        assertThat(Ticks.of(Duration.ofMillis(50)).value()).isEqualTo(1);
        assertThat(Ticks.of(Duration.ofSeconds(1)).value()).isEqualTo(20);
        assertThat(Ticks.ofSeconds(1).toDuration()).isEqualTo(Duration.ofSeconds(1));
        assertThat(Ticks.zero().toDuration()).isEqualTo(Duration.ZERO);
        assertThatThrownBy(() -> Ticks.of(Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNonFiniteAndOverflowingSeconds() {
        assertThatThrownBy(() -> Ticks.ofSeconds(Double.NaN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Ticks.ofSeconds(Double.POSITIVE_INFINITY))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Ticks.ofSeconds(Double.MAX_VALUE))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void hugeTickCountsConvertWithoutOverflow() {
        Duration duration = Ticks.of(Long.MAX_VALUE).toDuration();

        assertThat(duration).isPositive();
        assertThat(duration)
                .isEqualTo(
                        Duration.ofSeconds(
                                Long.MAX_VALUE / 20L, (Long.MAX_VALUE % 20L) * 50_000_000L));
        assertThat(Ticks.of(Duration.ofDays(365L * 1000L)).toDuration()).isPositive();
    }

    @Test
    void durationOverflowIsRejectedInsteadOfThrowingArithmetic() {
        assertThatThrownBy(() -> Ticks.of(Duration.ofSeconds(Long.MAX_VALUE)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(Ticks.of(Duration.ofNanos(49_999_999L)).value()).isEqualTo(1);
        assertThat(Ticks.of(Duration.ofNanos(999_999_999L)).value()).isEqualTo(20);
    }

    @Test
    void unboundConfigModelRefusesReload() {
        dev.akinova.zero.kernel.config.ConfigModel model =
                new dev.akinova.zero.kernel.config.ConfigModel() {};
        assertThatThrownBy(model::reload).isInstanceOf(IllegalStateException.class);
    }
}
