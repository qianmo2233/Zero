package dev.akinova.zero.data.database.internal;

import dev.akinova.zero.kernel.data.Entity;
import dev.akinova.zero.kernel.data.Page;
import dev.akinova.zero.kernel.data.Query;
import dev.akinova.zero.kernel.data.Repository;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** JDBC repository for one entity table. All SQL is compiled from validated metadata and bound. */
final class JdbcRepository<T extends Entity<ID>, ID> implements Repository<T, ID> {

    private final JdbcStore store;
    private final SqlEntity<T, ID> entity;
    private final SqlQueryCompiler compiler;
    private final JdbcDialect dialect;

    JdbcRepository(JdbcStore store, SqlEntity<T, ID> entity, SqlQueryCompiler compiler) {
        this.store = Objects.requireNonNull(store, "store");
        this.entity = Objects.requireNonNull(entity, "entity");
        this.compiler = Objects.requireNonNull(compiler, "compiler");
        this.dialect = store.dialect();
    }

    @Override
    public Optional<T> find(ID id) {
        ready("Reading from table");
        if (id == null) {
            return Optional.empty();
        }
        Object operand = entity.idQueryOperand(id);
        String sql =
                "SELECT "
                        + selectColumns()
                        + " FROM "
                        + dialect.quote(entity.table())
                        + " WHERE "
                        + dialect.quote("id")
                        + " = ?";
        return store.withConnection(
                "Reading from table '" + entity.table() + "'",
                connection -> {
                    try (PreparedStatement statement = connection.prepareStatement(sql)) {
                        SqlValueCodec.bind(statement, 1, operand, entity.idType());
                        try (ResultSet result = statement.executeQuery()) {
                            return result.next()
                                    ? Optional.of(entity.readRow(result))
                                    : Optional.empty();
                        }
                    }
                });
    }

    @Override
    public List<T> findAll() {
        ready("Reading from table");
        return read(compiler.select(Query.all()));
    }

    @Override
    public T save(T value) {
        ready("Writing to table");
        Objects.requireNonNull(value, "entity");
        if (!entity.hasId(value)) {
            if (entity.idType() == String.class) {
                entity.assignStringId(value);
            } else {
                insertGeneratedId(value);
                return value;
            }
        }
        upsert(value);
        return value;
    }

    @Override
    public boolean delete(ID id) {
        ready("Writing to table");
        if (id == null) {
            return false;
        }
        Object operand = entity.idQueryOperand(id);
        String sql =
                "DELETE FROM "
                        + dialect.quote(entity.table())
                        + " WHERE "
                        + dialect.quote("id")
                        + " = ?";
        return store.withConnection(
                "Deleting from table '" + entity.table() + "'",
                connection -> {
                    try (PreparedStatement statement = connection.prepareStatement(sql)) {
                        SqlValueCodec.bind(statement, 1, operand, entity.idType());
                        return statement.executeUpdate() > 0;
                    }
                });
    }

    @Override
    public List<T> query(Query query) {
        ready("Reading from table");
        Objects.requireNonNull(query, "query");
        SqlQueryCompiler.Plan plan = compiler.select(query);
        return read(plan);
    }

    @Override
    public Page<T> page(Query query, int index, int size) {
        ready("Reading from table");
        Objects.requireNonNull(query, "query");
        if (index < 0) {
            throw new IllegalArgumentException("page index must not be negative");
        }
        if (size < 1) {
            throw new IllegalArgumentException("page size must be positive");
        }
        SqlQueryCompiler.Plan countPlan = compiler.count(query);
        return store.withConnection(
                "Paging table '" + entity.table() + "'",
                connection -> {
                    long totalMatches = count(connection, countPlan);
                    long windowTotal = windowTotal(query, totalMatches);
                    long from = (long) query.offset() + (long) index * size;
                    if (from >= windowTotal) {
                        return new Page<>(List.of(), index, size, windowTotal);
                    }
                    int pageLimit = (int) Math.min(size, windowTotal - from);
                    SqlQueryCompiler.Plan pagePlan =
                            compiler.selectPage(query, (int) from, pageLimit);
                    return new Page<>(select(connection, pagePlan), index, size, windowTotal);
                });
    }

    @Override
    public Page<T> page(int index, int size) {
        return page(Query.all(), index, size);
    }

    @Override
    public long count() {
        return count(Query.all());
    }

    @Override
    public long count(Query query) {
        ready("Counting rows in table");
        Objects.requireNonNull(query, "query");
        SqlQueryCompiler.Plan plan = compiler.count(query);
        return store.withConnection(
                "Counting rows in table '" + entity.table() + "'",
                connection -> count(connection, plan));
    }

    @Override
    public Optional<T> findFirst(Query query) {
        ready("Reading from table");
        Objects.requireNonNull(query, "query");
        SqlQueryCompiler.Plan plan = compiler.selectPage(query, query.offset(), 1);
        return store.withConnection(
                "Reading from table '" + entity.table() + "'",
                connection -> {
                    try (PreparedStatement statement = prepare(connection, plan)) {
                        try (ResultSet result = statement.executeQuery()) {
                            return result.next()
                                    ? Optional.of(entity.readRow(result))
                                    : Optional.empty();
                        }
                    }
                });
    }

