package dev.akinova.zero.data.database.internal;

import com.mongodb.MongoException;
import com.mongodb.client.ClientSession;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReplaceOptions;
import com.mongodb.client.model.ReturnDocument;
import com.mongodb.client.model.Updates;
import dev.akinova.zero.kernel.data.Entity;
import dev.akinova.zero.kernel.data.Page;
import dev.akinova.zero.kernel.data.Query;
import dev.akinova.zero.kernel.data.Repository;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import org.bson.Document;
import org.bson.conversions.Bson;

/** MongoDB repository for one collection. All database calls use the store's active session. */
final class MongoRepository<T extends Entity<ID>, ID> implements Repository<T, ID> {

    private static final String COUNTERS = "zero_counters";

    private final MongoStore store;
    private final MongoEntity<T, ID> entity;
    private final MongoQueryCompiler compiler;

    MongoRepository(MongoStore store, MongoEntity<T, ID> entity, MongoQueryCompiler compiler) {
        this.store = Objects.requireNonNull(store, "store");
        this.entity = Objects.requireNonNull(entity, "entity");
        this.compiler = Objects.requireNonNull(compiler, "compiler");
    }

    @Override
    public Optional<T> find(ID id) {
        ready("Reading from collection");
        store.ensureCollection(entity.collection());
        if (id == null) {
            return Optional.empty();
        }
        Bson filter = Filters.eq("_id", entity.idOperand(id));
        return operation(
                "Reading from collection '" + entity.collection() + "'",
                () -> Optional.ofNullable(findOne(collection(), filter)).map(entity::readDocument));
    }

    @Override
    public List<T> findAll() {
        ready("Reading from collection");
        store.ensureCollection(entity.collection());
        return operation(
                "Reading from collection '" + entity.collection() + "'",
                () -> readDocuments(findAll(collection(), new Document())));
    }

    @Override
    public T save(T value) {
        ready("Writing to collection");
        Objects.requireNonNull(value, "entity");
        store.ensureCollection(entity.collection());
        if (!entity.hasId(value)) {
            if (entity.idType() == String.class) {
                entity.assignStringId(value);
            } else {
                entity.assignLongId(value, nextLongId());
            }
        }
        Document document = entity.document(value);
        ReplaceOptions options = new ReplaceOptions().upsert(true);
        operation(
                "Writing to collection '" + entity.collection() + "'",
                () -> {
                    Bson filter = Filters.eq("_id", document.get("_id"));
                    ClientSession session = store.sessionForOperation();
                    if (session == null) {
                        collection().replaceOne(filter, document, options);
                    } else {
                        collection().replaceOne(session, filter, document, options);
                    }
                    return null;
                });
        return value;
    }

    @Override
    public boolean delete(ID id) {
        ready("Deleting from collection");
        store.ensureCollection(entity.collection());
        if (id == null) {
            return false;
        }
        Bson filter = Filters.eq("_id", entity.idOperand(id));
        return operation(
                "Deleting from collection '" + entity.collection() + "'",
                () -> {
                    ClientSession session = store.sessionForOperation();
                    long deleted =
                            session == null
                                    ? collection().deleteOne(filter).getDeletedCount()
                                    : collection().deleteOne(session, filter).getDeletedCount();
                    return deleted > 0;
                });
    }

    @Override
    public List<T> query(Query query) {
        ready("Reading from collection");
        Objects.requireNonNull(query, "query");
        boolean windowed =
                query.offset() > 0 || query.limit().isPresent() || !query.orders().isEmpty();
        if (!windowed) {
            Bson filter = compiler.filter(query);
            store.ensureCollection(entity.collection());
            return operation(
                    "Reading from collection '" + entity.collection() + "'",
                    () -> readDocuments(findAll(collection(), filter)));
        }
        List<Bson> pipeline =
                compiler.pipeline(
                        query,
                        query.offset(),
                        query.limit().isPresent() ? query.limit().getAsInt() : null);
        store.ensureCollection(entity.collection());
        return operation(
                "Reading from collection '" + entity.collection() + "'",
                () -> readDocuments(aggregate(collection(), pipeline)));
    }

    @Override
    public Page<T> page(Query query, int index, int size) {
        ready("Reading from collection");
        Objects.requireNonNull(query, "query");
        if (index < 0) {
            throw new IllegalArgumentException("page index must not be negative");
        }
        if (size < 1) {
            throw new IllegalArgumentException("page size must be positive");
        }
        compiler.validate(query);
        Bson filter = compiler.filter(query);
        store.ensureCollection(entity.collection());
        return operation(
                "Paging collection '" + entity.collection() + "'",
                () -> {
                    long matches = countDocuments(collection(), filter);
                    long windowTotal = windowTotal(query, matches);
                    long from = (long) query.offset() + (long) index * size;
                    if (from >= windowTotal) {
                        return new Page<>(List.of(), index, size, windowTotal);
                    }
                    if (from > Integer.MAX_VALUE) {
                        throw new ZeroException(
                                ErrorCode.DATABASE_FAILED,
                                "page window offset is too large for the MongoDB backend");
                    }
                    int limit = (int) Math.min(size, windowTotal - from);
                    List<Bson> pipeline = compiler.pipeline(query, (int) from, limit);
                    return new Page<>(
                            readDocuments(aggregate(collection(), pipeline)),
                            index,
                            size,
                            windowTotal);
                });
    }

