package dev.akinova.zero.kernel.data.spi;

import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.logging.Logger;

/**
 * Instance-scoped inputs available to a {@link DataBackend}. The context is immutable and carries
 * no server types, so a backend remains testable without Paper.
 *
 * <p>Audience: storage-backend integrators.
 *
 * <p>Lifecycle: created by Zero for one instance and kept by the backend for that instance's
 * lifetime.
 *
 * <p>Thread affinity: all methods are safe from any thread. {@link #requireOffServerThread(String)}
 * may throw and must be called immediately before blocking I/O.
 *
 * @since 0.10.0
 */
public final class DataBackendContext {

    private final Path dataDirectory;
    private final Logger logger;
    private final Duration flushTimeout;
    private final BooleanSupplier serverThread;

    /**
     * Creates a context. Integrators normally receive one from Zero; tests can construct one
     * directly.
     *
     * @param dataDirectory the plugin-scoped data directory
     * @param logger the plugin logger
     * @param flushTimeout the configured default flush timeout
     * @param serverThread answers whether the calling thread is the server main thread
     */
    public DataBackendContext(
            Path dataDirectory,
            Logger logger,
            Duration flushTimeout,
            BooleanSupplier serverThread) {
        this.dataDirectory = Objects.requireNonNull(dataDirectory, "dataDirectory");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.flushTimeout = Objects.requireNonNull(flushTimeout, "flushTimeout");
        this.serverThread = Objects.requireNonNull(serverThread, "serverThread");
    }

    /** The plugin-scoped data directory. */
    public Path dataDirectory() {
        return dataDirectory;
    }

    /** The plugin-scoped logger. */
    public Logger logger() {
        return logger;
    }

    /** The configured default flush timeout. */
    public Duration flushTimeout() {
        return flushTimeout;
    }

    /** Whether the calling thread is currently the server main thread. */
    public boolean isServerThread() {
        return serverThread.getAsBoolean();
    }

    /**
     * Rejects a blocking operation on the server main thread with {@code ZERO-3107}. A backend that
     * performs blocking I/O calls this immediately before acquiring a connection.
     *
     * @param operation the operation name shown in the diagnostic
     * @throws ZeroException with {@link ErrorCode#DATA_OFF_THREAD} on the server main thread
     */
    public void requireOffServerThread(String operation) {
        Objects.requireNonNull(operation, "operation");
        if (serverThread.getAsBoolean()) {
            throw new ZeroException(
                    ErrorCode.DATA_OFF_THREAD,
                    operation
                            + " performs blocking I/O and must run off the server main thread; use"
                            + " zero.executors().async()");
        }
    }
}
