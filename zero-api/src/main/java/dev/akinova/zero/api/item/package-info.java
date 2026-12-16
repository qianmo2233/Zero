/**
 * Immutable item specifications, persistent markers and item encoding.
 *
 * <p>Audience: plugin authors.
 *
 * <p>Lifecycle: values are immutable; typed data-component fields are snapshot-safe and rendering
 * happens on demand.
 *
 * <p>Thread affinity: GLOBAL for rendering; CALLER for pure value construction.
 *
 * <p>API status: experimental
 *
 * @since 0.5.0
 */
package dev.akinova.zero.api.item;
