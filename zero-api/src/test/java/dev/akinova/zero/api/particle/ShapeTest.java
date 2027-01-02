package dev.akinova.zero.api.particle;

import static dev.akinova.zero.api.particle.Particles.*;
import static org.assertj.core.api.Assertions.*;
import static org.bukkit.Particle.*;

import java.util.*;
import org.bukkit.Color;
import org.bukkit.Particle;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

class ShapeTest {
    private List<Vector> sample(Shape shape) {
        List<Vector> result = new ArrayList<>();
        shape.sample((x, y, z) -> result.add(new Vector(x, y, z)));
        return result;
    }

    @Test
    void endpointsAndRegularSamples() {
        assertThat(sample(point(FLAME))).containsExactly(new Vector());
        assertThat(sample(line(END_ROD, 2, 4, -6).samples(3)))
                .containsExactly(new Vector(), new Vector(1, 2, -3), new Vector(2, 4, -6));
        var ring = ring(HEART);
        assertThat(sample(ring.radius(2).samples(8)))
                .hasSize(8)
                .doesNotHaveDuplicates()
                .allSatisfy(
                        p -> {
                            assertThat(p.getY()).isZero();
                            assertThat(p.length()).isCloseTo(2.0, within(1e-8));
                        });
        assertThat(ring.radius()).isEqualTo(1);
        assertThat(sample(sphere(END_ROD).radius(3)))
                .hasSize(64)
                .allSatisfy(p -> assertThat(p.length()).isCloseTo(3.0, within(1e-8)));
    }

    @Test
    void validateStyleBeforeDrawing() {
        var dust = ring(DUST);
        assertThatThrownBy(dust::validate).isInstanceOf(IllegalArgumentException.class);
        var red = dust.color(Color.RED).range(16);
        red.validate();
        assertThat(red.range()).isEqualTo(16);
        assertThat(red.data()).isInstanceOf(Particle.DustOptions.class);
        assertThat(point(ENTITY_EFFECT).color(Color.LIME).data()).isEqualTo(Color.LIME);
        assertThatThrownBy(() -> dust.data("red")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> point(HEART).viewers(new org.bukkit.entity.Player[0]))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ring(FLAME).count(3000).validate())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ring(FLAME).samples(1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ring(FLAME).radius(Double.NaN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> line(FLAME, 0, 0, Double.POSITIVE_INFINITY))
                .isInstanceOf(IllegalArgumentException.class);
        var shower = burst(FLAME, 20);
        assertThat(shower.count()).isEqualTo(20);
        assertThat(shower.spread()).isPositive();
        assertThat(shower.speed()).isPositive();
    }
}
