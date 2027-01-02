package dev.akinova.zero.data.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.akinova.zero.api.runtime.Scheduler;
import dev.akinova.zero.kernel.data.Column;
import dev.akinova.zero.kernel.data.DataStore;
import dev.akinova.zero.kernel.data.Entity;
import dev.akinova.zero.kernel.data.Query;
import dev.akinova.zero.kernel.data.Repository;
import dev.akinova.zero.kernel.data.Table;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Regression tests for the data-layer audit findings AUD-DATA-01..09, GAP-07/09/10 and the
 * main-thread flush deadlock (AUD-LEAD-08 / AUD-E2E-02 / AUD-E2E-04).
 */
class DataRegressionTest {

    private static final Logger LOGGER = Logger.getLogger("data-regression");

    @TempDir Path directory;

    // ---------------------------------------------------------------- AUD-DATA-01

    @Table("legacy")
    public static class LegacyColumns extends Entity<String> {
        @Column("_id")
        String label;

        @SuppressWarnings("rawtypes")
        @Column
        List tags;
    }

    @Test
    void jsonKeepsLegacyRawListsAndAllowsMongoIdentifierAsAUserColumn() {
        assertThat(EntityMetadata.of(LegacyColumns.class).columns()).contains("_id", "tags");
    }

    @Test
    void longColumnsAndIdentifiersAbove2Pow53SurviveRestart() {
        JsonDataStore store = store(new DataStoreTest.TestScheduler(false));
        Repository<SnowflakeEntity, String> snowflakes = store.repository(SnowflakeEntity.class);
        SnowflakeEntity row = new SnowflakeEntity();
        row.snowflake = 1_234_567_890_123_456_789L;
        row.label = "discord";
        snowflakes.save(row);

        Repository<BigIdEntity, Long> bigIds = store.repository(BigIdEntity.class);
        BigIdEntity explicit = new BigIdEntity();
        explicit.id(9_007_199_254_740_993L);
        explicit.label = "snowflake";
        bigIds.save(explicit);

        store.flush();
        String snowflakeFile = read("snowflakes.json");
        assertThat(snowflakeFile).contains("1234567890123456789");
        store.close();

        JsonDataStore reopened = store(new DataStoreTest.TestScheduler(false));
        assertThat(reopened.repository(SnowflakeEntity.class).find(row.id()))
                .get()
                .extracting(entity -> entity.snowflake)
                .isEqualTo(1_234_567_890_123_456_789L);
        assertThat(reopened.repository(BigIdEntity.class).find(9_007_199_254_740_993L))
                .as(
                        "an explicit Long identifier must keep every bit; file was:%n%s",
                        read("big_ids.json"))
                .isPresent();
        assertThat(reopened.repository(BigIdEntity.class).find(9_007_199_254_740_992L)).isEmpty();
        reopened.close();
    }

    // ---------------------------------------------------------------- AUD-DATA-02

    @Test
    void nonFiniteNumbersAreRejectedBeforeTheyCanPoisonTheFile() {
        JsonDataStore store = store(new DataStoreTest.TestScheduler(false));
        Repository<MetricEntity, String> metrics = store.repository(MetricEntity.class);
        MetricEntity bad = new MetricEntity();
        bad.value = Double.NaN;
        bad.label = "nan";
        assertThatThrownBy(() -> metrics.save(bad))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("non-finite");

        MetricEntity infinity = new MetricEntity();
        infinity.value = Double.POSITIVE_INFINITY;
        assertThatThrownBy(() -> metrics.save(infinity))
                .isInstanceOf(IllegalArgumentException.class);

        MetricEntity good = new MetricEntity();
        good.value = 1.5;
        good.label = "ok";
        metrics.save(good);
        store.flush();
        assertThat(read("metrics.json")).doesNotContain("NaN").doesNotContain("Infinity");
        store.close();

        JsonDataStore reopened = store(new DataStoreTest.TestScheduler(false));
        assertThat(reopened.repository(MetricEntity.class).count()).isEqualTo(1);
        reopened.close();
    }

