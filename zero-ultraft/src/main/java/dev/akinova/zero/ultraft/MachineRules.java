package dev.akinova.zero.ultraft;

import dev.akinova.zero.api.item.ItemSpec;
import dev.akinova.zero.api.item.Recipes;
import java.util.Objects;
import java.util.function.*;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

/**
 * Explicit machine-only branch. The caller configures this during recipe construction. Common
 * requirements still apply, but player predicates and player outputs are never invoked.
 *
 * @since 0.11.0
 */
public final class MachineRules {
    Predicate<CraftContext> condition = ctx -> true;
    Function<CraftContext, ItemStack> output;
    Recipes.Ingredient fixed;

    MachineRules() {}

    public MachineRules require(Predicate<CraftContext> test) {
        condition = condition.and(test);
        return this;
    }

    public MachineRules result(Function<CraftContext, ItemStack> value) {
        fixed = null;
        output = Objects.requireNonNull(value);
        return this;
    }

    public MachineRules result(ItemSpec item) {
        fixed = Recipes.Ingredient.of(item);
        output = null;
        return this;
    }

    public MachineRules result(Material item) {
        fixed = Recipes.Ingredient.of(item);
        output = null;
        return this;
    }

    public MachineRules result(ItemStack item) {
        fixed = Recipes.Ingredient.exact(item);
        output = null;
        return this;
    }
}
