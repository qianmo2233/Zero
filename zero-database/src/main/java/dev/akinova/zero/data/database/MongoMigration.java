package dev.akinova.zero.data.database;

/**
 * One explicitly authored MongoDB migration. Implementations are annotated with {@link Migration},
 * target {@link DatabaseKind#MONGODB} and are discovered by {@code
 * MongoMigrationManager.scan(...)}. MongoDB schema changes are collections, indexes and validators
 * written with the driver API.
 *
 * <p>Audience: migration authors.
 *
 * <p>Lifecycle: instantiated for one migration execution; not reused.
 *
 * <p>Thread affinity: the caller's asynchronous thread; the server global thread is rejected.
 *
 * <p>API status: experimental
 *
 * @since 0.10.0
 */
public interface MongoMigration {

    /** Applies the migration. */
    void up(MongoMigrationContext context);

    /** Reverts the migration. Only invoked by an explicit rollback operation. */
    void down(MongoMigrationContext context);
}
