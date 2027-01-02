package dev.akinova.zero.bukkit.item.internal.inventory;

import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/** Shared protocol, independent of class relocation. Access only on the entity owner. */
final class InventoryLease {
    private static final NamespacedKey LOCK =
            Objects.requireNonNull(NamespacedKey.fromString("zero:scoped_inventory"));
    private final NamespacedKey receiptKey;
    private final NamespacedKey exitKey;
    private final String namespace;
    private final String instance = UUID.randomUUID().toString();

    InventoryLease(Plugin plugin) {
        namespace = new NamespacedKey(plugin, "inventory").getNamespace();
        exitKey =
                Objects.requireNonNull(
                        NamespacedKey.fromString("zero:inventory_exit/" + namespace));
        receiptKey =
                Objects.requireNonNull(
                        NamespacedKey.fromString("zero:inventory_receipt/" + namespace));
    }

    String namespace() {
        return namespace;
    }

    String instance() {
        return instance;
    }

    record Ticket(String value, String receipt, boolean active, byte[] exit) {}

    private String value(String receipt, boolean active) {
        return "1|"
                + namespace
                + "|"
                + instance
                + "|"
                + (active ? "active" : "reserved")
                + "|"
                + receipt;
    }

    private static String read(PersistentDataContainer data, NamespacedKey key) {
        if (!data.has(key)) return null;
        if (!data.has(key, PersistentDataType.STRING)) throw invalid();
        return data.get(key, PersistentDataType.STRING);
    }

    boolean marked(Player p) {
        var data = p.getPersistentDataContainer();
        if (data.has(LOCK) || data.has(exitKey)) return true;
        if (!data.has(receiptKey)) return false;
        return !data.has(receiptKey, PersistentDataType.STRING)
                || read(data, receiptKey).startsWith("active/");
    }

    Ticket claim(Player p, boolean recover, Predicate<String> running) {
        var data = p.getPersistentDataContainer();
        String raw = read(data, LOCK);
        boolean active = false;
        String saved = Objects.requireNonNullElse(read(data, receiptKey), "");
        boolean activeReceipt = saved.startsWith("active/");
        String receipt = activeReceipt ? saved.substring(7) : saved;
        if (raw != null) {
            String[] parts = raw.split("\\|", -1);
            if (parts.length != 5
                    || !"1".equals(parts[0])
                    || parts[1].isBlank()
                    || parts[2].isBlank()) throw invalid();
            if (!namespace.equals(parts[1])
                    || (!instance.equals(parts[2]) && (!recover || running.test(parts[2])))) {
                throw new ZeroException(
                        ErrorCode.INVENTORY_OCCUPIED, "Player inventory held by " + parts[1]);
            }
            active =
                    switch (parts[3]) {
                        case "active" -> true;
                        case "reserved" -> false;
                        default -> throw invalid();
                    };
            if (!parts[4].equals(receipt) || active && receipt.isEmpty()) throw invalid();
        }
        if (activeReceipt != active) throw invalid();
        if (data.has(exitKey)
                && (!data.has(exitKey, PersistentDataType.BYTE_ARRAY) || receipt.isEmpty()))
            throw invalid();
        byte[] exit = data.get(exitKey, PersistentDataType.BYTE_ARRAY);
        String claimed = value(receipt, active);
        data.set(LOCK, PersistentDataType.STRING, claimed);
        return new Ticket(claimed, receipt, active, exit);
    }

    boolean matches(Player player, Ticket ticket) {
        var data = player.getPersistentDataContainer();
        return ticket.value.equals(read(data, LOCK))
                && ((ticket.active ? "active/" : "") + ticket.receipt)
                        .equals(Objects.requireNonNullElse(read(data, receiptKey), ""));
    }

    void applied(Player p, Ticket ticket, String receipt, boolean active) {
        if (!matches(p, ticket)) throw invalid();
        var data = p.getPersistentDataContainer();
        data.set(receiptKey, PersistentDataType.STRING, (active ? "active/" : "") + receipt);
        data.remove(exitKey);
        if (active) data.set(LOCK, PersistentDataType.STRING, value(receipt, true));
        else data.remove(LOCK);
    }

    void checkpoint(Player p, String receipt, byte[] exit) {
        var data = p.getPersistentDataContainer();
        if (!value(receipt, true).equals(read(data, LOCK))
                || !("active/" + receipt).equals(read(data, receiptKey))) throw invalid();
        data.set(exitKey, PersistentDataType.BYTE_ARRAY, exit);
    }

    void handoff(Player p, String receipt, byte[] exit) {
        checkpoint(p, receipt, exit);
        var data = p.getPersistentDataContainer();
        data.set(receiptKey, PersistentDataType.STRING, receipt);
        data.remove(LOCK);
    }

    void releaseOwnReservation(Player p) {
        var data = p.getPersistentDataContainer();
        String expected = value(Objects.requireNonNullElse(read(data, receiptKey), ""), false);
        if (expected.equals(read(data, LOCK))) data.remove(LOCK);
    }

    void releaseReservation(Player p, Ticket ticket) {
        if (!ticket.active && matches(p, ticket)) p.getPersistentDataContainer().remove(LOCK);
    }

    private static ZeroException invalid() {
        return new ZeroException(
                ErrorCode.INVENTORY_RECOVERY, "Unknown inventory ownership or receipt");
    }
}
