package dev.akinova.zero.data.database.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.mongodb.client.AggregateIterable;
import com.mongodb.client.ListCollectionsIterable;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import dev.akinova.zero.data.database.fixtures.Home;
import dev.akinova.zero.kernel.data.spi.DataBackendContext;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Exercises the repository, including the early return before pipeline compilation. */
class MongoPagingTest {
    private final List<List<?>> requests = new ArrayList<>();

    @Test
    void onlyNonemptyPagesReachTheDriver(@TempDir Path directory) {
        var context =
                new DataBackendContext(
                        directory, Logger.getAnonymousLogger(), Duration.ofSeconds(2), () -> false);
        try (var store = new MongoStore(context, driver(MongoClient.class), "db", "test")) {
            var ordered = store.repository(Home.class).query().orderBy("id");
            var window = ordered.offset(2).limit(2);
            var first = window.page(0, 2);
            assertThat(first.total()).isEqualTo(2);
            assertThat(first.content()).extracting(Home::id).containsExactly("id3", "id4");
            assertThat(window.page(1, 2).content()).isEmpty();
            assertThat(window.count()).isEqualTo(5);
            assertThat(window.page(Integer.MAX_VALUE, Integer.MAX_VALUE).content()).isEmpty();
            assertThat(ordered.offset(6).page(0, 1).content()).isEmpty();
            assertThat(requests).hasSize(1);
            List<?> pipeline = requests.getFirst();
            assertThat(pipeline.subList(pipeline.size() - 2, pipeline.size()))
                    .isEqualTo(List.of(new Document("$skip", 2), new Document("$limit", 2)));
            var last = ordered.offset(2).page(1, 2);
            assertThat(last.total()).isEqualTo(3);
            assertThat(last.content()).extracting(Home::id).containsExactly("id5");
        }
    }

    // Minimal driver responses for a collection of five records, ordered by identifier.
    private <T> T driver(Class<T> api) {
        return api.cast(
                Proxy.newProxyInstance(
                        api.getClassLoader(),
                        new Class<?>[] {api},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "getDatabase" -> driver(MongoDatabase.class);
                                    case "listCollections" -> driver(ListCollectionsIterable.class);
                                    case "filter" -> proxy;
                                    case "first" -> new Document("name", "homes");
                                    case "getCollection" -> driver(MongoCollection.class);
                                    case "countDocuments" -> 5L;
                                    case "aggregate" -> {
                                        requests.add((List<?>) args[0]);
                                        yield driver(AggregateIterable.class);
                                    }
                                    case "into" -> rows(requests.getLast());
                                    default -> throw new AssertionError(method);
                                }));
    }

    private static List<Document> rows(List<?> pipeline) {
        // Apply the actual skip and limit produced by the compiler to an ordered fixture.
        var rows =
                java.util.stream.IntStream.rangeClosed(1, 5)
                        .mapToObj(i -> new Document("_id", "id" + i));
        for (Object stage : pipeline) {
            if (stage instanceof Document doc) {
                if (doc.containsKey("$skip")) rows = rows.skip(doc.getInteger("$skip"));
                if (doc.containsKey("$limit")) rows = rows.limit(doc.getInteger("$limit"));
            }
        }
        return rows.toList();
    }
}
