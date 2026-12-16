package dev.akinova.zero.data.database.internal;

import dev.akinova.zero.kernel.data.Query;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/** Compiles the public immutable query model into parameterized SQL for one entity table. */
final class SqlQueryCompiler {

    private final SqlEntity<?, ?> entity;
    private final JdbcDialect dialect;

    SqlQueryCompiler(SqlEntity<?, ?> entity, JdbcDialect dialect) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.dialect = Objects.requireNonNull(dialect, "dialect");
    }

    Plan select(Query query) {
        return select(
                query, query.offset(), query.limit().isPresent() ? query.limit().getAsInt() : null);
    }

    Plan selectPage(Query query, int offset, int limit) {
        return select(query, offset, limit);
    }

    private Plan select(Query query, int offset, Integer limit) {
        Objects.requireNonNull(query, "query");
        Parts parts = new Parts();
        String where = where(query, parts);
        String order = order(query, true);
        StringBuilder sql = new StringBuilder("SELECT ").append(selectColumns());
        sql.append(" FROM ").append(dialect.quote(entity.table()));
        sql.append(where).append(order);
        boolean hasOffset = offset > 0;
        boolean hasLimit = limit != null;
        sql.append(dialect.windowClause(hasLimit, hasOffset));
        if (hasLimit) {
            parts.parameters.add(new Param(limit, Integer.class));
        }
        if (hasOffset) {
            parts.parameters.add(new Param(offset, Integer.class));
        }
        return new Plan(sql.toString(), List.copyOf(parts.parameters));
    }

    Plan count(Query query) {
        Objects.requireNonNull(query, "query");
        Parts parts = new Parts();
        String where = where(query, parts);
        validateOrder(query);
        String sql = "SELECT COUNT(*) FROM " + dialect.quote(entity.table()) + where;
        return new Plan(sql, List.copyOf(parts.parameters));
    }

    Plan exists(Query query) {
        Objects.requireNonNull(query, "query");
        Parts parts = new Parts();
        String where = where(query, parts);
        validateOrder(query);
        String sql = "SELECT 1 FROM " + dialect.quote(entity.table()) + where + " LIMIT 1";
        return new Plan(sql, List.copyOf(parts.parameters));
    }

    private String selectColumns() {
        StringBuilder columns = new StringBuilder(dialect.quote("id"));
        for (SqlEntity.Binding binding : entity.bindings()) {
            columns.append(", ").append(dialect.quote(binding.column()));
        }
        return columns.toString();
    }

    private String where(Query query, Parts parts) {
        if (query.conditions().isEmpty()) {
            return "";
        }
        StringBuilder sql = new StringBuilder(" WHERE ");
        for (int index = 0; index < query.conditions().size(); index++) {
            if (index > 0) {
                sql.append(" AND ");
            }
            Query.Condition condition = query.conditions().get(index);
            condition(condition, sql, parts);
        }
        return sql.toString();
    }

    private void condition(Query.Condition condition, StringBuilder sql, Parts parts) {
        column(condition.column());
        Class<?> type = typeOf(condition.column());
        rejectList(type, condition.column(), "filtered");
        String quoted = dialect.quote(condition.column());
        Query.Op op = condition.op();
        switch (op) {
            case IS_NULL -> sql.append('(').append(quoted).append(" IS NULL)");
            case IS_NOT_NULL -> sql.append('(').append(quoted).append(" IS NOT NULL)");
            case LIKE -> {
                if (type != String.class) {
                    throw new IllegalArgumentException(
                            "LIKE requires a String column: " + condition.column());
                }
                String pattern = ((String) condition.value()).replace("!", "!!");
                sql.append("(LOWER(").append(quoted).append(") LIKE LOWER(?) ESCAPE '!')");
                parts.parameters.add(new Param(pattern, String.class));
            }
            case IN -> {
                @SuppressWarnings("unchecked")
                Collection<Object> values = (Collection<Object>) condition.value();
                sql.append('(').append(quoted).append(" IN (");
                int index = 0;
                for (Object value : values) {
                    if (index++ > 0) {
                        sql.append(", ");
                    }
                    Object operand = operand(type, value);
                    sql.append('?');
                    parts.parameters.add(new Param(operand, type));
                }
                sql.append("))");
            }
            case NOT_EQUAL -> {
                if (!orderedComparable(type)) {
                    throw new IllegalArgumentException(
                            "range comparison is not supported for column: " + condition.column());
                }
                Object operand = operand(type, condition.value());
                sql.append('(')
                        .append(quoted)
                        .append(" IS NULL OR ")
                        .append(quoted)
                        .append(" <> ?)");
                parts.parameters.add(new Param(operand, type));
            }
            case EQUAL, GREATER, GREATER_OR_EQUAL, LESS, LESS_OR_EQUAL -> {
                if (op != Query.Op.EQUAL && !orderedComparable(type)) {
                    throw new IllegalArgumentException(
                            "range comparison is not supported for column: " + condition.column());
                }
                Object operand = operand(type, condition.value());
                sql.append('(').append(quoted).append(' ').append(operator(op)).append(" ?)");
                parts.parameters.add(new Param(operand, type));
            }
        }
    }

    private void validateOrder(Query query) {
        for (Query.Order order : query.orders()) {
            Class<?> type = typeOf(order.column());
            rejectList(type, order.column(), "ordered");
            if (!orderedComparable(type)) {
                throw new IllegalArgumentException(
                        "range ordering is not supported for column: " + order.column());
            }
        }
    }

    private String order(Query query, boolean stable) {
        List<Query.Order> orders = new ArrayList<>(query.orders());
        validateOrder(query);
        if (orders.isEmpty()) {
            if (stable) {
                return " ORDER BY " + dialect.quote("id") + " ASC";
            }
            return "";
        }
        boolean hasId = orders.stream().anyMatch(order -> order.column().equals("id"));
        if (!hasId) {
            orders.add(new Query.Order("id", true));
        }
        StringBuilder sql = new StringBuilder(" ORDER BY ");
        for (Query.Order order : orders) {
            Class<?> type = typeOf(order.column());
            rejectList(type, order.column(), "ordered");
            if (!orderedComparable(type)) {
                throw new IllegalArgumentException(
                        "range ordering is not supported for column: " + order.column());
            }
            String direction = order.ascending() ? "ASC" : "DESC";
            String quoted = dialect.quote(order.column());
            sql.append("CASE WHEN ")
                    .append(quoted)
                    .append(" IS NULL THEN 1 ELSE 0 END ")
                    .append(direction)
                    .append(", ")
                    .append(quoted)
                    .append(' ')
                    .append(direction);
            sql.append(", ");
        }
        sql.setLength(sql.length() - 2);
        return sql.toString();
    }

    private String column(String column) {
        typeOf(column);
        return dialect.quote(column);
    }

    private Class<?> typeOf(String column) {
        if (column.equals("id")) {
            return entity.idType();
        }
        for (SqlEntity.Binding binding : entity.bindings()) {
            if (binding.column().equals(column)) {
                return binding.type();
            }
        }
        throw new IllegalArgumentException("unknown column: " + column);
    }

    private Object operand(Class<?> type, Object value) {
        return SqlValueCodec.queryOperand(value, type);
    }

    private static void rejectList(Class<?> type, String column, String verb) {
        if (type == List.class) {
            throw new IllegalArgumentException("list column cannot be " + verb + ": " + column);
        }
    }

    private static boolean orderedComparable(Class<?> type) {
        return type != java.util.UUID.class;
    }

    private static String operator(Query.Op op) {
        return switch (op) {
            case EQUAL -> "=";
            case NOT_EQUAL -> "<>";
            case GREATER -> ">";
            case GREATER_OR_EQUAL -> ">=";
            case LESS -> "<";
            case LESS_OR_EQUAL -> "<=";
            default -> throw new IllegalArgumentException("not a comparison operator: " + op);
        };
    }

    record Plan(String sql, List<Param> parameters) {}

    record Param(Object value, Class<?> type) {}

    private static final class Parts {
        private final List<Param> parameters = new ArrayList<>();
    }
}
