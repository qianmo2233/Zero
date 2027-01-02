package dev.akinova.zero.ultraft;

import dev.akinova.zero.api.item.*;
import dev.akinova.zero.api.item.spi.ItemRenderer;
import java.util.Map;
import java.util.UUID;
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
        Recipes.Ingredient fixed,
        Targets targets,
        UUID version)
        implements Recipes.Rules {
    @Override
    public Policy bind(ItemRenderer renderer) {
        ItemStack compiled = fixed == null ? null : fixed.render(renderer);
        return new Policy(
                costs,
                condition,
                player,
                output,
                playerOutput,
                machine,
                compiled == null ? machineOutput : ctx -> compiled.clone(),
                null,
                targets,
                UUID.randomUUID());
    }

    // Determine eligibility before invoking any result or consumption callback.
    boolean allowed(CraftContext ctx) {
        if (ctx.player().isPresent()) {
            return condition.test(ctx)
                    && (player == null || player.test(ctx.player().orElseThrow()));
        }
        if (machine == null && (!ctx.machineDefault() || player != null || playerOutput != null))
            return false;
        return condition.test(ctx) && (machine == null || machine.test(ctx));
    }

    ItemStack product(CraftContext ctx) {
        if (!allowed(ctx)) return null;
        if (ctx.player().isPresent()) {
            if (playerOutput != null) return playerOutput.apply(ctx.player().orElseThrow(), ctx);
        } else if (machineOutput != null) return machineOutput.apply(ctx);
        return output.apply(ctx);
    }
}
