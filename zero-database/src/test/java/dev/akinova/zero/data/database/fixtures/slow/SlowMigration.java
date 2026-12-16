package dev.akinova.zero.data.database.fixtures.slow;

import dev.akinova.zero.data.database.DatabaseKind;
import dev.akinova.zero.data.database.Migration;
import dev.akinova.zero.data.database.SqlMigration;
import dev.akinova.zero.data.database.SqlMigrationContext;

@Migration(value = "001_slow", database = DatabaseKind.SQLITE)
public final class SlowMigration implements SqlMigration {

    @Override
    public void up(SqlMigrationContext context) {
        try {
            Thread.sleep(250);
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", failure);
        }
        context.execute("CREATE TABLE slow_items (id VARCHAR(64) PRIMARY KEY)");
    }

    @Override
    public void down(SqlMigrationContext context) {
        context.execute("DROP TABLE slow_items");
    }
}
