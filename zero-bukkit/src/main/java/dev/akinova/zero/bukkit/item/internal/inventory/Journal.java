package dev.akinova.zero.bukkit.item.internal.inventory;

import dev.akinova.zero.api.item.spi.InventoryStore;
import dev.akinova.zero.api.item.spi.InventoryStore.Entry;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.io.*;
import java.util.*;
import java.util.zip.CRC32C;

/**
 * Write-ahead record. A player save can fall on either side of the last CAS. Its receipt selects
 * one complete branch. Neither guessing a revision nor merging inventories is safe.
 */
final class Journal {
    private static final int FORMAT = 1;
    private static final int MAX_BYTES = 48 * 1024 * 1024;
    private final InventoryStore store;
    private final String owner;

    record State(String receipt, Snapshot root, Map<String, Snapshot> named) {
        State {
            named = Map.copyOf(named);
        }

        State saved(Layers current) {
            return new State(receipt, root, current.save(named));
        }
    }

    record Version(long revision, State state) {}

    Journal(InventoryStore store, String owner) {
        this.store = store;
        this.owner = owner;
    }

    Version read(UUID id, String receipt) {
        try {
            var entry = store.read(id);
            if (entry.isEmpty()) {
                if (!receipt.isEmpty())
                    throw new IOException("Player has a receipt without a record");
                return new Version(0, new State("", null, Map.of()));
            }
            Entry row = entry.get();
            if (row.payload().length() > 64 * 1024 * 1024)
                throw new IOException("Oversized journal");
            byte[] bytes = Base64.getDecoder().decode(row.payload());
            if (bytes.length < 8) throw new IOException("Truncated journal");
            CRC32C crc = new CRC32C();
            crc.update(bytes, 0, bytes.length - 4);
            try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
                if (in.readInt() != FORMAT
                        || !in.readUTF().equals(owner)
                        || !in.readUTF().equals(id.toString())
                        || in.readLong() != row.revision()
                        || !in.readUTF().equals(row.operationId().toString()))
                    throw new IOException("Wrong format, owner or revision");
                State previous = readState(in);
                State next = readState(in);
                if (in.readInt() != (int) crc.getValue() || in.read() != -1)
                    throw new IOException("Invalid journal checksum");
                if (receipt.equals(next.receipt)) return new Version(row.revision(), next);
                if (receipt.equals(previous.receipt)) return new Version(row.revision(), previous);
                throw new IOException("Unrecognized player receipt");
            }
        } catch (IOException | RuntimeException failure) {
            throw new ZeroException(
                    ErrorCode.INVENTORY_RECOVERY, "Cannot verify player record for " + id, failure);
        }
    }

    // Stop can retire the async executor before another write. A receipt-bound delta on the
    // player is consumed on next activation, without replacing the player's items a second time.
    static byte[] handoff(String receipt, Layers sampled) throws IOException {
        var buffer = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(buffer)) {
            out.writeInt(FORMAT);
            writeState(out, new State(receipt, null, sampled.save(Map.of())));
            if (buffer.size() > MAX_BYTES) throw new IOException("Exit data too large");
            CRC32C crc = new CRC32C();
            crc.update(buffer.toByteArray());
            out.writeInt((int) crc.getValue());
        }
        return buffer.toByteArray();
    }

    Version read(UUID id, InventoryLease.Ticket ticket) {
        Version row = read(id, ticket.receipt());
        byte[] delta = ticket.exit();
        if (delta == null) return row;
        try (var in = new DataInputStream(new ByteArrayInputStream(delta))) {
            if (delta.length < 8 || in.readInt() != FORMAT)
                throw new IOException("Invalid exit record");
            CRC32C crc = new CRC32C();
            crc.update(delta, 0, delta.length - 4);
            State saved = readState(in);
            if (saved.root() != null
                    || !saved.receipt().equals(ticket.receipt())
                    || in.readInt() != (int) crc.getValue()
                    || in.read() != -1) throw new IOException("Inconsistent exit record");
            var named = new HashMap<>(row.state().named());
            if (!named.keySet().containsAll(saved.named().keySet()))
                throw new IOException("Unknown persistent inventory");
            named.putAll(saved.named());
            return new Version(
                    row.revision(),
                    new State(
                            ticket.receipt(), ticket.active() ? row.state().root() : null, named));
        } catch (IOException | RuntimeException ex) {
            throw new ZeroException(
                    ErrorCode.INVENTORY_RECOVERY, "Cannot verify exit record for " + id, ex);
        }
    }

    void commit(UUID id, long revision, State before, State after) {
        UUID operation = UUID.randomUUID();
        try {
            var bytes = new ByteArrayOutputStream();
            try (var out = new DataOutputStream(bytes)) {
                out.writeInt(FORMAT);
                out.writeUTF(owner);
                out.writeUTF(id.toString());
                out.writeLong(Math.addExact(revision, 1));
                out.writeUTF(operation.toString());
                writeState(out, before);
                writeState(out, after);
                if (bytes.size() > MAX_BYTES - 4)
                    throw new IOException("Inventory journal too large");
                CRC32C crc = new CRC32C();
                crc.update(bytes.toByteArray());
                out.writeInt((int) crc.getValue());
            }
            Entry update =
                    new Entry(
                            revision + 1,
                            operation,
                            Base64.getEncoder().encodeToString(bytes.toByteArray()));
            write(id, revision, update);
        } catch (IOException | RuntimeException failure) {
            throw new ZeroException(
                    ErrorCode.INVENTORY_STORAGE,
                    "Cannot commit inventory for " + id + " operation " + operation,
                    failure);
        }
    }

    private void write(UUID id, long revision, Entry update) throws IOException {
        for (int attempt = 0; ; attempt++) {
            try {
                if (store.compareAndSet(id, revision, update)) return;
            } catch (IOException | RuntimeException uncertain) {
                Optional<Entry> seen = store.read(id);
                if (seen.filter(update::equals).isPresent()) return;
                if (attempt == 0 && seen.map(Entry::revision).orElse(0L) == revision) continue;
                throw uncertain;
            }
            if (store.read(id).filter(update::equals).isPresent()) return;
            throw new IOException("Conflicting inventory revision");
        }
    }

    private static void writeState(DataOutputStream out, State state) throws IOException {
        out.writeUTF(state.receipt);
        out.writeBoolean(state.root != null);
        if (state.root != null) writeSnapshot(out, state.root);
        out.writeInt(state.named.size());
        for (var entry : state.named.entrySet()) {
            out.writeUTF(entry.getKey());
            writeSnapshot(out, entry.getValue());
        }
    }

    private static State readState(DataInputStream in) throws IOException {
        String receipt = in.readUTF();
        Snapshot root = in.readBoolean() ? readSnapshot(in) : null;
        int count = in.readInt();
        if (count < 0 || count > in.available() / 10)
            throw new IOException("Invalid inventory count");
        Map<String, Snapshot> named = new HashMap<>();
        for (int i = 0; i < count; i++) {
            String key = in.readUTF();
            if (key.isBlank() || named.put(key, readSnapshot(in)) != null)
                throw new IOException("Invalid inventory key");
        }
        return new State(receipt, root, named);
    }

    private static void writeSnapshot(DataOutputStream out, Snapshot value) throws IOException {
        writeArray(out, value.items());
        out.writeInt(value.held());
        out.writeBoolean(value.ender() != null);
        if (value.ender() != null) writeArray(out, value.ender());
        out.writeBoolean(value.xp() != null);
        if (value.xp() != null) {
            out.writeInt(value.xp().level());
            out.writeFloat(value.xp().progress());
            out.writeInt(value.xp().total());
        }
    }

    private static Snapshot readSnapshot(DataInputStream in) throws IOException {
        String items = readArray(in);
        int slot = in.readInt();
        String chest = in.readBoolean() ? readArray(in) : null;
        Snapshot.Xp xp =
                in.readBoolean()
                        ? new Snapshot.Xp(in.readInt(), in.readFloat(), in.readInt())
                        : null;
        return new Snapshot(items, slot, chest, xp);
    }

    private static void writeArray(DataOutputStream out, String encoded) throws IOException {
        byte[] bytes = Base64.getDecoder().decode(encoded);
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    private static String readArray(DataInputStream in) throws IOException {
        int length = in.readInt();
        if (length < 5 || length > in.available())
            throw new IOException("Invalid inventory array length");
        return Base64.getEncoder().encodeToString(in.readNBytes(length));
    }
}