    @Override
    public Page<T> page(int index, int size) {
        return page(Query.all(), index, size);
    }

    @Override
    public long count() {
        ready("Counting documents in collection");
        store.ensureCollection(entity.collection());
        return operation(
                "Counting documents in collection '" + entity.collection() + "'",
                () -> countDocuments(collection(), new Document()));
    }

    @Override
    public long count(Query query) {
        ready("Counting documents in collection");
        Objects.requireNonNull(query, "query");
        compiler.validate(query);
        Bson filter = compiler.filter(query);
        store.ensureCollection(entity.collection());
        return operation(
                "Counting documents in collection '" + entity.collection() + "'",
                () -> countDocuments(collection(), filter));
    }

    @Override
    public Optional<T> findFirst(Query query) {
        ready("Reading from collection");
        Objects.requireNonNull(query, "query");
        List<Bson> pipeline = compiler.pipeline(query, query.offset(), 1);
        store.ensureCollection(entity.collection());
        return operation(
                "Reading from collection '" + entity.collection() + "'",
                () -> {
                    List<Document> documents = aggregate(collection(), pipeline);
                    return documents.isEmpty()
                            ? Optional.empty()
                            : Optional.of(entity.readDocument(documents.get(0)));
                });
    }

    @Override
    public boolean exists(Query query) {
        ready("Checking collection");
        Objects.requireNonNull(query, "query");
        compiler.validate(query);
        Bson filter = compiler.filter(query);
        store.ensureCollection(entity.collection());
        return operation(
                "Checking collection '" + entity.collection() + "'",
                () -> existsAny(collection(), filter));
    }

    private long nextLongId() {
        MongoCollection<Document> counters = store.internalCollection(COUNTERS);
        String key = store.namespace() + "\u0000" + entity.collection();
        Bson filter = Filters.eq("_id", key);
        Bson update = Updates.combine(Updates.setOnInsert("_id", key), Updates.inc("seq", 1L));
        FindOneAndUpdateOptions options =
                new FindOneAndUpdateOptions().upsert(true).returnDocument(ReturnDocument.AFTER);
        Document updated =
                operation(
                        "Generating an identifier for collection '" + entity.collection() + "'",
                        () -> {
                            ClientSession session = store.sessionForOperation();
                            return session == null
                                    ? counters.findOneAndUpdate(filter, update, options)
                                    : counters.findOneAndUpdate(session, filter, update, options);
                        });
        if (updated == null || !(updated.get("seq") instanceof Number sequence)) {
            throw new ZeroException(
                    ErrorCode.DATABASE_FAILED,
                    "MongoDB did not return a generated identifier sequence for collection '"
                            + entity.collection()
                            + "'");
        }
        return sequence.longValue();
    }

    private MongoCollection<Document> collection() {
        return store.database().getCollection(entity.collection());
    }

    private List<T> readDocuments(List<Document> documents) {
        List<T> entities = new ArrayList<>(documents.size());
        for (Document document : documents) {
            entities.add(entity.readDocument(document));
        }
        return List.copyOf(entities);
    }

    private Document findOne(MongoCollection<Document> collection, Bson filter) {
        ClientSession session = store.sessionForOperation();
        return session == null
                ? collection.find(filter).first()
                : collection.find(session, filter).first();
    }

    private List<Document> findAll(MongoCollection<Document> collection, Bson filter) {
        ClientSession session = store.sessionForOperation();
        FindIterable<Document> iterable =
                session == null ? collection.find(filter) : collection.find(session, filter);
        return iterable.into(new ArrayList<>());
    }

    private List<Document> aggregate(MongoCollection<Document> collection, List<Bson> pipeline) {
        ClientSession session = store.sessionForOperation();
        return (session == null
                        ? collection.aggregate(pipeline)
                        : collection.aggregate(session, pipeline))
                .into(new ArrayList<>());
    }

    private long countDocuments(MongoCollection<Document> collection, Bson filter) {
        ClientSession session = store.sessionForOperation();
        return session == null
                ? collection.countDocuments(filter)
                : collection.countDocuments(session, filter);
    }

    private boolean existsAny(MongoCollection<Document> collection, Bson filter) {
        ClientSession session = store.sessionForOperation();
        FindIterable<Document> iterable =
                session == null ? collection.find(filter) : collection.find(session, filter);
        return iterable.projection(new Document("_id", 1)).limit(1).first() != null;
    }

    private <R> R operation(String operation, Supplier<R> work) {
        try {
            return work.get();
        } catch (MongoException failure) {
            throw MongoErrors.failure(operation, failure);
        }
    }

    private void ready(String operation) {
        store.ensureOpen();
        store.checkThread(operation + " '" + entity.collection() + "'");
    }

    private static long windowTotal(Query query, long matches) {
        long afterOffset = Math.max(0, matches - query.offset());
        if (query.limit().isPresent()) {
            return Math.min(afterOffset, query.limit().getAsInt());
        }
        return afterOffset;
    }
}
