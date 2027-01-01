package dev.akinova.zero.kernel.data;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * An immutable fluent query bound to one repository. Start a query with {@link Repository#query()},
 * choose a column with {@link #where(String)} or {@link #and(String)}, then call one of the
 * comparisons on the returned {@link QueryColumn}. Comparisons return a new builder, so a started
 * query can be reused and no partially specified condition can be executed.
 *
 * <p>Conditions are combined with logical AND. Ordering clauses are applied in declaration order;
 * when a query is ordered or windowed, rows with equal explicit ordering values are ordered by
 * identifier ascending. The window is applied after filtering and ordering. {@link #count()} and
 * {@link #exists()} ignore the window, as do the corresponding {@link Repository} methods.
 *
 * <p>Thread affinity: the builder itself is immutable and may be used from any thread. A terminal
 * operation has the thread and I/O contract of its backend; the built-in JSON repository requires
 * the server global thread, while a database backend rejects blocking work there.
 *
 * @param <T> the entity type
 * @param <ID> the identifier type
 * @since 0.10.0
 */
public final class QueryBuilder<T extends Entity<ID>, ID> {

    private final Repository<T, ID> repository;
    private Query query;
    private boolean filtered;

    private QueryBuilder(Repository<T, ID> repository, Query query, boolean filtered) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.query = Objects.requireNonNull(query, "query");
        this.filtered = filtered;
    }

    static <T extends Entity<ID>, ID> QueryBuilder<T, ID> start(Repository<T, ID> repository) {
        return new QueryBuilder<>(repository, Query.all(), false);
    }

    /**
     * Selects the first condition's column. Use a comparison method on the returned column before
     * adding another condition or a terminal operation.
     */
    public QueryColumn<T, ID> where(String column) {
        return new QueryColumn<>(this, column);
    }

    /** Selects the next condition's column. */
    public QueryColumn<T, ID> and(String column) {
        if (!filtered) {
            throw new IllegalStateException("and(...) requires a previous condition");
        }
        return new QueryColumn<>(this, column);
    }

    /** Orders ascending by a column; repeated calls add lower-precedence clauses. */
    public QueryBuilder<T, ID> orderBy(String column) {
        return new QueryBuilder<>(repository, query.orderBy(column), filtered);
    }

    /** Orders descending by a column; repeated calls add lower-precedence clauses. */
    public QueryBuilder<T, ID> orderByDesc(String column) {
        return new QueryBuilder<>(repository, query.orderByDesc(column), filtered);
    }

    /**
     * Skips the given number of rows after filtering and ordering.
     *
     * @throws IllegalArgumentException when the offset is negative
     */
    public QueryBuilder<T, ID> offset(int offset) {
        return new QueryBuilder<>(repository, query.offset(offset), filtered);
    }

    /**
     * Keeps at most the given number of rows after the offset.
     *
     * @throws IllegalArgumentException when the limit is not positive
     */
    public QueryBuilder<T, ID> limit(int limit) {
        return new QueryBuilder<>(repository, query.limit(limit), filtered);
    }

    /** Executes the query and returns matching entities in the requested order. */
    public List<T> list() {
        return repository.query(effective());
    }

    /** Executes the query and returns its first entity, if any. */
    public Optional<T> first() {
        return repository.findFirst(effective());
    }

    /** Whether at least one row matches the filter; the result window is ignored. */
    public boolean exists() {
        return repository.exists(effective());
    }

    /** The number of rows matching the filter; the result window is ignored. */
    public long count() {
        return repository.count(effective());
    }

    /**
     * Returns a page of the filtered and ordered window. The page index is zero-based.
     *
     * @throws IllegalArgumentException when the index is negative or the size is not positive
     */
    public Page<T> page(int index, int size) {
        return repository.page(effective(), index, size);
    }

    /**
     * Deletes the rows selected by the conditions and result window.
     *
     * @return the number of rows removed
     * @throws IllegalStateException when no condition was added
     */
    public int delete() {
        if (!filtered) {
            throw new IllegalStateException(
                    "delete() requires at least one condition; use Repository.deleteAll() to"
                            + " clear a table");
        }
        return repository.deleteAll(effective());
    }

    QueryBuilder<T, ID> condition(String column, Query.Op op, Object value) {
        return new QueryBuilder<>(repository, query.and(column, op, value), true);
    }

    private Query effective() {
        return orderedQuery(query);
    }

    /**
     * Appends the identifier as the final ordering clause when a query orders, pages or limits
     * rows. Without a window or ordering, repository insertion order is preserved.
     */
    private static Query orderedQuery(Query source) {
        if (source.orders().isEmpty() && source.offset() == 0 && source.limit().isEmpty()) {
            return source;
        }
        for (Query.Order order : source.orders()) {
            if (order.column().equals("id")) {
                return source;
            }
        }
        return source.orderBy("id");
    }
}
