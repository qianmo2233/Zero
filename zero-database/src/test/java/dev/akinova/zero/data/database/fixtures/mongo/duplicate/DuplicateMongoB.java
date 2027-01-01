package dev.akinova.zero.data.database.fixtures.mongo.duplicate;

import dev.akinova.zero.data.database.DatabaseKind;
import dev.akinova.zero.data.database.Migration;
import dev.akinova.zero.data.database.MongoMigration;
import dev.akinova.zero.data.database.MongoMigrationContext;

@Migration(value = "001_mongo_duplicate", database = DatabaseKind.MONGODB)
public final class DuplicateMongoB implements MongoMigration {

    @Override
    public void up(MongoMigrationContext context) {}

    @Override
    public void down(MongoMigrationContext context) {}
}
