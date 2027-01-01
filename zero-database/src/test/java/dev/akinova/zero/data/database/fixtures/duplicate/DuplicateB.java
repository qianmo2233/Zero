package dev.akinova.zero.data.database.fixtures.duplicate;

import dev.akinova.zero.data.database.DatabaseKind;
import dev.akinova.zero.data.database.Migration;
import dev.akinova.zero.data.database.SqlMigration;
import dev.akinova.zero.data.database.SqlMigrationContext;

@Migration(value = "001_duplicate", database = DatabaseKind.SQLITE)
public final class DuplicateB implements SqlMigration {

    @Override
    public void up(SqlMigrationContext context) {}

    @Override
    public void down(SqlMigrationContext context) {}
}
