package dev.akinova.zero.api.item;

import io.papermc.paper.persistence.PersistentDataKey;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import org.bukkit.Chunk;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.TileState;
import org.bukkit.entity.Entity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/**
 * Typed, plugin-scoped access to a Bukkit persistent data container. Create a writable handle for
 * one holder with {@link #of(ItemStack)}, {@link #of(Entity)}, {@link #of(TileState)}, {@link
 * #of(Chunk)} or {@link #of(World)}; use {@link View#of} for a read-only view that cannot change
 * any holder. A writable handle exposes the same read methods and can hand out its read-only {@link
 * #view()}.
 *
 * <p>Keys are declared with {@link Key#of(Plugin, String, PersistentDataType)} and always live in
 * the plugin's namespace, so two plugins cannot address or overwrite each other's persistent data.
 * A key carries both the namespaced key and the data type; a read whose stored primitive type does
 * not match the key's type is treated as absent.
 *
 * <p>Writes commit at the holder boundary: item writes read the current item metadata, apply the
 * change and write the metadata back; tile-state writes call {@link TileState#update()} once after
 * the change; entity, chunk and world writes mutate their live container. Item metadata, mutable
 * containers and the platform holder interfaces are never exposed. An item stack without metadata
 * (such as {@code AIR}) reads as an empty view and rejects writes; a failed tile-state update
 * throws {@link IllegalStateException}.
 *
 * <p>Use {@link Json#encode} and {@link Json#decode} to move the plugin's persistent values through
 * JSON. Thread affinity: key construction is caller-thread; reads and writes follow the holder's
 * Paper/Bukkit thread and region ownership rules (item stack metadata is caller-owned). The API
 * does not jump threads or check ownership.
 *
 * @since 0.10.0
 */
public final class Pdc {

    private final ItemStack stack;
    private final TileState tileState;
    private final PersistentDataContainer container;
    private final View view;

    private Pdc(
            ItemStack stack, TileState tileState, PersistentDataContainer container, View view) {
        this.stack = stack;
        this.tileState = tileState;
        this.container = container;
        this.view = view;
    }

    /** Creates a writable handle for an item stack's persistent data. */
    public static Pdc of(ItemStack stack) {
        Objects.requireNonNull(stack, "stack");
        return new Pdc(stack, null, null, PdcReadView.of(stack));
    }

    /**
     * Creates a writable handle for an entity's persistent data; {@code Player} is an {@code
     * Entity}.
     */
    public static Pdc of(Entity entity) {
        Objects.requireNonNull(entity, "entity");
        PersistentDataContainer container = entity.getPersistentDataContainer();
        return new Pdc(null, null, container, PdcReadView.of(container));
    }

    /** Creates a writable handle for a block entity's snapshot state. */
    public static Pdc of(TileState state) {
        Objects.requireNonNull(state, "state");
        PersistentDataContainer container = state.getPersistentDataContainer();
        return new Pdc(null, state, container, PdcReadView.of(container));
    }

    /** Creates a writable handle for a chunk's persistent data. */
    public static Pdc of(Chunk chunk) {
        Objects.requireNonNull(chunk, "chunk");
        PersistentDataContainer container = chunk.getPersistentDataContainer();
        return new Pdc(null, null, container, PdcReadView.of(container));
    }

    /** Creates a writable handle for a world's persistent data. */
    public static Pdc of(World world) {
        Objects.requireNonNull(world, "world");
        PersistentDataContainer container = world.getPersistentDataContainer();
        return new Pdc(null, null, container, PdcReadView.of(container));
    }

    /** Returns a read-only view of this handle's persistent data. */
    public View view() {
        return view;
    }

    /** Reads a typed value; see {@link View#get}. */
    public <T> Optional<T> get(Key<T> key) {
        return view.get(key);
    }

    /** Checks for a typed value; see {@link View#has}. */
    public boolean has(Key<?> key) {
        return view.has(key);
    }

    /** Lists every key in the container; see {@link View#keys()}. */
    public Set<NamespacedKey> keys() {
        return view.keys();
    }