    @Override
    public boolean exists(Query query) {
        ready("Checking table");
        Objects.requireNonNull(query, "query");
        SqlQueryCompiler.Plan plan = compiler.exists(query);
        return store.withConnection(
                "Checking table '" + entity.table() + "'",
                connection -> {
                    try (PreparedStatement statement = prepare(connection, plan)) {
                        try (ResultSet result = statement.executeQuery()) {
                            return result.next();
                        }
                    }
                });
    }

    @Override
    public boolean exists(ID id) {
        ready("Checking table");
        return find(id).isPresent();
    }

    private void upsert(T value) {
        List<String> columns = new ArrayList<>(entity.bindings().size() + 1);
        columns.add("id");
        for (SqlEntity.Binding binding : entity.bindings()) {
            columns.add(binding.column());
        }
        String sql = dialect.explicitUpsert(entity.table(), columns);
        store.withConnection(
                "Saving into table '" + entity.table() + "'",
                connection -> {
                    try (PreparedStatement statement = connection.prepareStatement(sql)) {
                        int index = 1;
                        SqlValueCodec.bind(
                                statement, index++, entity.idDatabaseValue(value), entity.idType());
                        List<Object> values = entity.databaseValues(value);
                        for (int position = 0; position < values.size(); position++) {
                            SqlValueCodec.bind(
                                    statement,
                                    index++,
                                    values.get(position),
                                    entity.bindings().get(position).type());
                        }
                        statement.executeUpdate();
                        return null;
                    }
                });
    }

    private void insertGeneratedId(T value) {
        List<String> columns = entity.bindings().stream().map(SqlEntity.Binding::column).toList();
        String sql = dialect.generatedIdInsert(entity.table(), columns);
        long generated =
                store.withConnection(
                        "Saving into table '" + entity.table() + "'",
                        connection -> {
                            if (dialect == JdbcDialect.POSTGRESQL) {
                                try (PreparedStatement statement =
                                        connection.prepareStatement(sql)) {
                                    bindValues(statement, entity.databaseValues(value));
                                    try (ResultSet result = statement.executeQuery()) {
                                        if (!result.next()) {
                                            throw new ZeroException(
                                                    ErrorCode.DATABASE_FAILED,
                                                    "database did not return a generated identifier for"
                                                            + " table '"
                                                            + entity.table()
                                                            + "'");
                                        }
                                        return result.getLong(1);
                                    }
                                }
                            }
                            try (PreparedStatement statement =
                                    connection.prepareStatement(
                                            sql, Statement.RETURN_GENERATED_KEYS)) {
                                bindValues(statement, entity.databaseValues(value));
                                statement.executeUpdate();
                                try (ResultSet keys = statement.getGeneratedKeys()) {
                                    if (!keys.next()) {
                                        throw new ZeroException(
                                                ErrorCode.DATABASE_FAILED,
                                                "database did not return a generated identifier for table"
                                                        + " '"
                                                        + entity.table()
                                                        + "'");
                                    }
                                    return keys.getLong(1);
                                }
                            }
                        });
        entity.assignLongId(value, generated);
    }

    private void bindValues(PreparedStatement statement, List<Object> values) throws SQLException {
        for (int index = 0; index < values.size(); index++) {
            SqlValueCodec.bind(
                    statement, index + 1, values.get(index), entity.bindings().get(index).type());
        }
    }

    private List<T> read(SqlQueryCompiler.Plan plan) {
        return store.withConnection(
                "Reading from table '" + entity.table() + "'",
                connection -> select(connection, plan));
    }

    private List<T> select(Connection connection, SqlQueryCompiler.Plan plan) throws SQLException {
        try (PreparedStatement statement = prepare(connection, plan)) {
            try (ResultSet result = statement.executeQuery()) {
                List<T> rows = new ArrayList<>();
                while (result.next()) {
                    rows.add(entity.readRow(result));
                }
                return List.copyOf(rows);
            }
        }
    }

    private long count(Connection connection, SqlQueryCompiler.Plan plan) throws SQLException {
        try (PreparedStatement statement = prepare(connection, plan)) {
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    throw new ZeroException(
                            ErrorCode.DATABASE_FAILED,
                            "database returned no count for table '" + entity.table() + "'");
                }
                return result.getLong(1);
            }
        }
    }

    private PreparedStatement prepare(Connection connection, SqlQueryCompiler.Plan plan)
            throws SQLException {
        PreparedStatement statement = connection.prepareStatement(plan.sql());
        try {
            int index = 1;
            for (SqlQueryCompiler.Param parameter : plan.parameters()) {
                SqlValueCodec.bind(statement, index++, parameter.value(), parameter.type());
            }
            return statement;
        } catch (SQLException | RuntimeException failure) {
            try {
                statement.close();
            } catch (SQLException closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
    }

    private String selectColumns() {
        StringBuilder columns = new StringBuilder(dialect.quote("id"));
        for (SqlEntity.Binding binding : entity.bindings()) {
            columns.append(", ").append(dialect.quote(binding.column()));
        }
        return columns.toString();
    }

    private void ready(String operation) {
        store.ensureOpen();
        store.checkThread(operation + " '" + entity.table() + "'");
    }

    private static long windowTotal(Query query, long matches) {
        long afterOffset = Math.max(0, matches - query.offset());
        if (query.limit().isPresent()) {
            return Math.min(afterOffset, query.limit().getAsInt());
        }
        return afterOffset;
    }
}
