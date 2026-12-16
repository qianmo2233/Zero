/**
 * Optional database backends for Zero. The module provides JDBC stores for MySQL, PostgreSQL and
 * SQLite, a MongoDB store, and explicit schema migrations. Database drivers and connection pools
 * are supplied by the introducing plugin and are never bundled with this artifact.
 *
 * <p>Audience: plugin authors using a SQL or MongoDB store.
 *
 * <p>Lifecycle: create one {@link dev.akinova.zero.data.database.ZeroDatabase} or {@link
 * dev.akinova.zero.data.database.MongoZeroDatabase}, pass it to {@code
 * ZeroBuilder.dataBackend(...)}, and run explicit migrations from an asynchronous startup task when
 * a deployment needs them. Schema creation is never implicit.
 *
 * <p>Thread affinity: database reads, writes, transactions and migrations perform blocking I/O and
 * reject the server main thread with {@code ZERO-3107}. Execute them through an asynchronous
 * executor.
 *
 * <p>API status: experimental
 *
 * @since 0.10.0
 */
package dev.akinova.zero.data.database;
