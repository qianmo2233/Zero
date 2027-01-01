package dev.akinova.zero.data.database.internal;

import dev.akinova.zero.data.database.SqlMigrationContext;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Objects;
import java.util.UUID;

/** JDBC session handed to one migration method. */
final class SqlMigrationContextImpl implements SqlMigrationContext {

    private final Connection connection;

    SqlMigrationContextImpl(Connection connection) {
        this.connection = Objects.requireNonNull(connection, "connection");
    }

    @Override
    public Connection connection() {
        return connection;
    }

    @Override
    public int execute(String sql, Object... parameters) {
        Objects.requireNonNull(sql, "sql");
        Objects.requireNonNull(parameters, "parameters");
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < parameters.length; index++) {
                Object value = parameters[index];
                if (value instanceof UUID uuid) {
                    value = uuid.toString();
                } else if (value instanceof Enum<?> constant) {
                    value = constant.name();
                }
                if (value == null) {
                    statement.setObject(index + 1, null);
                } else {
                    statement.setObject(index + 1, value);
                }
            }
            return statement.executeUpdate();
        } catch (SQLException failure) {
            throw SqlErrors.failure("Migration SQL statement", failure);
        }
    }
}
