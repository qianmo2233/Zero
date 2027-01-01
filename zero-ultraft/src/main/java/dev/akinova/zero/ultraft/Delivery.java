package dev.akinova.zero.ultraft;

import dev.akinova.zero.api.item.Recipes;
import java.util.*;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Simulate one click. Commit only complete iterations, including their overflow. */
record Delivery(ItemStack[] grid, ItemStack[] storage, ItemStack cursor, int count) {
    static final int SHIFT = -1;
    static final int CURSOR = -2;

    static Delivery plan(
            Recipes.Active active,
            World world,
            Player actor,
            ItemStack[] input,
            ItemStack base,
            ItemStack preview,
            ItemStack[] inventory,
            ItemStack held,
            int target,
            int limit) {
        ItemStack[] grid = Stock.copy(input);
        ItemStack[] storage = Stock.copy(inventory);
        ItemStack cursor = Stock.copy(held);
        Set<List<ItemStack>> seen = new HashSet<>();
        int count = 0;
        // A custom callback can preserve, replenish or cycle the input. Bound work per click.
        while (count < 64 && seen.add(Arrays.asList(grid))) {
            Craft craft = Craft.compute(active, world, actor, grid, base);
            if (craft == null || (count == 0 && !craft.output().equals(preview))) break;
            ItemStack[] candidate = Stock.copy(storage);
            ItemStack[] destination =
                    target == SHIFT
                            ? candidate
                            : new ItemStack[] {target == CURSOR ? cursor : candidate[target]};
            if (Stock.insert(destination, craft.output(), limit) != 0) break;
            if (target >= 0) candidate[target] = destination[0];
            if (!Stock.store(candidate, craft.overflow(), limit)) break;
            if (target == CURSOR) cursor = destination[0];
            grid = craft.remaining();
            storage = candidate;
            count++;
            if (target != SHIFT) break;
        }
        return new Delivery(grid, storage, cursor, count);
    }
}
