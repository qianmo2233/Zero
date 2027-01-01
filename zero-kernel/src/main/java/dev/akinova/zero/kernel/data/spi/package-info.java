/**
 * Storage-backend contracts. A plugin or library implements {@link
 * dev.akinova.zero.kernel.data.spi.DataBackend} and passes it to {@code
 * ZeroBuilder.dataBackend(...)}; Zero owns the returned store for that plugin instance.
 *
 * <p>Audience: storage-backend integrators.
 *
 * <p>Lifecycle: the backend factory is opened lazily on first data use and closed during shutdown.
 *
 * <p>Thread affinity: opening is global; data operations follow the backend contract. Blocking
 * backends call {@link
 * dev.akinova.zero.kernel.data.spi.DataBackendContext#requireOffServerThread(String)} before I/O.
 *
 * <p>API status: experimental
 *
 * @since 0.10.0
 */
package dev.akinova.zero.kernel.data.spi;
