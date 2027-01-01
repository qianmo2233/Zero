package dev.akinova.zero.data.database.fixtures.late;

import dev.akinova.zero.data.database.DatabaseKind;
import dev.akinova.zero.data.database.Migration;
import dev.akinova.zero.data.database.SqlMigration;
import dev.akinova.zero.data.database.SqlMigrationContext;

@Migration(value = "000_late", database = DatabaseKind.SQLITE)
public final class LateMigration implements SqlMigration {

    @Override
    public void up(SqlMigrationContext context) {}

    @Override
    public void down(SqlMigrationContext context) {}
}
