package dev.akinova.zero.data.database.fixtures.invalid.privateconstructor;

import dev.akinova.zero.data.database.DatabaseKind;
import dev.akinova.zero.data.database.Migration;
import dev.akinova.zero.data.database.SqlMigration;
import dev.akinova.zero.data.database.SqlMigrationContext;

@Migration(value = "invalid_constructor", database = DatabaseKind.SQLITE)
public final class PrivateConstructorMigration implements SqlMigration {

    private PrivateConstructorMigration() {}

    @Override
    public void up(SqlMigrationContext context) {}

    @Override
    public void down(SqlMigrationContext context) {}
}
