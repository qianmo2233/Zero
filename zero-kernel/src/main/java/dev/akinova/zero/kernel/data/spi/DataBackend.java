package dev.akinova.zero.kernel.data.spi;

import dev.akinova.zero.kernel.data.DataStore;

/**
 * Creates the data store for one Zero instance. A plugin selects a backend with {@code
 * ZeroBuilder.dataBackend(...)}; without a selection the platform's built-in JSON store is used.
 * Backends are passed explicitly and are never discovered from the classpath.
 *
 * <p>Audience: storage-backend integrators.
 *
 * <p>Lifecycle: {@link #open(DataBackendContext)} is called once when the store is first needed, on
 * the server global thread. The returned store is owned by Zero and closed during shutdown. Opening
 * must be cheap and must not perform blocking I/O; connections, schema checks and migrations belong
 * to the first data operation instead. A factory may be reused for another Zero instance only when
 * it is stateless.
 *
 * <p>Thread affinity: {@link dev.akinova.zero.kernel.runtime.spi.Affinity#GLOBAL} for {@link
 * #open(DataBackendContext)}.
 *
 * <p>API status: experimental
 *
 * @since 0.10.0
 */
@FunctionalInterface
public interface DataBackend {

    /**
     * Receives the instance context before the store is opened. A backend that exposes operations
     * outside {@link DataStore}, such as explicit migrations, can retain the context's thread guard
     * here. The default does nothing.
     *
     * <p>Thread affinity: {@link dev.akinova.zero.kernel.runtime.spi.Affinity#GLOBAL}.
     *
     * @param context the same context later passed to {@link #open(DataBackendContext)}
     */
    default void attach(DataBackendContext context) {
        java.util.Objects.requireNonNull(context, "context");
    }

    /**
     * Opens the store for the context.
     *
     * @param context the data directory, logger, timeout and thread guard of the Zero instance
     * @return a new store; never {@code null}
     */
    DataStore open(DataBackendContext context);
}
