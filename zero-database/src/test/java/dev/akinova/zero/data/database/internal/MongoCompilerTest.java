package dev.akinova.zero.data.database.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mongodb.MongoClientSettings;
import com.mongodb.MongoException;
import com.mongodb.client.MongoDatabase;
import dev.akinova.zero.data.database.fixtures.Home;
import dev.akinova.zero.kernel.data.Column;
import dev.akinova.zero.kernel.data.Entity;
import dev.akinova.zero.kernel.data.Query;
import dev.akinova.zero.kernel.data.Table;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.UUID;
import org.bson.BsonDocument;
import org.bson.Document;
import org.bson.codecs.configuration.CodecRegistry;
import org.bson.conversions.Bson;
import org.junit.jupiter.api.Test;

class MongoCompilerTest {

    @Test
    void compilesFiltersWithStoredRepresentationsAndEscapedLike() {
        MongoQueryCompiler compiler = new MongoQueryCompiler(MongoEntity.of(Home.class));

        assertThat(json(compiler.filter(Query.where("name", "Alpha"))))
                .isEqualTo("{\"name\": \"Alpha\"}");
        assertThat(
                        json(
                                compiler.filter(
                                        Query.where("level", Query.Op.GREATER_OR_EQUAL, 10)
                                                .and("active", true)
                                                .and("balance", Query.Op.LESS, 50.5))))
                .contains("\"level\"")
                .contains("\"$gte\": 10")
                .contains("\"active\": true")
                .contains("\"balance\"")
                .contains("\"$lt\": 50.5");
        assertThat(json(compiler.filter(Query.where("world", Query.Op.IS_NULL, null))))
                .isEqualTo("{\"world\": null}");
        assertThat(json(compiler.filter(Query.where("world", Query.Op.IS_NOT_NULL, null))))
                .contains("\"$ne\": null");
        assertThat(json(compiler.filter(Query.where("name", Query.Op.NOT_EQUAL, "Alpha"))))
                .contains("\"$ne\": \"Alpha\"");
        assertThat(json(compiler.filter(Query.where("name", Query.Op.IN, List.of("A", "B")))))
                .contains("\"$in\"")
                .contains("\"A\"")
                .contains("\"B\"");
        Bson like = compiler.filter(Query.where("name", Query.Op.LIKE, "a.f%_\\"));
        assertThat(like.toBsonDocument(BsonDocument.class, registry()).toJson())
                .contains("\"pattern\": \"a\\\\.f.*.\\\\\\\\\"")
                .contains("\"options\": \"is\"");

        TypedEntity typed = new TypedEntity();
        MongoQueryCompiler typedCompiler =
                new MongoQueryCompiler(MongoEntity.of(TypedEntity.class));
        assertThat(json(typedCompiler.filter(Query.where("uid", UUID_VALUE))))
                .contains("\"uid\": \"" + UUID_VALUE + "\"");
        assertThat(json(typedCompiler.filter(Query.where("state", State.ACTIVE))))
                .contains("\"state\": \"ACTIVE\"");
        assertThat(json(typedCompiler.filter(Query.where("ratio", 1.5f))))
                .contains("\"ratio\": 1.5");
        assertThatThrownBy(() -> typedCompiler.filter(Query.where("tags", "x")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("list");
        assertThatThrownBy(
                        () ->
                                typedCompiler.filter(
                                        Query.where("uid", Query.Op.GREATER, UUID_VALUE)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("UUID");
        assertThat(typed).isNotNull();
    }

    @Test
    void buildsStableNullOrderedPipelinesAndWindows() {
        MongoQueryCompiler compiler = new MongoQueryCompiler(MongoEntity.of(Home.class));
        List<Bson> pipeline =
                compiler.pipeline(Query.all().orderByDesc("level").offset(2).limit(5), 2, 5);
        assertThat(pipeline).hasSize(4);
        assertThat(((Document) pipeline.get(0)).toJson())
                .contains("\"__zero_null_0\": {\"$cond\"")
                .contains("\"$ifNull\": [\"$level\", null]");
        BsonDocument sortStage = pipeline.get(1).toBsonDocument(BsonDocument.class, registry());
        BsonDocument sortDocument = sortStage.getDocument("$sort");
        assertThat(sortDocument.getInt32("__zero_null_0").getValue()).isEqualTo(-1);
        assertThat(sortDocument.getInt32("level").getValue()).isEqualTo(-1);
        assertThat(sortDocument.getInt32("__zero_null_1").getValue()).isEqualTo(1);
        assertThat(sortDocument.getInt32("_id").getValue()).isEqualTo(1);
        assertThat(((Document) pipeline.get(2)).get("$skip")).isEqualTo(2);
        assertThat(((Document) pipeline.get(3)).get("$limit")).isEqualTo(5);

        List<Bson> first = compiler.pipeline(Query.all(), 0, 1);
        assertThat(first).hasSize(3);
        Document firstSort = (Document) first.get(1);
        assertThat(firstSort.toJson()).contains("\"_id\": 1");

        List<Bson> filtered =
                compiler.pipeline(
                        Query.where("level", Query.Op.GREATER_OR_EQUAL, 10)
                                .and("active", true)
                                .orderBy("name"),
                        0,
                        2);
        assertThat(filtered).hasSize(4);
        assertThat(filtered.get(0).toBsonDocument(BsonDocument.class, registry()).toJson())
                .contains("\"$match\"")
                .contains("\"level\"")
                .contains("\"$gte\": 10");
        assertThat(filtered.get(1)).isInstanceOf(Document.class);
        assertThat(
                        filtered.get(2)
                                .toBsonDocument(BsonDocument.class, registry())
                                .getDocument("$sort")
                                .toJson())
                .contains("\"name\": 1");

        assertThat(compiler.pipeline(Query.all().orderBy("world").orderBy("level"), 0, 1))
                .isNotEmpty();
    }

    @Test
    void mapsDocumentsRoundTripAndValidatesMetadata() {
        Home home = new Home("p1", "Alpha", 20, 100.5, true);
        home.id("home-1");
        home.world("world");
        home.note("note");
        MongoEntity<Home, String> entity = MongoEntity.of(Home.class);
        Document document = entity.document(home);
        assertThat(document.get("_id")).isEqualTo("home-1");
        assertThat(document.getBoolean("active")).isTrue();
        Home loaded = entity.readDocument(document);
        assertThat(loaded.id()).isEqualTo("home-1");
        assertThat(loaded.name()).isEqualTo("Alpha");
        assertThat(loaded.level()).isEqualTo(20);
        assertThat(loaded.balance()).isEqualTo(100.5);
        assertThat(loaded.active()).isTrue();
        assertThat(loaded.world()).isEqualTo("world");
        assertThat(loaded.note()).isEqualTo("note");

        TypedEntity typed = new TypedEntity();
        typed.id("typed-1");
        typed.uid = UUID_VALUE;
        typed.state = State.ACTIVE;
        typed.ratio = 2.5f;
        typed.tags = List.of("a", "b");
        MongoEntity<TypedEntity, String> typedEntity = MongoEntity.of(TypedEntity.class);
        Document typedDocument = typedEntity.document(typed);
        assertThat(typedDocument.get("uid")).isEqualTo(UUID_VALUE.toString());
        assertThat(typedDocument.get("state")).isEqualTo("ACTIVE");
        assertThat(typedDocument.get("ratio")).isEqualTo(2.5d);
        assertThat(typedDocument.get("tags")).isEqualTo(List.of("a", "b"));
        TypedEntity read = typedEntity.readDocument(typedDocument);
        assertThat(read.uid).isEqualTo(UUID_VALUE);
        assertThat(read.state).isEqualTo(State.ACTIVE);
        assertThat(read.ratio).isEqualTo(2.5f);
        assertThat(read.tags).containsExactly("a", "b");
    }

    @Test
    void mapsDeploymentAndDriverFailuresToStableCodes() {
        assertThat(MongoErrors.transactionUnsupported(new MongoException("standalone")).code())
                .isEqualTo(ErrorCode.DATABASE_TRANSACTION_UNSUPPORTED);
        assertThat(MongoErrors.failure("test", new MongoException(11000, "duplicate")).code())
                .isEqualTo(ErrorCode.DATA_CONSTRAINT_VIOLATION);
        assertThat(MongoErrors.failure("test", new MongoException(20, "illegal operation")).code())
                .isEqualTo(ErrorCode.DATABASE_TRANSACTION_UNSUPPORTED);
    }

    @Test
    void exposesTheMongoDatabaseToMigrationMethods() {
        MongoDatabase database =
                (MongoDatabase)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {MongoDatabase.class},
                                (instance, method, arguments) -> {
                                    throw new UnsupportedOperationException(method.getName());
                                });
        assertThat(new MongoMigrationContextImpl(database).database()).isSameAs(database);
    }

    private static final UUID UUID_VALUE = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");

    private static String json(Bson bson) {
        return bson.toBsonDocument(BsonDocument.class, registry()).toJson();
    }

    private static CodecRegistry registry() {
        return MongoClientSettings.getDefaultCodecRegistry();
    }

    enum State {
        ACTIVE,
        DISABLED
    }

    @Table("typed_entities")
    public static final class TypedEntity extends Entity<String> {

        @Column("uid")
        private UUID uid;

        @Column("state")
        private State state;

        @Column("ratio")
        private float ratio;

        @Column("tags")
        private List<String> tags;

        public TypedEntity() {}
    }
}
