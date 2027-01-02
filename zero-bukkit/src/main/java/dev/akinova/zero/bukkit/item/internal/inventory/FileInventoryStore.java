package dev.akinova.zero.bukkit.item.internal.inventory;

import dev.akinova.zero.api.item.spi.InventoryStore;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import java.util.zip.CRC32C;

/** Single writer per directory. Comparisons and replacements share a player stripe. */
final class FileInventoryStore implements InventoryStore {
    private static final int MAGIC = 0x5A494E01;
    private static final int MAX = 64 * 1024 * 1024;
    private final Path directory;
    private final ReentrantLock[] stripes = new ReentrantLock[32];
    private final ReentrantLock ownership = new ReentrantLock();
    private FileChannel channel;
    private volatile boolean closing;
    private int calls;

    FileInventoryStore(Path directory) {
        this.directory = directory;
        for (int i = 0; i < stripes.length; i++) stripes[i] = new ReentrantLock();
    }

    private synchronized void enter() throws IOException {
        if (closing) throw new IOException("Inventory store closed");
        calls++;
    }

    private synchronized void leave() throws IOException {
        calls--;
        if (calls == 0 && closing && channel != null) channel.close();
    }

    private void ensureOwner() throws IOException {
        ownership.lock();
        try {
            if (channel != null) return;
            Files.createDirectories(directory);
            FileChannel candidate =
                    FileChannel.open(
                            directory.resolve(".lock"),
                            StandardOpenOption.CREATE,
                            StandardOpenOption.WRITE);
            try {
                FileLock lock = candidate.tryLock();
                if (lock == null) throw new IOException("Inventory directory in use");
                channel = candidate;
            } catch (OverlappingFileLockException e) {
                throw new IOException("Inventory directory in use", e);
            } finally {
                if (channel == null) candidate.close();
            }
        } finally {
            ownership.unlock();
        }
    }

    private <T> T exclusive(UUID id, Operation<T> operation) throws IOException {
        ReentrantLock stripe = stripes[id.hashCode() & (stripes.length - 1)];
        enter();
        try {
            ensureOwner();
            stripe.lock();
            try {
                return operation.run(directory.resolve(id + ".dat"));
            } finally {
                stripe.unlock();
            }
        } finally {
            leave();
        }
    }

    private interface Operation<T> {
        T run(Path file) throws IOException;
    }

    @Override
    public Optional<Entry> read(UUID id) throws IOException {
        return exclusive(id, path -> load(id, path));
    }

    private static Optional<Entry> load(UUID id, Path file) throws IOException {
        try (FileChannel in = FileChannel.open(file, StandardOpenOption.READ)) {
            long size = in.size();
            if (size < 52 || size > MAX + 52)
                throw new IOException("Invalid inventory record length");
            ByteBuffer data = ByteBuffer.allocate((int) size);
            while (data.hasRemaining()) if (in.read(data) < 0) throw new EOFException();
            CRC32C crc = new CRC32C();
            crc.update(data.array(), 0, (int) size - 4);
            data.flip();
            if (data.getInt() != MAGIC
                    || data.getLong() != id.getMostSignificantBits()
                    || data.getLong() != id.getLeastSignificantBits())
                throw new IOException("Wrong inventory record version or owner");
            long revision = data.getLong();
            UUID operation = new UUID(data.getLong(), data.getLong());
            int length = data.getInt();
            if (revision <= 0
                    || length != size - 52
                    || data.getInt((int) size - 4) != (int) crc.getValue())
                throw new IOException("Corrupt inventory record");
            data.limit((int) size - 4);
            return Optional.of(
                    new Entry(
                            revision,
                            operation,
                            StandardCharsets.UTF_8.newDecoder().decode(data).toString()));
        } catch (NoSuchFileException absent) {
            if (!Files.notExists(backup(file)) || !Files.isDirectory(file.getParent()))
                throw new IOException("Missing primary inventory record", absent);
            return Optional.empty();
        }
    }

    @Override
    public boolean compareAndSet(UUID id, long expected, Entry next) throws IOException {
        Objects.requireNonNull(next);
        if (expected < 0 || next.revision() != expected + 1)
            throw new IllegalArgumentException("Invalid inventory revision");
        return exclusive(
                id,
                file -> {
                    if (load(id, file).map(Entry::revision).orElse(0L) != expected) return false;
                    byte[] payload = next.payload().getBytes(StandardCharsets.UTF_8);
                    if (payload.length > MAX) throw new IOException("Inventory record too large");
                    ByteBuffer data = ByteBuffer.allocate(52 + payload.length);
                    data.putInt(MAGIC)
                            .putLong(id.getMostSignificantBits())
                            .putLong(id.getLeastSignificantBits())
                            .putLong(next.revision())
                            .putLong(next.operationId().getMostSignificantBits())
                            .putLong(next.operationId().getLeastSignificantBits())
                            .putInt(payload.length)
                            .put(payload);
                    CRC32C crc = new CRC32C();
                    crc.update(data.array(), 0, data.position());
                    data.putInt((int) crc.getValue()).flip();
                    Path temp = Files.createTempFile(directory, id.toString(), ".tmp");
                    try {
                        try (FileChannel out = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                            while (data.hasRemaining()) out.write(data);
                            out.force(true);
                        }
                        if (expected != 0)
                            Files.copy(file, backup(file), StandardCopyOption.REPLACE_EXISTING);
                        Files.move(
                                temp,
                                file,
                                StandardCopyOption.ATOMIC_MOVE,
                                StandardCopyOption.REPLACE_EXISTING);
                    } finally {
                        Files.deleteIfExists(temp);
                    }
                    return true;
                });
    }

    private static Path backup(Path file) {
        return file.resolveSibling(file.getFileName() + ".previous");
    }

    @Override
    public synchronized void close() throws IOException {
        closing = true;
        if (calls == 0 && channel != null) channel.close();
    }
}
