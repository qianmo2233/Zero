package dev.akinova.zero.data.database.fixtures.app;

import dev.akinova.zero.data.database.DatabaseKind;
import dev.akinova.zero.data.database.Migration;
import dev.akinova.zero.data.database.SqlMigration;
import dev.akinova.zero.data.database.SqlMigrationContext;

@Migration(value = "003_create_counters", database = DatabaseKind.SQLITE)
public final class CreateCounters implements SqlMigration {

    @Override
    public void up(SqlMigrationContext context) {
        context.execute(
                "CREATE TABLE counters_long ("
                        + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                        + "label VARCHAR(64))");
    }

    @Override
    public void down(SqlMigrationContext context) {
        context.execute("DROP TABLE counters_long");
    }
}
