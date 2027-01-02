package dev.akinova.zero.particle;

/**
 * Gameplay dispatch mode until the next seek. Visual effects always replay.
 *
 * @since 0.13.0
 */
public enum ReplayPolicy {
    DEDUPLICATE,
    PREVIEW,
    RETRIGGER
}
