package dev.akinova.zero.data.database;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a class discovered by an explicit migration package scan. The class must implement {@link
 * SqlMigration} for a SQL kind or {@link MongoMigration} for {@link DatabaseKind#MONGODB}, be a
 * public concrete top-level class and have a public no-argument constructor.
 *
 * <p>The identifier is the migration's stable ordering key. It is unique per namespace and database
 * and is stored in the migration history; never reuse or reorder an identifier after it has been
 * applied.
 *
 * <p>Audience: migration authors.
 *
 * <p>Lifecycle: read during {@code MigrationManager.scan(...)} and {@code run()}. There is no
 * lifecycle beyond migration execution.
 *
 * <p>Thread affinity: immutable annotation.
 *
 * <p>API status: experimental
 *
 * @since 0.10.0
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface Migration {

    /** The stable, unique migration identifier; sorted lexicographically. */
    String value();

    /** The database product this migration targets. */
    DatabaseKind database();
}
