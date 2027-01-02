package dev.akinova.zero.api.item.spi;

import java.io.IOException;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Durable player records in a stable, plugin-specific namespace. Zero owns one instance from
 * activation until shutdown. Reads and writes are blocking, run on managed workers and may overlap
 * for different players. Implementations must publish whole records atomically and provide
 * read-after-write consistency, including after reconnect. Never treat a corrupt row as absent.
 *
 * @since 0.12.0
 */
public interface InventoryStore extends AutoCloseable {
    /**
     * Immutable replacement for one player. Payload is opaque, versioned text. Replaying a logical
     * write uses the same operation ID and content.
     *
     * @since 0.12.0
     */
    record Entry(long revision, UUID operationId, String payload) {
        public Entry {
            if (revision <= 0) throw new IllegalArgumentException("Expected a positive revision");
            Objects.requireNonNull(operationId, "operationId");
            Objects.requireNonNull(payload, "payload");
        }
    }

    /** Empty only when the player has never had a record. */
    Optional<Entry> read(UUID playerId) throws IOException;

    /**
     * Compare and replace in a single transaction. Zero means absent. The next revision must equal
     * expectedRevision + 1. Return true only on durable commit, false only on a known conflict.
     * Throw on errors including indeterminate outcomes. Zero reads back before retry.
     */
    boolean compareAndSet(UUID playerId, long expectedRevision, Entry next) throws IOException;

    /**
     * Idempotent shutdown. Reject new work immediately. The last in-flight call releases any
     * outstanding resources. Never wait for worker tasks on the closing thread.
     */
    @Override
    void close() throws IOException;
}
