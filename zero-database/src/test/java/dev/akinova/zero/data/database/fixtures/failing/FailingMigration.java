package dev.akinova.zero.data.database.fixtures.failing;

import dev.akinova.zero.data.database.DatabaseKind;
import dev.akinova.zero.data.database.Migration;
import dev.akinova.zero.data.database.SqlMigration;
import dev.akinova.zero.data.database.SqlMigrationContext;

@Migration(value = "001_failing", database = DatabaseKind.SQLITE)
public final class FailingMigration implements SqlMigration {

    @Override
    public void up(SqlMigrationContext context) {
        context.execute("CREATE TABLE partial_change (id INTEGER PRIMARY KEY)");
        throw new IllegalStateException("migration failed after DDL");
    }

    @Override
    public void down(SqlMigrationContext context) {
        context.execute("DROP TABLE partial_change");
    }
}