    /** Checks whether the container is empty; see {@link View#isEmpty()}. */
    public boolean isEmpty() {
        return view.isEmpty();
    }

    /**
     * Stores a typed value under this key, replacing an existing value.
     *
     * @throws IllegalArgumentException if the item stack has no metadata
     * @throws IllegalStateException if the holder rejects the committed change
     */
    public <T> void set(Key<T> key, T value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        mutate(container -> container.set(key.dataKey(), value));
    }

    /**
     * Removes the value stored under this key; removing an absent key is a no-op.
     *
     * @throws IllegalArgumentException if the item stack has no metadata
     * @throws IllegalStateException if the holder rejects the committed change
     */
    public void remove(Key<?> key) {
        Objects.requireNonNull(key, "key");
        mutate(container -> container.remove(key.dataKey()));
    }

    /**
     * Applies one mutation to the underlying container and commits it once at the holder boundary.
     * Package-private so the JSON codec can replace a plugin's entries in one item or tile-state
     * write.
     */
    void mutate(Consumer<PersistentDataContainer> mutation) {
        Objects.requireNonNull(mutation, "mutation");
        if (stack != null) {
            ItemMeta meta = stack.getItemMeta();
            if (meta == null) {
                throw new IllegalArgumentException(
                        "item stack has no metadata: " + stack.getType());
            }
            mutation.accept(meta.getPersistentDataContainer());
            if (!stack.setItemMeta(meta)) {
                throw new IllegalStateException("item metadata was rejected by the server");
            }
            return;
        }
        mutation.accept(container);
        if (tileState != null && !tileState.update()) {
            throw new IllegalStateException(
                    "tile state could not be updated: " + tileState.getType());
        }
    }

    /**
     * A typed key owned by one plugin's namespace.
     *
     * <p>Two keys are equal when both their namespaced key and data type are equal. The key is an
     * immutable value; it may be stored in static final fields and used from any thread, but
     * reading or writing through it follows the holder's thread ownership.
     *
     * @param <T> the complex value type
     * @since 0.10.0
     */
    public static final class Key<T> {

        private final PersistentDataKey<T> dataKey;

        private Key(PersistentDataKey<T> dataKey) {
            this.dataKey = dataKey;
        }

        /**
         * Creates a key in the plugin's namespace.
         *
         * @param plugin the plugin that owns the namespace
         * @param name the key path, validated and normalised by {@link NamespacedKey}
         * @param type the persistent data type that defines the primitive storage and value type
         * @param <P> the primitive type of the data type
         * @param <T> the complex value type
         */
        public static <P, T> Key<T> of(Plugin plugin, String name, PersistentDataType<P, T> type) {
            Objects.requireNonNull(plugin, "plugin");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(type, "type");
            return new Key<>(PersistentDataKey.of(new NamespacedKey(plugin, name), type));
        }

        /** The full namespaced key, always in the owning plugin's namespace. */
        public NamespacedKey key() {
            return dataKey.key();
        }

        /** The persistent data type bound to this key. */
        public PersistentDataType<?, T> type() {
            return dataKey.dataType();
        }

