/**
 * Immutable particle descriptions and plugin-owned playback for Paper and Folia.
 *
 * <p>Audience: plugin authors.
 *
 * <p>Lifecycle: descriptions are reusable. Each playback is owned by a Zero instance.
 *
 * <p>Thread affinity: CALLER for composition, owning context for world access.
 *
 * <p>API status: experimental
 *
 * @since 0.13.0
 */
package dev.akinova.zero.api.particle;
