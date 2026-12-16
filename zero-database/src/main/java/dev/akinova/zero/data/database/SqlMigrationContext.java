package dev.akinova.zero.data.database;

import java.sql.Connection;

/**
 * The JDBC session available to a {@link SqlMigration}. The connection belongs to the migration
 * manager: do not close it, commit it, roll it back or change its auto-commit mode. Use {@link
 * #execute(String, Object...)} for DDL and DML or {@link #connection()} for queries and
 * database-specific JDBC calls.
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
public interface SqlMigrationContext {

    /**
     * The transaction-bound or single-migration JDBC connection. Do not close or change its
     * transactional state.
     */
    Connection connection();

    /**
     * Executes one SQL statement with positional parameters and returns the affected-row count. DDL
     * returns {@code 0}. Parameters of types {@link java.util.UUID} and enums are bound as their
     * canonical string values; other values use {@link java.sql.PreparedStatement#setObject}.
     *
     * @param sql the SQL text
     * @param parameters positional parameters
     * @return the update count
     */
    int execute(String sql, Object... parameters);
}
