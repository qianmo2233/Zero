package dev.akinova.zero.ultraft;

import java.util.*;
import org.bukkit.NamespacedKey;
import org.bukkit.block.TileState;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/**
 * A per-slot receipt for timed operations. Persist only values, not live recipes or callbacks. Each
 * activation has a new version, so a reload cannot turn old progress into new output.
 */
final class WorkOrder {
    private final NamespacedKey[] keys = new NamespacedKey[4];

    WorkOrder(Plugin plugin) {
        for (int i = 0; i < keys.length; i++)
            keys[i] = new NamespacedKey(plugin, "ultraft/process_" + i);
    }

    private static List<String> stamp(Selection selected, ItemStack[] inputs) {
        Machine m = selected.machine();
        List<String> values =
                new ArrayList<>(
                        List.of(
                                Integer.toString(selected.rank()),
                                selected.key().toString(),
                                selected.policy().version().toString(),
                                m.type().name(),
                                Objects.toString(m.model(), ""),
                                m.id()));
        // A hopper can add more identical ingredients. Match their components and
        // recheck the quantity required by the recipe at completion.
        for (ItemStack item : inputs)
            values.add(Base64.getEncoder().encodeToString(item.asOne().serializeAsBytes()));
        return values;
    }

    boolean present(TileState tile, int slot) {
        return tile.getPersistentDataContainer().has(keys[slot]);
    }

    // Some completion events omit the native recipe. The receipt can identify
    // the active key but never grants permission or replaces input validation.
    NamespacedKey startedKey(TileState tile, int slot) {
        var receipt =
                tile.getPersistentDataContainer()
                        .get(keys[slot], PersistentDataType.LIST.strings());
        return receipt == null || receipt.size() < 6
                ? null
                : NamespacedKey.fromString(receipt.get(1));
    }

    boolean bound(TileState tile, int slot) {
        var value =
                tile.getPersistentDataContainer()
                        .get(keys[slot], PersistentDataType.LIST.strings());
        return value != null && !value.isEmpty() && !value.getFirst().equals("0");
    }

    boolean start(TileState tile, int slot, Selection selection, ItemStack[] input) {
        var data = tile.getPersistentDataContainer();
        if (selection == Selection.PASS) {
            data.remove(keys[slot]);
            return false;
        }
        boolean permitted = selection.allowed(input);
        data.set(
                keys[slot],
                PersistentDataType.LIST.strings(),
                permitted
                        ? stamp(selection, input)
                        : List.of(Integer.toString(selection.rank()), "denied"));
        return permitted;
    }

    // Consume the receipt in the caller's snapshot. No world changes until update().
    boolean finish(TileState tile, int slot, Selection selection, ItemStack[] input) {
        var data = tile.getPersistentDataContainer();
        var receipt = data.get(keys[slot], PersistentDataType.LIST.strings());
        data.remove(keys[slot]);
        return selection.active() != null
                && receipt != null
                && receipt.equals(stamp(selection, input));
    }
}
