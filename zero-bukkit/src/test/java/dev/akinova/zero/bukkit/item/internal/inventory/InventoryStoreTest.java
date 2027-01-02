package dev.akinova.zero.bukkit.item.internal.inventory;

import static org.assertj.core.api.Assertions.*;

import dev.akinova.zero.api.item.spi.InventoryStore;
import dev.akinova.zero.api.item.spi.InventoryStore.Entry;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class InventoryStoreTest {
    @TempDir Path dir;
    private final UUID id = UUID.randomUUID();

    private Entry entry(long version) {
        return new Entry(version, UUID.randomUUID(), "payload-示例-" + version);
    }

    @Test
    void durableReopenIsolationAndCorruption() throws Exception {
        var store = new FileInventoryStore(dir);
        var one = entry(1);
        var two = entry(2);
        try (store;
                var competitor = new FileInventoryStore(dir)) {
            assertThat(store.read(id)).isEmpty();
            assertThat(store.compareAndSet(id, 0, one)).isTrue();
            assertThat(store.compareAndSet(id, 0, entry(1))).isFalse();
            assertThat(store.read(id)).contains(one);
            assertThatThrownBy(() -> store.compareAndSet(id, 1, entry(3)))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> competitor.read(id)).isInstanceOf(IOException.class);
            assertThat(store.compareAndSet(id, 1, two)).isTrue();
            assertThat(store.read(UUID.randomUUID())).isEmpty();
        }
        store.close();
        assertThatThrownBy(() -> store.read(id)).isInstanceOf(IOException.class);
        try (var reopened = new FileInventoryStore(dir)) {
            assertThat(reopened.read(id)).contains(two);
            Path file = dir.resolve(id + ".dat");
            byte[] bytes = Files.readAllBytes(file);
            bytes[bytes.length - 5] ^= 4;
            Files.write(file, bytes);
            assertThatThrownBy(() -> reopened.read(id)).isInstanceOf(IOException.class);
            assertThatThrownBy(() -> reopened.compareAndSet(id, 0, entry(1)))
                    .isInstanceOf(IOException.class);
            Files.delete(file);
            assertThatThrownBy(() -> reopened.read(id)).isInstanceOf(IOException.class);
        }
    }

    @Test
    void onlyOneContenderWins() throws Exception {
        try (var store = new FileInventoryStore(dir);
                var workers = Executors.newFixedThreadPool(4)) {
            List<Future<Boolean>> tasks = new ArrayList<>();
            for (int i = 0; i < 12; i++)
                tasks.add(workers.submit(() -> store.compareAndSet(id, 0, entry(1))));
            int wins = 0;
            for (var f : tasks) if (f.get()) wins++;
            assertThat(wins).isOne();
        }
    }

    @Test
    void journalSelectsBranchByReceiptAndNeverByRecency() throws Exception {
        try (var store = new FileInventoryStore(dir)) {
            Journal journal = new Journal(store, "test");
            var initial = journal.read(id, "");
            var bag = new Snapshot("AQAAAAA=", 2, "AQAAAAA=", new Snapshot.Xp(12, .25f, 200));
            Journal.State next = new Journal.State("active", bag, Map.of("rpg", bag));
            journal.commit(id, 0, initial.state(), next);
            assertThat(journal.read(id, "active").state()).isEqualTo(next);
            assertThat(journal.read(id, "").state()).isEqualTo(initial.state());
            assertThatThrownBy(() -> journal.read(id, "bad")).hasMessageContaining("4305");
            assertThatThrownBy(() -> new Journal(store, "other").read(id, "active"))
                    .hasMessageContaining("4305");
            assertThatThrownBy(() -> journal.commit(id, 0, initial.state(), next))
                    .hasMessageContaining("4304");
            var finished = new Journal.State("exit", null, Map.of("rpg", bag));
            journal.commit(id, 1, next, finished);
            assertThat(journal.read(id, "exit").state()).isEqualTo(finished);
            assertThat(journal.read(id, "active").state()).isEqualTo(next);
            assertThatThrownBy(() -> journal.read(id, "")).hasMessageContaining("4305");
        }
    }

    @Test
    void uncertainCommitReusesTheSameOperation() throws Exception {
        var writes = new ArrayList<Entry>();
        var storage =
                new InventoryStore() {
                    Entry saved;

                    public Optional<Entry> read(UUID key) {
                        return Optional.ofNullable(saved);
                    }

                    public boolean compareAndSet(UUID key, long expected, Entry next)
                            throws IOException {
                        writes.add(next);
                        if (writes.size() == 2) saved = next;
                        throw new IOException("connection interrupted");
                    }

                    public void close() {}
                };
        var journal = new Journal(storage, "test");
        var initial = journal.read(id, "");
        journal.commit(id, 0, initial.state(), new Journal.State("to", null, Map.of()));
        assertThat(writes).hasSize(2);
        assertThat(writes.getFirst()).isEqualTo(writes.getLast());
        assertThat(journal.read(id, "to").revision()).isOne();
    }
}
