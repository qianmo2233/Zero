package dev.akinova.zero.ultraft;

import java.util.*;
import org.bukkit.inventory.ItemStack;

final class Stock {
    private Stock() {}

    static boolean empty(ItemStack item) {
        return item == null || item.isEmpty();
    }

    static ItemStack copy(ItemStack item) {
        return empty(item) ? null : item.clone();
    }

    static ItemStack[] copy(ItemStack[] input) {
        return Arrays.stream(input).map(Stock::copy).toArray(ItemStack[]::new);
    }

    static boolean fits(ItemStack item) {
        return !empty(item) && item.getAmount() > 0 && item.getAmount() <= item.getMaxStackSize();
    }

    /** May mutate only a private simulation. Return the amount that still needs a destination. */
    static int insert(ItemStack[] storage, ItemStack item, int limit) {
        int count = item.getAmount();
        for (int pass = 0; pass < 2; pass++) {
            for (int slot = 0; slot < storage.length; slot++) {
                ItemStack old = storage[slot];
                if (pass == 0 ? (empty(old) || !old.isSimilar(item)) : !empty(old)) continue;
                int before = empty(old) ? 0 : old.getAmount();
                int n = Math.min(count, Math.min(item.getMaxStackSize(), limit) - before);
                if (n <= 0) continue;
                storage[slot] = item.asQuantity(before + n);
                count -= n;
                if (count == 0) return 0;
            }
        }
        return count;
    }

    /** A receiving crafter fills enabled slots evenly, unlike a chest. */
    static int distribute(
            ItemStack[] slots, ItemStack item, java.util.function.IntPredicate disabled) {
        for (int n = 0; n < item.getAmount(); n++) {
            int at = -1, smallest = item.getMaxStackSize();
            for (int i = 0; i < slots.length; i++) {
                if (disabled.test(i)) continue;
                if (empty(slots[i])) {
                    at = i;
                    smallest = 0;
                    break;
                }
                if (slots[i].isSimilar(item) && slots[i].getAmount() < smallest) {
                    smallest = slots[i].getAmount();
                    at = i;
                }
            }
            if (at < 0) return item.getAmount() - n;
            slots[at] = item.asQuantity(smallest + 1);
        }
        return 0;
    }

    static boolean store(ItemStack[] storage, List<ItemStack> items, int max) {
        for (ItemStack item : items) if (insert(storage, item, max) != 0) return false;
        return true;
    }
}
