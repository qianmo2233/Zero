package dev.akinova.zero.bukkit.item.internal.inventory;

import dev.akinova.zero.api.item.Items;
import dev.akinova.zero.api.item.ScopedInventory.Loadout;
import java.util.Objects;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Immutable values only. No Bukkit object crosses the storage boundary. */
record Snapshot(String items, int held, String ender, Xp xp) {
    record Xp(int level, float progress, int total) {
        Xp {
            if (level < 0 || !Float.isFinite(progress) || progress < 0 || progress > 1 || total < 0)
                throw new IllegalArgumentException("Invalid experience");
        }
    }

    Snapshot {
        Objects.requireNonNull(items);
        Objects.checkIndex(held, 9);
    }

    static Snapshot capture(Player p, boolean chest, boolean experience) {
        var inv = p.getInventory();
        return new Snapshot(
                Items.encodeAll(inv.getContents()),
                inv.getHeldItemSlot(),
                chest ? Items.encodeAll(p.getEnderChest().getContents()) : null,
                experience ? new Xp(p.getLevel(), p.getExp(), p.getTotalExperience()) : null);
    }

    Snapshot subset(boolean chest, boolean experience) {
        return new Snapshot(
                items,
                held,
                chest ? Objects.requireNonNull(ender) : null,
                experience ? Objects.requireNonNull(xp) : null);
    }

    Snapshot overlay(Snapshot top) {
        return new Snapshot(
                top.items,
                top.held,
                top.ender == null ? ender : top.ender,
                top.xp == null ? xp : top.xp);
    }

    Snapshot sample(Snapshot live, boolean takeItems, boolean takeChest, boolean takeXp) {
        return new Snapshot(
                takeItems ? live.items : items,
                takeItems ? live.held : held,
                takeChest ? live.ender : ender,
                takeXp ? live.xp : xp);
    }

    void apply(Player p, Snapshot from) {
        var inventory = p.getInventory();
        // Validate both arrays before the first setter. Never truncate an unknown layout.
        ItemStack[] bag =
                from == null || !items.equals(from.items)
                        ? decode(items, inventory.getContents().length)
                        : null;
        ItemStack[] chest =
                ender != null && (from == null || !ender.equals(from.ender))
                        ? decode(ender, p.getEnderChest().getSize())
                        : null;
        if (bag != null) inventory.setContents(bag);
        if (from == null || held != from.held) inventory.setHeldItemSlot(held);
        if (chest != null) p.getEnderChest().setContents(chest);
        if (xp != null && (from == null || !xp.equals(from.xp))) {
            p.setLevel(xp.level);
            p.setExp(xp.progress);
            p.setTotalExperience(xp.total);
        }
    }

    private static ItemStack[] decode(String encoded, int size) {
        // Paper allocates from the counts in the stream. Bound them before calling the decoder.
        java.nio.ByteBuffer data =
                java.nio.ByteBuffer.wrap(java.util.Base64.getDecoder().decode(encoded));
        if (data.remaining() < 5 || data.get() != 1 || data.getInt() != size)
            throw new IllegalStateException("Inventory layout changed");
        for (int i = 0; i < size; i++) {
            if (data.remaining() < 4) throw new IllegalArgumentException("Truncated slot");
            int length = data.getInt();
            if (length < 0 || length > data.remaining())
                throw new IllegalArgumentException("Invalid slot size");
            data.position(data.position() + length);
        }
        if (data.hasRemaining()) throw new IllegalArgumentException("Unexpected inventory data");
        var decoded = Items.decodeAll(encoded);
        if (decoded.length != size) throw new IllegalStateException("Inventory layout changed");
        for (int i = 0; i < size; i++)
            if (decoded[i] != null && decoded[i].isEmpty()) decoded[i] = null;
        return decoded;
    }

    static final class Initial implements Loadout {
        private final ItemStack[] slots;
        private final ItemStack[] ender;
        private int held;
        private Xp xp;
        private boolean frozen;
        private final Thread creator = Thread.currentThread();

        Initial(Player player, boolean chest, boolean experience) {
            slots = new ItemStack[player.getInventory().getContents().length];
            ender = chest ? new ItemStack[player.getEnderChest().getSize()] : null;
            xp = experience ? new Xp(0, 0, 0) : null;
        }

        Snapshot build(java.util.function.Consumer<Loadout> init) {
            try {
                init.accept(this);
                return new Snapshot(
                        Items.encodeAll(slots),
                        held,
                        ender == null ? null : Items.encodeAll(ender),
                        xp);
            } finally {
                frozen = true;
            }
        }

        private void check() {
            if (frozen || creator != Thread.currentThread())
                throw new IllegalStateException("Loadout is not active");
        }

        private Loadout put(int index, ItemStack item) {
            check();
            slots[index] = item.clone();
            return this;
        }

        @Override
        public Loadout slot(int index, ItemStack item) {
            return put(Objects.checkIndex(index, 36), item);
        }

        @Override
        public Loadout helmet(ItemStack item) {
            return put(39, item);
        }

        @Override
        public Loadout chestplate(ItemStack item) {
            return put(38, item);
        }

        @Override
        public Loadout leggings(ItemStack item) {
            return put(37, item);
        }

        @Override
        public Loadout boots(ItemStack item) {
            return put(36, item);
        }

        @Override
        public Loadout offHand(ItemStack item) {
            return put(40, item);
        }

        @Override
        public Loadout heldSlot(int index) {
            check();
            held = Objects.checkIndex(index, 9);
            return this;
        }

        @Override
        public Loadout enderSlot(int index, ItemStack item) {
            check();
            if (ender == null) throw new IllegalStateException("Ender chest not included");
            ender[index] = item.clone();
            return this;
        }

        @Override
        public Loadout experience(int level, float progress) {
            check();
            if (xp == null) throw new IllegalStateException("Experience not included");
            if (progress >= 1) throw new IllegalArgumentException("Progress must be below 1");
            xp = new Xp(level, progress, 0);
            return this;
        }
    }
}
