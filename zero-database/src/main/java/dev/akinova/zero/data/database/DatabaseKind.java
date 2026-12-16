package dev.akinova.zero.data.database;

/**
 * A database product supported by Zero Database. The kind selects SQL syntax and native migration
 * operations; it is never inferred from a JDBC URL or a driver class name.
 *
 * <p>Audience: plugin authors and migration authors.
 *
 * <p>Lifecycle: constants only.
 *
 * <p>Thread affinity: immutable, safe from any thread.
 *
 * <p>API status: experimental
 *
 * @since 0.10.0
 */
public enum DatabaseKind {

    /** MySQL 8 or newer. */
    MYSQL,

    /** PostgreSQL 14 or newer. */
    POSTGRESQL,

    /** SQLite 3. */
    SQLITE,

    /** MongoDB. */
    MONGODB;

    /** Whether this kind uses the JDBC backend. */
    public boolean isSql() {
        return this != MONGODB;
    }
}
