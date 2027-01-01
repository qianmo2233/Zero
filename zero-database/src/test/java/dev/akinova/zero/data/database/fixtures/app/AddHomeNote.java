package dev.akinova.zero.data.database.fixtures.app;

import dev.akinova.zero.data.database.DatabaseKind;
import dev.akinova.zero.data.database.Migration;
import dev.akinova.zero.data.database.SqlMigration;
import dev.akinova.zero.data.database.SqlMigrationContext;

@Migration(value = "002_add_home_note", database = DatabaseKind.SQLITE)
public final class AddHomeNote implements SqlMigration {

    @Override
    public void up(SqlMigrationContext context) {
        context.execute("ALTER TABLE homes ADD COLUMN note VARCHAR(128)");
    }

    @Override
    public void down(SqlMigrationContext context) {
        context.execute("ALTER TABLE homes DROP COLUMN note");
    }
}
