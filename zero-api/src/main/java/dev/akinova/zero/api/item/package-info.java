/**
 * Immutable item specifications, persistent markers, plugin-scoped typed persistent data (keys,
 * read-only views and a JSON codec) and item encoding.
 *
 * <p>Audience: plugin authors.
 *
 * <p>Lifecycle: values are immutable; typed data-component fields are snapshot-safe and rendering
 * happens on demand.
 *
 * <p>Thread affinity: GLOBAL for rendering; CALLER for pure value construction and item-stack
 * metadata; persistent-data reads and writes on entities, tile states, chunks and worlds follow the
 * holder's Paper/Bukkit thread and region ownership.
 *
 * <p>API status: experimental
 *
 * @since 0.5.0
 */
package dev.akinova.zero.api.item;
