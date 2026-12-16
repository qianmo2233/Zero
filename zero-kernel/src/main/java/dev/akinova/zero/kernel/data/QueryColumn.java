package dev.akinova.zero.kernel.data;

import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * A column selected for the next comparison in a fluent query. Obtain one from {@link
 * QueryBuilder#where(String)} or {@link QueryBuilder#and(String)} and finish it with exactly one
 * comparison method. A comparison returns the owning builder with the condition appended.
 *
 * <p>Comparison operands are type-checked against the mapped column when the query runs. Null
 * operands other than the dedicated null checks are rejected; use {@link #isNull()} or {@link
 * #isNotNull()} instead.
 *
 * <p>Thread affinity: the column handle is immutable; evaluating a terminal operation follows the
 * backend contract of the owning query.
 *
 * @param <T> the entity type
 * @param <ID> the identifier type
 * @since 0.10.0
 */
public final class QueryColumn<T extends Entity<ID>, ID> {

    private final QueryBuilder<T, ID> builder;
    private final String column;

    QueryColumn(QueryBuilder<T, ID> builder, String column) {
        this.builder = Objects.requireNonNull(builder, "builder");
        this.column = Objects.requireNonNull(column, "column");
    }

    /** Matches rows whose column equals the value. */
    public QueryBuilder<T, ID> eq(Object value) {
        return compare(Query.Op.EQUAL, requireValue(value));
    }

    /** Matches rows whose column is not equal to the value. */
    public QueryBuilder<T, ID> ne(Object value) {
        return compare(Query.Op.NOT_EQUAL, requireValue(value));
    }

    /** Matches rows whose column is greater than the value. */
    public QueryBuilder<T, ID> gt(Object value) {
        return compare(Query.Op.GREATER, requireValue(value));
    }

    /** Matches rows whose column is greater than or equal to the value. */
    public QueryBuilder<T, ID> gte(Object value) {
        return compare(Query.Op.GREATER_OR_EQUAL, requireValue(value));
    }

    /** Matches rows whose column is less than the value. */
    public QueryBuilder<T, ID> lt(Object value) {
        return compare(Query.Op.LESS, requireValue(value));
    }

    /** Matches rows whose column is less than or equal to the value. */
    public QueryBuilder<T, ID> lte(Object value) {
        return compare(Query.Op.LESS_OR_EQUAL, requireValue(value));
    }

    /**
     * Matches string columns against a case-insensitive pattern. {@code %} matches any sequence and
     * {@code _} one character; every other character is literal.
     */
    public QueryBuilder<T, ID> like(String pattern) {
        Objects.requireNonNull(pattern, "pattern");
        return compare(Query.Op.LIKE, pattern);
    }

    /** Matches rows whose column equals one element of the collection. */
    public QueryBuilder<T, ID> in(Collection<?> values) {
        Objects.requireNonNull(values, "values");
        for (Object value : values) {
            if (value == null) {
                throw new IllegalArgumentException("IN values must not contain null");
            }
        }
        return compare(Query.Op.IN, List.copyOf(values));
    }

    /** Matches rows whose column is {@code null}. */
    public QueryBuilder<T, ID> isNull() {
        return compare(Query.Op.IS_NULL, null);
    }

    /** Matches rows whose column is not {@code null}. */
    public QueryBuilder<T, ID> isNotNull() {
        return compare(Query.Op.IS_NOT_NULL, null);
    }

    private QueryBuilder<T, ID> compare(Query.Op op, Object value) {
        return builder.condition(column, op, value);
    }

    private static Object requireValue(Object value) {
        if (value == null) {
            throw new IllegalArgumentException("use isNull() or isNotNull() to compare with null");
        }
        return value;
    }
}
