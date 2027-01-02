package dev.akinova.zero.kernel.data.internal;

import dev.akinova.zero.kernel.data.Query;

/** Validates pagination arguments independently of the storage backend. */
public record PageRequest(int index, int size) {
    public PageRequest {
        if (index < 0) throw new IllegalArgumentException("page index must not be negative");
        if (size < 1) throw new IllegalArgumentException("page size must be positive");
    }

    /** Rows remaining after applying the query window, before pagination. */
    public static long windowTotal(Query query, long matches) {
        long available = Math.max(0, matches - query.offset());
        return query.limit().isPresent()
                ? Math.min(available, query.limit().getAsInt())
                : available;
    }

    /** Clamp inside the window first. Only the storage read uses an absolute offset. */
    public Bounds resolve(Query query, long matches) {
        long total = windowTotal(query, matches);
        long relative = Math.min((long) index * size, total);
        long start = Math.min(query.offset(), matches) + relative;
        return new Bounds(start, (int) Math.min(size, total - relative), total);
    }

    /** Absolute row offset, number of rows to fetch, and total inside the query window. */
    public record Bounds(long offset, int limit, long total) {}
}
