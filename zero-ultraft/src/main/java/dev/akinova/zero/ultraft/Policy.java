package dev.akinova.zero.ultraft;

import dev.akinova.zero.api.item.*;
import dev.akinova.zero.api.item.spi.ItemRenderer;
import java.util.Map;
import java.util.function.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

record Policy(
        Map<Character, Cost> costs,
        Predicate<CraftContext> condition,
        Predicate<Player> player,
        Function<CraftContext, ItemStack> output,
        BiFunction<Player, CraftContext, ItemStack> playerOutput,
        Predicate<CraftContext> machine,
        Function<CraftContext, ItemStack> machineOutput,
        Recipes.Ingredient fixed)
        implements Recipes.Rules {
    @Override
    public Policy bind(ItemRenderer renderer) {
        if (fixed == null) return this;
        ItemStack compiled = fixed.render(renderer);
        return new Policy(
                costs,
                condition,
                player,
                output,
                playerOutput,
                machine,
                ctx -> compiled.clone(),
                null);
    }

    ItemStack product(CraftContext ctx) {
        if (!condition.test(ctx)) return null;
        Player actor = ctx.player().orElse(null);
        if (actor == null) {
            if (machine != null) {
                if (!machine.test(ctx)) return null;
                if (machineOutput != null) return machineOutput.apply(ctx);
            } else if (player != null || playerOutput != null) return null;
        } else {
            if (player != null && !player.test(actor)) return null;
            if (playerOutput != null) return playerOutput.apply(actor, ctx);
        }
        return output.apply(ctx);
    }
}
