package dev.akinova.zero.data.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.akinova.zero.kernel.data.Column;
import dev.akinova.zero.kernel.data.Entity;
import dev.akinova.zero.kernel.data.Page;
import dev.akinova.zero.kernel.data.Repository;
import dev.akinova.zero.kernel.data.Table;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class QueryBuilderTest {

    private static final Logger LOGGER = Logger.getLogger("query-builder-test");

    @TempDir Path directory;

    @Test
    void chainsConditionsOrderingAndTerminalOperations() {
        JsonDataStore store = newStore();
        Repository<Item, String> repository = store.repository(Item.class);
        Item ada = repository.save(new Item("Ada", "alpha", 10, 2));
        Item grace = repository.save(new Item("Grace", "alpine", 20, 3));
        Item linus = repository.save(new Item("Linus", "beta", 30, 1));

        assertThat(
                        repository
                                .query()
                                .where("score")
                                .gte(10)
                                .and("score")
                                .lte(20)
                                .and("title")
                                .like("a%")
                                .orderBy("score")
                                .list())
                .extracting(Item::name)
                .containsExactly("Ada", "Grace");

        assertThat(repository.query().where("rank").in(List.of(1, 3)).orderByDesc("score").list())
                .extracting(Item::name)
                .containsExactly("Linus", "Grace");

        assertThat(repository.query().where("name").eq("Ada").first())
                .get()
                .extracting(Item::id)
                .isEqualTo(ada.id());
        assertThat(repository.query().where("name").ne("Ada").count()).isEqualTo(2);
        assertThat(repository.query().where("name").eq("Ada").exists()).isTrue();
        assertThat(repository.query().where("name").eq("Nobody").exists()).isFalse();
        assertThat(repository.query().where("name").eq("Nobody").first()).isEmpty();
        assertThat(repository.query().count()).isEqualTo(3);

        assertThat(
                        repository
                                .query()
                                .where("rank")
                                .gte(1)
                                .orderByDesc("score")
                                .offset(1)
                                .limit(1)
                                .list())
                .extracting(Item::name)
                .containsExactly("Grace");
        assertThat(
                        repository
                                .query()
                                .where("name")
                                .ne("Nobody")
                                .orderBy("score")
                                .offset(1)
                                .limit(1)
                                .list())
                .extracting(Item::name)
                .containsExactly("Grace");
        assertThat(repository.query().where("title").like("a%").orderBy("score").limit(1).count())
                .isEqualTo(2);
        assertThat(repository.query().where("title").like("a%").offset(10).exists()).isTrue();

        Page<Item> page = repository.query().orderByDesc("score").offset(1).page(0, 1);
        assertThat(page.total()).isEqualTo(2);
        assertThat(page.content()).extracting(Item::name).containsExactly("Grace");
        assertThat(repository.page(1, 2).content()).hasSize(1);

        assertThat(linus.id()).isNotNull();
        assertThat(grace.id()).isNotNull();
        assertThat(repository.query().where("rank").in(List.of(1, 3)).delete()).isEqualTo(2);
        assertThat(repository.count()).isEqualTo(1);
        store.close();
    }

    @Test
    void supportsNullChecksAndRejectsIncompleteOrAmbiguousUse() {
        JsonDataStore store = newStore();
        Repository<Item, String> repository = store.repository(Item.class);
        repository.save(new Item("Ada", null, 10, 1));
        repository.save(new Item("Grace", "alpine", 20, 2));

        assertThat(repository.query().where("title").isNull().list())
                .extracting(Item::name)
                .containsExactly("Ada");
        assertThat(repository.query().where("title").isNotNull().list())
                .extracting(Item::name)
                .containsExactly("Grace");
        List<Integer> mutableRanks = new ArrayList<>(List.of(1));
        var selected = repository.query().where("rank").in(mutableRanks);
        mutableRanks.add(2);
        assertThat(selected.list()).extracting(Item::name).containsExactly("Ada");
        assertThatThrownBy(
                        () ->
                                repository
                                        .query()
                                        .where("rank")
                                        .in(java.util.Collections.singletonList(null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> repository.query().and("title").eq("x"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("previous condition");
        assertThatThrownBy(() -> repository.query().where("name").eq(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("isNull()");
        assertThatThrownBy(() -> repository.query().delete())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("deleteAll()");
        store.close();
    }

    @Test
    void equalOrderingValuesUseIdentifierOrderAndBuildersStayImmutable() {
        JsonDataStore store = newStore();
        Repository<Item, String> repository = store.repository(Item.class);
        repository.save(new Item("Zed", "a", 10, 1));
        repository.save(new Item("Amy", "b", 10, 2));
        repository.save(new Item("Bob", "c", 10, 3));

        List<Item> ascending = repository.query().orderBy("score").list();
        assertThat(ascending).extracting(Item::id).isSortedAccordingTo(String::compareTo);

        var base = repository.query().where("score").eq(10);
        var limited = base.orderBy("score").limit(2);
        assertThat(limited.list()).hasSize(2);
        assertThat(base.list()).hasSize(3);
        assertThat(base.offset(1).list()).hasSize(2);
        assertThat(base.count()).isEqualTo(3);
        store.close();
    }

    private JsonDataStore newStore() {
        return new JsonDataStore(
                directory, new DataStoreTest.TestScheduler(false), LOGGER, Duration.ofSeconds(2));
    }

    @Table("items")
    public static final class Item extends Entity<String> {

        @Column("name")
        private String name;

        @Column("title")
        private String title;

        @Column("score")
        private int score;

        @Column("rank")
        private int rank;

        public Item() {}

        Item(String name, String title, int score, int rank) {
            this.name = name;
            this.title = title;
            this.score = score;
            this.rank = rank;
        }

        String name() {
            return name;
        }
    }
}
