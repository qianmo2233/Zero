package dev.akinova.zero.data.database.fixtures.mismatch;

import dev.akinova.zero.data.database.DatabaseKind;
import dev.akinova.zero.data.database.Migration;
import dev.akinova.zero.data.database.MongoMigration;
import dev.akinova.zero.data.database.MongoMigrationContext;

@Migration(value = "001_wrong_interface", database = DatabaseKind.SQLITE)
public final class WrongInterface implements MongoMigration {

    @Override
    public void up(MongoMigrationContext context) {}

    @Override
    public void down(MongoMigrationContext context) {}
}
