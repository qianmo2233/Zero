package dev.akinova.zero.particle;

/**
 * Per-projectile fallback when a sweep cannot be checked.
 *
 * @since 0.13.0
 */
public enum CollisionFallback {
    DISSIPATE,
    VISUAL_ONLY
}
