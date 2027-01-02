package dev.akinova.zero.particle;

import dev.akinova.zero.api.particle.Shape;
import java.util.function.BiConsumer;

/**
 * Pure instantaneous drawing function invoked on the playback context.
 *
 * @since 0.13.0
 */
@FunctionalInterface
public interface Painter {
    void paint(int tick, double progress, BiConsumer<Vec, Shape> output);
}
