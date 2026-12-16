package dev.akinova.zero.data.database.fixtures.invalid.abstractclass;

import dev.akinova.zero.data.database.DatabaseKind;
import dev.akinova.zero.data.database.Migration;
import dev.akinova.zero.data.database.SqlMigration;
import dev.akinova.zero.data.database.SqlMigrationContext;

@Migration(value = "invalid_abstract", database = DatabaseKind.SQLITE)
public abstract class AbstractMigration implements SqlMigration {

    @Override
    public void up(SqlMigrationContext context) {}

    @Override
    public void down(SqlMigrationContext context) {}
}
