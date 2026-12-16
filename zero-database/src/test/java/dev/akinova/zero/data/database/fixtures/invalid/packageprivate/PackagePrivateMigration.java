package dev.akinova.zero.data.database.fixtures.invalid.packageprivate;

import dev.akinova.zero.data.database.DatabaseKind;
import dev.akinova.zero.data.database.Migration;
import dev.akinova.zero.data.database.SqlMigration;
import dev.akinova.zero.data.database.SqlMigrationContext;

@Migration(value = "invalid_package", database = DatabaseKind.SQLITE)
final class PackagePrivateMigration implements SqlMigration {

    public PackagePrivateMigration() {}

    @Override
    public void up(SqlMigrationContext context) {}

    @Override
    public void down(SqlMigrationContext context) {}
}
