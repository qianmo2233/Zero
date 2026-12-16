package dev.akinova.zero.data.database.internal;

import dev.akinova.zero.data.database.DatabaseKind;
import java.util.List;

/** SQL syntax differences for the three supported JDBC products. */
enum JdbcDialect {
    MYSQL(DatabaseKind.MYSQL, '`'),
    POSTGRESQL(DatabaseKind.POSTGRESQL, '"'),
    SQLITE(DatabaseKind.SQLITE, '"');

    static final String HISTORY_TABLE = "zero_migrations";

    private final DatabaseKind kind;
    private final char quote;

    JdbcDialect(DatabaseKind kind, char quote) {
        this.kind = kind;
        this.quote = quote;
    }

    static JdbcDialect of(DatabaseKind kind) {
        return switch (kind) {
            case MYSQL -> MYSQL;
            case POSTGRESQL -> POSTGRESQL;
            case SQLITE -> SQLITE;
            case MONGODB -> throw new IllegalArgumentException("MongoDB is not a JDBC database");
        };
    }

    DatabaseKind kind() {
        return kind;
    }

    String quote(String identifier) {
        if (identifier == null || identifier.isEmpty()) {
            throw new IllegalArgumentException("SQL identifier must not be empty");
        }
        return quote
                + identifier.replace(String.valueOf(quote), String.valueOf(quote) + quote)
                + quote;
    }

    String placeholders(int count) {
        if (count < 1) {
            throw new IllegalArgumentException("placeholder count must be positive");
        }
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < count; index++) {
            if (index > 0) {
                builder.append(", ");
            }
            builder.append('?');
        }
        return builder.toString();
    }

    /** Returns the LIMIT/OFFSET clause with its bind order: limit first, then offset. */
    String windowClause(boolean hasLimit, boolean hasOffset) {
        if (hasLimit && hasOffset) {
            return " LIMIT ? OFFSET ?";
        }
        if (hasLimit) {
            return " LIMIT ?";
        }
        if (!hasOffset) {
            return "";
        }
        return switch (this) {
            case MYSQL -> " LIMIT 18446744073709551615 OFFSET ?";
            case POSTGRESQL -> " OFFSET ?";
            case SQLITE -> " LIMIT -1 OFFSET ?";
        };
    }

    /** Plain insert used when the database generates the long identifier. */
    String generatedIdInsert(String table, List<String> columns) {
        StringBuilder sql = new StringBuilder("INSERT INTO ").append(quote(table));
        if (columns.isEmpty()) {
            if (this == MYSQL) {
                sql.append(" () VALUES ()");
            } else {
                sql.append(" DEFAULT VALUES");
            }
        } else {
            sql.append(" (");
            for (int index = 0; index < columns.size(); index++) {
                if (index > 0) {
                    sql.append(", ");
                }
                sql.append(quote(columns.get(index)));
            }
            sql.append(") VALUES (").append(placeholders(columns.size())).append(')');
        }
        if (this == POSTGRESQL) {
            sql.append(" RETURNING ").append(quote("id"));
        }
        return sql.toString();
    }

    /** Insert-or-replace for an explicit identifier; {@code columns} includes {@code id}. */
    String explicitUpsert(String table, List<String> columns) {
        StringBuilder sql = new StringBuilder("INSERT INTO ").append(quote(table)).append(" (");
        for (int index = 0; index < columns.size(); index++) {
            if (index > 0) {
                sql.append(", ");
            }
            sql.append(quote(columns.get(index)));
        }
        sql.append(") VALUES (").append(placeholders(columns.size())).append(')');
        List<String> updates = columns.stream().skip(1).toList();
        switch (this) {
            case MYSQL -> {
                sql.append(" ON DUPLICATE KEY UPDATE ");
                if (updates.isEmpty()) {
                    sql.append(quote("id")).append('=').append(quote("id"));
                } else {
                    for (int index = 0; index < updates.size(); index++) {
                        if (index > 0) {
                            sql.append(", ");
                        }
                        sql.append(quote(updates.get(index)))
                                .append("=VALUES(")
                                .append(quote(updates.get(index)))
                                .append(')');
                    }
                }
            }
            case POSTGRESQL, SQLITE -> {
                if (updates.isEmpty()) {
                    sql.append(" ON CONFLICT (").append(quote("id")).append(") DO NOTHING");
                } else {
                    sql.append(" ON CONFLICT (").append(quote("id")).append(") DO UPDATE SET ");
                    for (int index = 0; index < updates.size(); index++) {
                        if (index > 0) {
                            sql.append(", ");
                        }
                        String conflictTable = this == POSTGRESQL ? "EXCLUDED" : "excluded";
                        sql.append(quote(updates.get(index)))
                                .append('=')
                                .append(conflictTable)
                                .append('.')
                                .append(quote(updates.get(index)));
                    }
                }
            }
        }
        return sql.toString();
    }

    String createHistoryTableSql() {
        return switch (this) {
            case MYSQL ->
                    "CREATE TABLE IF NOT EXISTS "
                            + quote(HISTORY_TABLE)
                            + " ("
                            + quote("namespace")
                            + " VARCHAR(191) NOT NULL, "
                            + quote("target")
                            + " VARCHAR(32) NOT NULL, "
                            + quote("migration_id")
                            + " VARCHAR(191) NOT NULL, "
                            + quote("status")
                            + " VARCHAR(32) NOT NULL, "
                            + quote("updated_at")
                            + " BIGINT NOT NULL, PRIMARY KEY ("
                            + quote("namespace")
                            + ", "
                            + quote("target")
                            + ", "
                            + quote("migration_id")
                            + ")) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4";
            case POSTGRESQL, SQLITE ->
                    "CREATE TABLE IF NOT EXISTS "
                            + quote(HISTORY_TABLE)
                            + " ("
                            + quote("namespace")
                            + " VARCHAR(191) NOT NULL, "
                            + quote("target")
                            + " VARCHAR(32) NOT NULL, "
                            + quote("migration_id")
                            + " VARCHAR(191) NOT NULL, "
                            + quote("status")
                            + " VARCHAR(32) NOT NULL, "
                            + quote("updated_at")
                            + " BIGINT NOT NULL, PRIMARY KEY ("
                            + quote("namespace")
                            + ", "
                            + quote("target")
                            + ", "
                            + quote("migration_id")
                            + "))";
        };
    }

    /** Whether DDL participates in an explicit transaction. */
    boolean transactionalDdl() {
        return this != MYSQL;
    }

    /** Whether the connection needs an explicit busy timeout for SQLite concurrency. */
    boolean sqlite() {
        return this == SQLITE;
    }
}
