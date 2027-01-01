package dev.akinova.zero.data.database;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteConnection;
import org.sqlite.SQLiteDataSource;

/** SQLite data sources for tests; opening is serialised so PRAGMA setup never races. */
final class SqliteTestSource {

    private SqliteTestSource() {}

    static SQLiteDataSource create(Path file) {
        SQLiteDataSource initialization = new SQLiteDataSource();
        initialization.setUrl("jdbc:sqlite:" + file);
        try (Connection connection = initialization.getConnection();
                Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA journal_mode=WAL");
        } catch (SQLException failure) {
            throw new IllegalStateException("cannot initialise SQLite test database", failure);
        }
        SQLiteConfig config = new SQLiteConfig();
        config.setBusyTimeout(5000);
        SqliteDataSource source = new SqliteDataSource(config);
        source.setUrl("jdbc:sqlite:" + file);
        return source;
    }

    private static final class SqliteDataSource extends SQLiteDataSource {

        SqliteDataSource(SQLiteConfig config) {
            super(config);
        }

        @Override
        public synchronized Connection getConnection() throws SQLException {
            return super.getConnection();
        }

        @Override
        public synchronized SQLiteConnection getConnection(String username, String password)
                throws SQLException {
            return super.getConnection(username, password);
        }
    }
}
