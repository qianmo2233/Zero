package dev.akinova.zero.data.database.fixtures.jar;

import dev.akinova.zero.data.database.DatabaseKind;
import dev.akinova.zero.data.database.Migration;
import dev.akinova.zero.data.database.SqlMigration;
import dev.akinova.zero.data.database.SqlMigrationContext;

@Migration(value = "jar_001", database = DatabaseKind.SQLITE)
public final class JarMigration implements SqlMigration {

    @Override
    public void up(SqlMigrationContext context) {}

    @Override
    public void down(SqlMigrationContext context) {}
}
