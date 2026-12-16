package dev.akinova.zero.data.database;

import dev.akinova.zero.data.database.internal.MongoMigrationRunner;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Explicit migration control for a MongoDB store. The API mirrors {@link MigrationManager}: scoped
 * package discovery with {@link #scan(String...)}, explicit application with {@link #run()}, and
 * explicit rollback with {@link #revertLast()}.
 *
 * <p>Audience: plugin authors and operators.
 *
 * <p>Lifecycle: created by {@link MongoZeroDatabase}; the manager is not thread-safe.
 *
 * <p>Thread affinity: {@code scan} is caller-safe; database work rejects the server main thread
 * with {@code ZERO-3107}.
 *
 * <p>API status: experimental
 *
 * @since 0.10.0
 */
public final class MongoMigrationManager {

    private static final Pattern PACKAGE_PREFIX =
            Pattern.compile("[a-zA-Z_$][\\w$]*(\\.[a-zA-Z_$][\\w$]*)*");

    private final MongoMigrationRunner runner;
    private final List<String> prefixes = new ArrayList<>();

    MongoMigrationManager(MongoMigrationRunner runner) {
        this.runner = Objects.requireNonNull(runner, "runner");
    }

    /**
     * Adds packages to scan for annotated {@link MongoMigration} classes.
     *
     * @param packagePrefixes package names to scan
     * @return this manager
     */
    public MongoMigrationManager scan(String... packagePrefixes) {
        Objects.requireNonNull(packagePrefixes, "packagePrefixes");
        for (String packagePrefix : packagePrefixes) {
            Objects.requireNonNull(packagePrefix, "packagePrefix");
            String prefix = packagePrefix.trim();
            if (!PACKAGE_PREFIX.matcher(prefix).matches()) {
                throw new IllegalArgumentException("Invalid package prefix: " + packagePrefix);
            }
            if (!prefixes.contains(prefix)) {
                prefixes.add(prefix);
            }
        }
        return this;
    }

    /**
     * Applies every pending migration in identifier order.
     *
     * @return the number of migrations applied by this call
     */
    public int run() {
        return runner.run(List.copyOf(prefixes));
    }

    /**
     * Reverts the last applied migration. Never called automatically; stop all writers before
     * invoking it.
     *
     * @return {@code true} when one migration was reverted
     */
    public boolean revertLast() {
        return runner.revertLast(List.copyOf(prefixes));
    }
}
