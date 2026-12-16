package dev.akinova.zero.data.database.internal;

import com.mongodb.client.MongoDatabase;
import dev.akinova.zero.data.database.MongoMigrationContext;
import java.util.Objects;

/** MongoDB database handle handed to one migration method. */
final class MongoMigrationContextImpl implements MongoMigrationContext {

    private final MongoDatabase database;

    MongoMigrationContextImpl(MongoDatabase database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    @Override
    public MongoDatabase database() {
        return database;
    }
}
