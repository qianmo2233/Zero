package dev.akinova.zero.data.database;

import com.mongodb.client.MongoDatabase;

/**
 * The MongoDB database handle available to a {@link MongoMigration}.
 *
 * <p>Audience: migration authors.
 *
 * <p>Lifecycle: valid only for the duration of one {@code up} or {@code down} call.
 *
 * <p>Thread affinity: the migration's asynchronous thread only.
 *
 * <p>API status: experimental
 *
 * @since 0.10.0
 */
public interface MongoMigrationContext {

    /** The target database. Do not close the owning client. */
    MongoDatabase database();
}
