/**
 * Item rendering and scoped inventory persistence ports.
 *
 * <p>Audience: platform adapters and storage providers.
 *
 * <p>Lifecycle: renderers are stateless. A store belongs to one activated Zero instance.
 *
 * <p>Thread affinity: rendering uses GLOBAL. Store I/O runs on managed workers. Store shutdown
 * begins on the global thread and must not block.
 *
 * <p>API status: experimental
 *
 * @since 0.5.0
 */
package dev.akinova.zero.api.item.spi;
