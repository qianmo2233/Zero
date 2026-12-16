package dev.akinova.zero.data.database;

/**
 * One explicitly authored schema migration for MySQL, PostgreSQL or SQLite. Implementations are
 * ordinary plugin classes annotated with {@link Migration}; the migration manager creates one
 * instance for each execution.
 *
 * <p>Each method runs on the caller's off-main thread. The target database must match the annotated
 * kind; the same SQL is not assumed to work across database products. Up is applied in identifier
 * order by {@code run()}; down is only invoked by the explicit {@code revertLast()} operation.
 *
 * <p>Audience: migration authors.
 *
 * <p>Lifecycle: instantiated for one migration execution; not reused.
 *
 * <p>Thread affinity: the caller's asynchronous thread. Blocking JDBC work is permitted here but
 * the server global thread is rejected.
 *
 * <p>API status: experimental
 *
 * @since 0.10.0
 */
public interface SqlMigration {

    /**
     * Applies the schema change. When the backend supports transactional DDL, the manager wraps
     * this call in a transaction; MySQL DDL may commit implicitly.
     *
     * @param context the JDBC session bound to this migration
     */
    void up(SqlMigrationContext context);

    /**
     * Reverts the schema change. Invoked only through the explicit rollback operation.
     *
     * @param context the JDBC session bound to this migration
     */
    void down(SqlMigrationContext context);
}
