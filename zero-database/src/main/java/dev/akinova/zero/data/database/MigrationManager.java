package dev.akinova.zero.data.database;

import dev.akinova.zero.data.database.internal.JdbcMigrationRunner;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Explicit schema migration control for a SQL database. Discover migrations with {@link
 * #scan(String...)} and apply pending migrations with {@link #run()}; reverting is always an
 * explicit {@link #revertLast()} call. Opening a store, issuing a query or upgrading the plugin
 * never runs a migration implicitly.
 *
 * <p>Migrations are ordered by identifier and tracked per namespace and database in the reserved
 * {@code zero_migrations} table. A row left in a non-applied state after a crash or failed
 * migration blocks later runs until an operator repairs the schema and history. Concurrent
 * instances coordinate through the history primary key: only one can claim a migration, and the
 * others observe it as applied.
 *
 * <p>Audience: plugin authors and operators.
 *
 * <p>Lifecycle: created by {@link ZeroDatabase}; configure with {@code scan} and call {@code run}
 * as needed. The manager is not thread-safe.
 *
 * <p>Thread affinity: {@code scan} is caller-safe; {@code run} and {@code revertLast} perform
 * blocking I/O and reject the server main thread with {@code ZERO-3107}.
 *
 * <p>API status: experimental
 *
 * @since 0.10.0
 */
public final class MigrationManager {

    private static final Pattern PACKAGE_PREFIX =
            Pattern.compile("[a-zA-Z_$][\\w$]*(\\.[a-zA-Z_$][\\w$]*)*");

    private final JdbcMigrationRunner runner;
    private final List<String> prefixes = new ArrayList<>();

    MigrationManager(JdbcMigrationRunner runner) {
        this.runner = Objects.requireNonNull(runner, "runner");
    }

    /**
     * Adds one or more packages to scan for annotated migrations. Calls accumulate; overlapping
     * packages are deduplicated. Only public concrete classes annotated with {@link Migration} that
     * implement {@link SqlMigration} for the configured database kind participate.
     *
     * @param packagePrefixes package names such as {@code com.example.plugin.migrations}
     * @return this manager
     * @throws IllegalArgumentException when a prefix is not a valid package name
     */
    public MigrationManager scan(String... packagePrefixes) {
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
     * @throws dev.akinova.zero.kernel.runtime.ZeroException when validation, locking or a migration
     *     fails with {@code ZERO-3107}, {@code ZERO-3108}, {@code ZERO-3109} or {@code ZERO-3110}
     */
    public int run() {
        return runner.run(List.copyOf(prefixes));
    }

    /**
     * Reverts the last applied migration by running its {@code down} method. This method is never
     * called automatically. Call it only in a maintenance window with all writers stopped; a
     * subsequent {@link #run()} re-applies the migration.
     *
     * @return {@code true} when one migration was reverted, {@code false} when none were applied
     * @throws dev.akinova.zero.kernel.runtime.ZeroException when no revision can be claimed or the
     *     down method fails
     */
    public boolean revertLast() {
        return runner.revertLast(List.copyOf(prefixes));
    }
}
