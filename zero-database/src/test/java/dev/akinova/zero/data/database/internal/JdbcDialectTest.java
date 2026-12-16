package dev.akinova.zero.data.database.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.akinova.zero.data.database.DatabaseKind;
import java.util.List;
import org.junit.jupiter.api.Test;

class JdbcDialectTest {

    @Test
    void selectsDialectsExplicitly() {
        assertThat(JdbcDialect.of(DatabaseKind.MYSQL)).isEqualTo(JdbcDialect.MYSQL);
        assertThat(JdbcDialect.of(DatabaseKind.POSTGRESQL)).isEqualTo(JdbcDialect.POSTGRESQL);
        assertThat(JdbcDialect.of(DatabaseKind.SQLITE)).isEqualTo(JdbcDialect.SQLITE);
        assertThatThrownBy(() -> JdbcDialect.of(DatabaseKind.MONGODB))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(JdbcDialect.MYSQL.kind()).isEqualTo(DatabaseKind.MYSQL);
        assertThat(JdbcDialect.SQLITE.transactionalDdl()).isTrue();
        assertThat(JdbcDialect.POSTGRESQL.transactionalDdl()).isTrue();
        assertThat(JdbcDialect.MYSQL.transactionalDdl()).isFalse();
        assertThat(JdbcDialect.SQLITE.sqlite()).isTrue();
    }

    @Test
    void quotesIdentifiersAndBuildsPlaceholders() {
        assertThat(JdbcDialect.MYSQL.quote("player-name")).isEqualTo("`player-name`");
        assertThat(JdbcDialect.MYSQL.quote("a`b")).isEqualTo("`a``b`");
        assertThat(JdbcDialect.POSTGRESQL.quote("player-name")).isEqualTo("\"player-name\"");
        assertThat(JdbcDialect.SQLITE.quote("a\"b")).isEqualTo("\"a\"\"b\"");
        assertThatThrownBy(() -> JdbcDialect.SQLITE.quote(""))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(JdbcDialect.SQLITE.placeholders(1)).isEqualTo("?");
        assertThat(JdbcDialect.SQLITE.placeholders(3)).isEqualTo("?, ?, ?");
        assertThatThrownBy(() -> JdbcDialect.SQLITE.placeholders(0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void generatesWindowClausesForEachProduct() {
        for (JdbcDialect dialect : JdbcDialect.values()) {
            assertThat(dialect.windowClause(false, false)).isEmpty();
            assertThat(dialect.windowClause(true, false)).isEqualTo(" LIMIT ?");
            assertThat(dialect.windowClause(true, true)).isEqualTo(" LIMIT ? OFFSET ?");
        }
        assertThat(JdbcDialect.MYSQL.windowClause(false, true))
                .isEqualTo(" LIMIT 18446744073709551615 OFFSET ?");
        assertThat(JdbcDialect.POSTGRESQL.windowClause(false, true)).isEqualTo(" OFFSET ?");
        assertThat(JdbcDialect.SQLITE.windowClause(false, true)).isEqualTo(" LIMIT -1 OFFSET ?");
    }

    @Test
    void generatesGeneratedKeyInsertsAndUpserts() {
        assertThat(JdbcDialect.MYSQL.generatedIdInsert("items", List.of()))
                .isEqualTo("INSERT INTO `items` () VALUES ()");
        assertThat(JdbcDialect.POSTGRESQL.generatedIdInsert("items", List.of()))
                .isEqualTo("INSERT INTO \"items\" DEFAULT VALUES RETURNING \"id\"");
        assertThat(JdbcDialect.SQLITE.generatedIdInsert("items", List.of("name")))
                .isEqualTo("INSERT INTO \"items\" (\"name\") VALUES (?)");
        assertThat(JdbcDialect.POSTGRESQL.generatedIdInsert("items", List.of("name", "score")))
                .isEqualTo(
                        "INSERT INTO \"items\" (\"name\", \"score\") VALUES (?, ?) RETURNING \"id\"");

        assertThat(JdbcDialect.MYSQL.explicitUpsert("items", List.of("id")))
                .contains("ON DUPLICATE KEY UPDATE `id`=`id`");
        assertThat(JdbcDialect.MYSQL.explicitUpsert("items", List.of("id", "name")))
                .contains("ON DUPLICATE KEY UPDATE `name`=VALUES(`name`)");
        assertThat(JdbcDialect.POSTGRESQL.explicitUpsert("items", List.of("id")))
                .endsWith("ON CONFLICT (\"id\") DO NOTHING");
        assertThat(JdbcDialect.POSTGRESQL.explicitUpsert("items", List.of("id", "name")))
                .endsWith("ON CONFLICT (\"id\") DO UPDATE SET \"name\"=EXCLUDED.\"name\"");
        assertThat(JdbcDialect.SQLITE.explicitUpsert("items", List.of("id", "name", "score")))
                .endsWith(
                        "ON CONFLICT (\"id\") DO UPDATE SET \"name\"=excluded.\"name\","
                                + " \"score\"=excluded.\"score\"");
    }

    @Test
    void generatesPortableHistoryTableDdl() {
        assertThat(JdbcDialect.MYSQL.createHistoryTableSql())
                .contains("CREATE TABLE IF NOT EXISTS `zero_migrations`")
                .contains("VARCHAR(191)")
                .contains("ENGINE=InnoDB");
        assertThat(JdbcDialect.POSTGRESQL.createHistoryTableSql())
                .contains("CREATE TABLE IF NOT EXISTS \"zero_migrations\"")
                .doesNotContain("ENGINE");
        assertThat(JdbcDialect.SQLITE.createHistoryTableSql())
                .isEqualTo(JdbcDialect.POSTGRESQL.createHistoryTableSql());
    }
}