        PersistentDataKey<T> dataKey() {
            return dataKey;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof Key<?> key)) {
                return false;
            }
            return dataKey.key().equals(key.dataKey.key())
                    && Objects.equals(dataKey.dataType(), key.dataKey.dataType());
        }

        @Override
        public int hashCode() {
            return Objects.hash(dataKey.key(), dataKey.dataType());
        }

        @Override
        public String toString() {
            return "Pdc.Key[" + dataKey.key() + "]";
        }
    }

    /**
     * A read-only view of a persistent data container. Views never change the holder; obtain one
     * with {@link #of(ItemStack)}, {@link #of(Entity)}, {@link #of(TileState)}, {@link #of(Chunk)}
     * or {@link #of(World)}. A writable {@link Pdc} hands out its read-only view with {@link
     * Pdc#view()}.
     *
     * @since 0.10.0
     */
    public interface View {

        /** Creates a read-only view of an item stack's current persistent data. */
        static View of(ItemStack stack) {
            return PdcReadView.of(stack);
        }

        /** Creates a read-only view of an entity's persistent data ({@code Player} included). */
        static View of(Entity entity) {
            Objects.requireNonNull(entity, "entity");
            return PdcReadView.of(entity.getPersistentDataContainer());
        }

        /** Creates a read-only view of a block entity snapshot's persistent data. */
        static View of(TileState state) {
            Objects.requireNonNull(state, "state");
            return PdcReadView.of(state.getPersistentDataContainer());
        }

        /** Creates a read-only view of a chunk's persistent data. */
        static View of(Chunk chunk) {
            Objects.requireNonNull(chunk, "chunk");
            return PdcReadView.of(chunk.getPersistentDataContainer());
        }

        /** Creates a read-only view of a world's persistent data. */
        static View of(World world) {
            Objects.requireNonNull(world, "world");
            return PdcReadView.of(world.getPersistentDataContainer());
        }

        /**
         * Reads a typed value. Returns an empty optional when the key is absent, stored under a
         * different primitive type, or cannot be decoded by the key's persistent data type.
         */
        <T> Optional<T> get(Key<T> key);

        /** Whether a value with the key's exact type is present. */
        boolean has(Key<?> key);

        /** An immutable snapshot of every key present in the container, across all namespaces. */
        Set<NamespacedKey> keys();

        /** Whether the container has no entries. */
        boolean isEmpty();
    }

    /**
     * JSON codec for a plugin's persistent data entries.
     *
     * <p>The format is {@code {"version":1,"entries":{...}}}. Each entry maps a full {@code
     * namespace:key} to {@code {"type":"...","value":...}}, with type tags {@code byte}, {@code
     * short}, {@code integer}, {@code long}, {@code float}, {@code double}, {@code string}, {@code
     * byte_array}, {@code integer_array}, {@code long_array} and {@code container} (whose value is
     * a nested entries object). Only keys in the given plugin's namespace are encoded or decoded,
     * at every nesting level; foreign-namespace keys are skipped by encoding and rejected by
     * decoding.
     *
     * <p>Encoding works at the storage level: typed booleans share the byte primitive and are
     * written as {@code byte}, and custom data types are written through their supported primitive
     * storage. Decoding writes built-in primitive data; a typed key with a matching data type reads
     * it back. List storage and other unsupported primitive shapes make encoding fail with {@link
     * IllegalArgumentException} naming the key. Encoding is deterministic (keys are sorted). Both
     * directions validate nesting depth and document size (64 levels and 1 MiB); decoding validates
     * the whole document before changing the target, then replaces the plugin's top-level keys and
     * commits the target once. Validation failures leave the target unchanged; a rejected target
     * commit throws {@link IllegalStateException}.
     *
     * @since 0.10.0
     */
    public static final class Json {

        private Json() {}

        /**
         * Encodes the plugin-scoped entries of a view as JSON.
         *
         * @throws IllegalArgumentException when an entry has an unsupported storage type or the
         *     encoded document exceeds the size or nesting limits
         */
        public static String encode(Plugin plugin, View view) {
            Objects.requireNonNull(plugin, "plugin");
            Objects.requireNonNull(view, "view");
            return PdcJsonCodec.encode(plugin, view);
        }

        /**
         * Decodes a JSON document into a target, replacing the plugin's top-level persistent keys.
         * The whole document is validated before the target is changed.
         *
         * @throws IllegalArgumentException when the document is malformed, invalid for the format,
         *     addresses another plugin's namespace, or the target item stack has no metadata
         * @throws IllegalStateException when the target holder rejects the committed change
         */
        public static void decode(Plugin plugin, String json, Pdc target) {
            Objects.requireNonNull(plugin, "plugin");
            Objects.requireNonNull(json, "json");
            Objects.requireNonNull(target, "target");
            PdcJsonCodec.decode(plugin, json, target);
        }
    }
}