    @Test
    void theJsonWriterRejectsNonFiniteNumbersDirectly() {
        assertThatThrownBy(() -> Json.write(Double.NaN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Json.write(Float.NEGATIVE_INFINITY))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ---------------------------------------------------------------- AUD-DATA-03 / OV-01

    @Test
    void deeplyNestedCorruptJsonIsQuarantinedInsteadOfOverflowingTheStack() throws IOException {
        String deep = "[".repeat(60_000) + "]".repeat(60_000);
        Files.writeString(
                directory.resolve("deep.json"),
                "{\"version\":1,\"table\":\"deep\",\"rows\":[{\"id\":\"a\",\"label\":\"x\","
                        + "\"extra\":"
                        + deep
                        + "}]}",
                StandardCharsets.UTF_8);
        JsonDataStore store = store(new DataStoreTest.TestScheduler(false));
        try {
            Repository<DeepEntity, String> deepEntities = store.repository(DeepEntity.class);
            assertThat(deepEntities.count()).isZero();
            assertThat(corruptFiles()).anyMatch(name -> name.startsWith("deep.json.corrupt-"));
        } finally {
            store.close();
        }
    }

    @Test
    void theJsonParserIsStrictAndKeepsIntegerPrecision() {
        assertThat(Json.parse("9007199254740993"))
                .isInstanceOf(Long.class)
                .isEqualTo(9_007_199_254_740_993L);
        assertThat(Json.parse("123456789012345678901234567890"))
                .isInstanceOf(BigInteger.class)
                .isEqualTo(new BigInteger("123456789012345678901234567890"));
        assertThat(Json.parse("1.5")).isInstanceOf(Double.class);
        assertThat(Json.parse("{\"a\":[1,2]}")).isInstanceOf(java.util.Map.class);

        assertThatThrownBy(() -> Json.parse("01")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Json.parse("+1")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Json.parse("1e400")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Json.parse("{\"a\":1,\"a\":2}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("duplicate");
        assertThatThrownBy(() -> Json.parse("[".repeat(1_000) + "]".repeat(1_000)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("deep");
        assertThatThrownBy(() -> Json.parse("\"raw\ncontrol\""))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aFractionalJsonValueForAnIntegralColumnIsQuarantined() throws IOException {
        Files.writeString(
                directory.resolve("notes.json"),
                "{\"version\":1,\"table\":\"notes\",\"rows\":"
                        + "[{\"id\":\"a\",\"text\":\"five\",\"score\":5.5}]}",
                StandardCharsets.UTF_8);
        JsonDataStore store = store(new DataStoreTest.TestScheduler(false));
        try {
            assertThat(store.repository(NoteEntity.class).count()).isZero();
            assertThat(corruptFiles()).anyMatch(name -> name.startsWith("notes.json.corrupt-"));
        } finally {
            store.close();
        }
    }

    // ---------------------------------------------------------------- AUD-DATA-04

    @Test
    void enumOrderingUsesConstantNameNotDeclarationOrdinal() {
        JsonDataStore store = store(new DataStoreTest.TestScheduler(false));
        Repository<GradeEntity, String> grades = store.repository(GradeEntity.class);
        for (Grade grade : List.of(Grade.ZETA, Grade.ALPHA, Grade.MU)) {
            GradeEntity entity = new GradeEntity();
            entity.grade = grade;
            grades.save(entity);
        }
        assertThat(grades.query(Query.all().orderBy("grade")))
                .extracting(entity -> entity.grade)
                .containsExactly(Grade.ALPHA, Grade.MU, Grade.ZETA);
        store.close();
    }

    // ---------------------------------------------------------------- AUD-DATA-05

    @Test
    void queryValuesAreTypeCheckedAndNeverSilentlyTruncated() {
        JsonDataStore store = store(new DataStoreTest.TestScheduler(false));
        Repository<NoteEntity, String> notes = store.repository(NoteEntity.class);
        NoteEntity five = new NoteEntity();
        five.text = "five";
        five.score = 5;
        notes.save(five);
        NoteEntity noText = new NoteEntity();
        noText.text = null;
        noText.score = 6;
        notes.save(noText);

        assertThat(notes.query(Query.where("score", 5.9))).isEmpty();
        assertThat(notes.query(Query.where("score", Query.Op.GREATER, 5.9))).isEmpty();
        assertThat(notes.query(Query.where("id", null))).isEmpty();
        assertThat(notes.query(Query.where("text", null)))
                .extracting(entity -> entity.score)
                .containsExactly(6);
        assertThatThrownBy(() -> notes.query(Query.where("score", "abc")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> notes.query(Query.where("missing", 1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> notes.query(Query.all().orderBy("missing")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(notes.query(Query.where("score", Query.Op.IN, List.of(5, 6)))).hasSize(2);
        store.close();
    }

    // ---------------------------------------------------------------- AUD-DATA-06 / AUD-E2E-04

    @Test
    void closingTheStoreWithAnUnfinishedTransactionRollsItBack() {
        JsonDataStore store = store(new DataStoreTest.TestScheduler(false));
        Repository<TxEntity, String> repository = store.repository(TxEntity.class);
        DataStore.Transaction transaction = store.transaction();
        TxEntity uncommitted = new TxEntity();
        uncommitted.label = "uncommitted";
        repository.save(uncommitted);
        String id = uncommitted.id();
        store.close();

        JsonDataStore reopened = store(new DataStoreTest.TestScheduler(false));
        assertThat(reopened.repository(TxEntity.class).find(id)).isEmpty();
        reopened.close();
    }

    // ---------------------------------------------------------------- AUD-LEAD-08 / AUD-E2E-02

    @Test
    void mainThreadFlushWritesTheQueuedBatchWithoutASchedulerTick() {
        DataStoreTest.TestScheduler scheduler = new DataStoreTest.TestScheduler(true);
        JsonDataStore store = store(scheduler);
        Repository<TxEntity, String> repository = store.repository(TxEntity.class);
        TxEntity entity = new TxEntity();
        entity.label = "main-thread";
        repository.save(entity);
        assertThat(Files.exists(directory.resolve("txes.json"))).isFalse();

        store.flush(); // no scheduler tick: the calling (main) thread drains the batch itself

        assertThat(Files.exists(directory.resolve("txes.json"))).isTrue();
        assertThat(read("txes.json")).contains("main-thread");
        scheduler.runAll(); // the stale scheduled task must not write or corrupt anything
        assertThat(read("txes.json")).contains("main-thread");
        store.close();
    }

    @Test
    void mainThreadTransactionCommitWritesWithoutASchedulerTick() {
        DataStoreTest.TestScheduler scheduler = new DataStoreTest.TestScheduler(true);
        JsonDataStore store = store(scheduler);
        Repository<TxEntity, String> repository = store.repository(TxEntity.class);
        try (DataStore.Transaction transaction = store.transaction()) {
            TxEntity entity = new TxEntity();
            entity.label = "committed";
            repository.save(entity);
            transaction.commit();
            assertThat(Files.exists(directory.resolve("txes.json")))
                    .as("commit() must not wait for a scheduler heartbeat on the calling thread")
                    .isTrue();
        }
        scheduler.runAll();
        store.close();
    }

    // ---------------------------------------------------------------- AUD-DATA-07

    @Test
    void flushRecoversAfterATransientWriteFailure() throws IOException {
        DataStoreTest.TestScheduler scheduler = new DataStoreTest.TestScheduler(true);
        JsonDataStore store =
                new JsonDataStore(directory, scheduler, LOGGER, Duration.ofMillis(250));
        Repository<TxEntity, String> repository = store.repository(TxEntity.class);
        Files.createDirectory(directory.resolve("txes.json"));
        TxEntity first = new TxEntity();
        first.label = "first";
        repository.save(first);
        scheduler.runAll(); // the drain fails because the table path is a directory
        assertThatThrownBy(store::flush).isInstanceOf(ZeroException.class);
        Files.delete(directory.resolve("txes.json"));

        TxEntity second = new TxEntity();
        second.label = "second";
        repository.save(second);

        store.flush(); // must write the recovery save instead of replaying the stale failure
        assertThat(read("txes.json")).contains("first").contains("second");
        store.close();
    }

    // ---------------------------------------------------------------- AUD-DATA-08

    @Test
    void commitOnlyRewritesTablesTouchedByTheTransaction() {
        JsonDataStore store = store(new DataStoreTest.TestScheduler(false));
        Repository<TxEntity, String> txes = store.repository(TxEntity.class);
        store.repository(OtherEntity.class);
        TxEntity before = new TxEntity();
        before.label = "before";
        txes.save(before);

        store.transaction(
                transaction -> {
                    TxEntity inside = new TxEntity();
                    inside.label = "inside";
                    txes.save(inside);
                });

        assertThat(Files.exists(directory.resolve("others.json")))
                .as("an untouched open table must not be rewritten by a commit")
                .isFalse();
        store.close();
    }

    // ---------------------------------------------------------------- AUD-DATA-09

    @Test
    void uniqueConflictNamesTheActuallyConflictingColumn() {
        JsonDataStore store = store(new DataStoreTest.TestScheduler(false));
        Repository<TwoUniqueEntity, String> repository = store.repository(TwoUniqueEntity.class);
        TwoUniqueEntity first = new TwoUniqueEntity();
        first.email = "a@example.com";
        first.handle = "ada";
        repository.save(first);
        TwoUniqueEntity second = new TwoUniqueEntity();
        second.email = "b@example.com";
        second.handle = "ada";

        assertThatThrownBy(() -> repository.save(second))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("handle")
                .hasMessageNotContaining("'email'");
        store.close();
    }

    // ---------------------------------------------------------------- GAP-07 / GAP-10

    @Test
    void keyColumnsRejectDuplicateValuesIncludingDuplicateUnsetKeys() {
        JsonDataStore store = store(new DataStoreTest.TestScheduler(false));
        Repository<KeyEntity, String> repository = store.repository(KeyEntity.class);
        KeyEntity unset = new KeyEntity();
        unset.label = "one";
        repository.save(unset);

        KeyEntity secondUnset = new KeyEntity();
        secondUnset.label = "two";
        assertThatThrownBy(() -> repository.save(secondUnset))
                .as("at most one row may leave the natural key unset")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("code");

        KeyEntity keyed = new KeyEntity();
        keyed.code = "shared";
        repository.save(keyed);
        KeyEntity duplicate = new KeyEntity();
        duplicate.code = "shared";
        assertThatThrownBy(() -> repository.save(duplicate))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("code");
        store.close();
    }

    @Test
    void nonStringListColumnsAreRejectedAtDeclarationTime() {
        JsonDataStore store = store(new DataStoreTest.TestScheduler(false));
        try {
            assertThatThrownBy(() -> store.repository(IntegerListEntity.class))
                    .isInstanceOf(ZeroException.class)
                    .satisfies(
                            failure ->
                                    assertThat(((ZeroException) failure).code())
                                            .isEqualTo(ErrorCode.DATA_INVALID_ENTITY));
        } finally {
            store.close();
        }
    }

    private JsonDataStore store(Scheduler scheduler) {
        return new JsonDataStore(directory, scheduler, LOGGER, Duration.ofSeconds(2));
    }

    private String read(String name) {
        try {
            return Files.readString(directory.resolve(name), StandardCharsets.UTF_8);
        } catch (IOException failure) {
            return "<unreadable: " + failure + ">";
        }
    }

    private List<String> corruptFiles() {
        try (var files = Files.list(directory)) {
            return files.map(path -> path.getFileName().toString())
                    .filter(name -> name.contains(".corrupt-"))
                    .toList();
        } catch (IOException failure) {
            throw new IllegalStateException(failure);
        }
    }

    @Table("snowflakes")
    public static final class SnowflakeEntity extends Entity<String> {

        @Column("snowflake")
        long snowflake;

        @Column("label")
        String label;
    }

    @Table("big_ids")
    public static final class BigIdEntity extends Entity<Long> {

        @Column("label")
        String label;
    }

    @Table("metrics")
    public static final class MetricEntity extends Entity<String> {

        @Column("value")
        double value;

        @Column("label")
        String label;
    }

    @Table("deep")
    public static final class DeepEntity extends Entity<String> {

        @Column("label")
        String label;
    }

    @Table("grades")
    public static final class GradeEntity extends Entity<String> {

        @Column("grade")
        Grade grade;
    }

    enum Grade {
        ZETA,
        ALPHA,
        MU
    }

    @Table("notes")
    public static final class NoteEntity extends Entity<String> {

        @Column("text")
        String text;

        @Column("score")
        int score;
    }

    @Table("txes")
    public static final class TxEntity extends Entity<String> {

        @Column("label")
        String label;
    }

    @Table("others")
    public static final class OtherEntity extends Entity<String> {

        @Column("note")
        String note;
    }

    @Table("two_unique")
    public static final class TwoUniqueEntity extends Entity<String> {

        @Column(value = "email", unique = true)
        String email;

        @Column(value = "handle", unique = true)
        String handle;
    }

    @Table("keyed")
    public static final class KeyEntity extends Entity<String> {

        @Column(value = "code", key = true)
        String code;

        @Column("label")
        String label;
    }

    @Table("integer_lists")
    public static final class IntegerListEntity extends Entity<String> {

        @Column("values")
        List<Integer> values;
    }
}
