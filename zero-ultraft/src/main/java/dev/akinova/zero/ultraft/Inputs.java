package dev.akinova.zero.ultraft;

import dev.akinova.zero.api.item.Recipes;
import java.util.*;
import org.bukkit.inventory.ItemStack;

/**
 * Assign each real slot once. A greedy shapeless match fails when material and exact choices
 * overlap.
 */
final class Inputs {
    private final Recipes.Active active;
    private final ItemStack[] stacks;
    private final Policy policy;
    private final char[] slots;
    private final List<Character> keys;

    private Inputs(Recipes.Active active, ItemStack[] stacks) {
        this.active = active;
        this.stacks = stacks;
        policy = (Policy) active.rules();
        slots = new char[stacks.length];
        keys = List.copyOf(active.matchers().keySet());
    }

    static char[] match(Recipes.Active active, ItemStack[] stacks) {
        Inputs inputs = new Inputs(active, stacks);
        boolean found =
                switch (active.spec().kind()) {
                    case SHAPED -> inputs.shaped();
                    case SHAPELESS, TRANSMUTE ->
                            Arrays.stream(stacks).filter(s -> !Stock.empty(s)).count()
                                            == inputs.keys.size()
                                    && inputs.assign();
                    default -> inputs.ordered();
                };
        return found ? inputs.slots : null;
    }

    private boolean accepts(int slot, char c) {
        ItemStack stack = stacks[slot];
        Cost cost = policy.costs().get(c);
        return !Stock.empty(stack)
                && (cost == null || stack.getAmount() >= cost.minimum())
                && active.matchers().get(c).test(stack);
    }

    private boolean ordered() {
        if (stacks.length != keys.size()) return false;
        for (int i = 0; i < stacks.length; i++) {
            if (!accepts(i, keys.get(i))) return false;
            slots[i] = keys.get(i);
        }
        return true;
    }

    // Cache the bipartite graph once. At most 81 predicate calls for a 3x3 grid,
    // even when the final ingredient cannot be assigned to any remaining slot.
    private boolean assign() {
        if (stacks.length > 9) return false;
        int[] options = new int[keys.size()];
        for (int i = 0; i < options.length; i++) {
            for (int j = 0; j < stacks.length; j++)
                if (accepts(j, keys.get(i))) options[i] |= 1 << j;
            if (options[i] == 0) return false;
        }
        return assign(options, 0, 0, new BitSet());
    }

    private boolean assign(int[] options, int index, int used, BitSet failed) {
        if (index == keys.size()) return true;
        if (failed.get(used)) return false;
        for (int choices = options[index] & ~used; choices != 0; choices &= choices - 1) {
            int slot = Integer.numberOfTrailingZeros(choices);
            if (assign(options, index + 1, used | (1 << slot), failed)) {
                slots[slot] = keys.get(index);
                return true;
            }
        }
        failed.set(used);
        return false;
    }

    private boolean shaped() {
        List<String> rows = active.spec().shape();
        int size = stacks.length == 4 ? 2 : 3;
        if (size * size != stacks.length) return false;
        int top = 0, left = 3, bottom = 0, right = 0;
        while (rows.get(top).isBlank()) top++;
        for (int y = top; y < rows.size(); y++) {
            for (int x = 0; x < rows.get(y).length(); x++)
                if (rows.get(y).charAt(x) != ' ') {
                    left = Math.min(left, x);
                    right = Math.max(right, x);
                    bottom = y;
                }
        }
        int width = right - left + 1, height = bottom - top + 1;
        for (int y = 0; y <= size - height; y++)
            for (int x = 0; x <= size - width; x++) {
                if (at(rows, size, top, left, width, height, x, y, false)
                        || at(rows, size, top, left, width, height, x, y, true)) return true;
            }
        return false;
    }

    private boolean at(
            List<String> rows,
            int size,
            int top,
            int left,
            int w,
            int h,
            int ox,
            int oy,
            boolean mirror) {
        for (int slot = 0; slot < slots.length; slot++) {
            int x = slot % size - ox, y = slot / size - oy;
            char c =
                    x < 0 || x >= w || y < 0 || y >= h
                            ? ' '
                            : rows.get(top + y).charAt(left + (mirror ? w - 1 - x : x));
            if (c == ' ' ? !Stock.empty(stacks[slot]) : !accepts(slot, c)) return false;
            slots[slot] = c == ' ' ? 0 : c;
        }
        return true;
    }
}
