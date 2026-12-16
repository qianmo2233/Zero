package dev.akinova.zero.data.database.fixtures.other;

import dev.akinova.zero.data.database.DatabaseKind;
import dev.akinova.zero.data.database.Migration;
import dev.akinova.zero.data.database.SqlMigration;
import dev.akinova.zero.data.database.SqlMigrationContext;

@Migration(value = "004_create_other", database = DatabaseKind.SQLITE)
public final class CreateOther implements SqlMigration {

    @Override
    public void up(SqlMigrationContext context) {
        context.execute("CREATE TABLE other_items (id VARCHAR(64) PRIMARY KEY, name VARCHAR(64))");
    }

    @Override
    public void down(SqlMigrationContext context) {
        context.execute("DROP TABLE other_items");
    }
}
