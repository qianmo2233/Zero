package dev.akinova.zero.ultraft;

import dev.akinova.zero.api.item.Recipes;
import java.util.*;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** A proposed single craft. Nothing here changes the live inventory. */
record Craft(ItemStack output, ItemStack[] remaining, List<ItemStack> overflow) {
    static Craft compute(
            Recipes.Active active,
            World world,
            Player player,
            ItemStack[] ingredients,
            ItemStack base) {
        var inputs = Stock.copy(ingredients);
        char[] symbols = Inputs.match(active, inputs);
        if (symbols == null) return null;
        Policy rule = (Policy) active.rules();
        var context = new CraftContext(world, player, inputs, base, -1, active.spec().kind());
        return finish(rule, context, inputs, symbols);
    }

    static Craft finish(Policy rule, CraftContext context, ItemStack[] inputs, char[] symbols) {
        ItemStack output = rule.product(context);
        if (!Stock.fits(output)) return null;
        ItemStack[] remaining = new ItemStack[inputs.length];
        List<ItemStack> extra = new ArrayList<>();
        for (int i = 0; i < inputs.length; i++) {
            if (symbols[i] != 0)
                remaining[i] = Cost.apply(rule.costs().get(symbols[i]), context.at(i), extra);
        }
        return new Craft(output.clone(), remaining, List.copyOf(extra));
    }
}
