package dev.akinova.zero.data.database.fixtures.app;

import dev.akinova.zero.data.database.DatabaseKind;
import dev.akinova.zero.data.database.Migration;
import dev.akinova.zero.data.database.SqlMigration;
import dev.akinova.zero.data.database.SqlMigrationContext;

@Migration(value = "001_create_homes", database = DatabaseKind.SQLITE)
public final class CreateHomes implements SqlMigration {

    @Override
    public void up(SqlMigrationContext context) {
        context.execute(
                "CREATE TABLE homes ("
                        + "id VARCHAR(64) PRIMARY KEY, "
                        + "player_id VARCHAR(64), "
                        + "name VARCHAR(64) UNIQUE, "
                        + "level INTEGER, "
                        + "balance DOUBLE, "
                        + "active BOOLEAN, "
                        + "world VARCHAR(64))");
    }

    @Override
    public void down(SqlMigrationContext context) {
        context.execute("DROP TABLE homes");
    }
}
