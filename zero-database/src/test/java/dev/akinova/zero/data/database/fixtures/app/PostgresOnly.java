package dev.akinova.zero.data.database.fixtures.app;

import dev.akinova.zero.data.database.DatabaseKind;
import dev.akinova.zero.data.database.Migration;
import dev.akinova.zero.data.database.SqlMigration;
import dev.akinova.zero.data.database.SqlMigrationContext;

@Migration(value = "001_postgres_only", database = DatabaseKind.POSTGRESQL)
public final class PostgresOnly implements SqlMigration {

    @Override
    public void up(SqlMigrationContext context) {
        throw new AssertionError("a PostgreSQL migration must not run on SQLite");
    }

    @Override
    public void down(SqlMigrationContext context) {
        throw new AssertionError("a PostgreSQL migration must not run on SQLite");
    }
}
