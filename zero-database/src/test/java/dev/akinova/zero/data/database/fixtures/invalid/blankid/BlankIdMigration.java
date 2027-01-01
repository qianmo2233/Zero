package dev.akinova.zero.data.database.fixtures.invalid.blankid;

import dev.akinova.zero.data.database.DatabaseKind;
import dev.akinova.zero.data.database.Migration;
import dev.akinova.zero.data.database.SqlMigration;
import dev.akinova.zero.data.database.SqlMigrationContext;

@Migration(value = " ", database = DatabaseKind.SQLITE)
public final class BlankIdMigration implements SqlMigration {

    @Override
    public void up(SqlMigrationContext context) {}

    @Override
    public void down(SqlMigrationContext context) {}
}
