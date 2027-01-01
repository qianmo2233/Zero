package dev.akinova.zero.bukkit.item.internal;

import java.util.*;
import org.bukkit.inventory.*;

/**
 * Compare server-normalized recipes. Paper materializes a fresh wrapper on lookup, and shaped
 * recipes can be assigned different symbol names when translated to the server representation. A
 * key and output alone do not distinguish different recipes after a resource reload.
 */
final class RecipeIdentity {
    private RecipeIdentity() {}

    static boolean matches(Recipe observed, Recipe current) {
        if (observed == null || current == null) return false;
        if (observed == current) return true;
        if (observed.getClass() != current.getClass()
                || !observed.getResult().equals(current.getResult())) return false;
        return inputs(observed).equals(inputs(current));
    }

    private static List<?> inputs(Recipe recipe) {
        return switch (recipe) {
            case ShapedRecipe r -> List.of(Arrays.asList(r.getShape()), r.getIngredientMap());
            case ShapelessRecipe r -> r.getIngredientList();
            case CookingRecipe<?> r -> List.of(r.getInput(), r.getCookingTime(), r.getExperience());
            case StonecuttingRecipe r -> List.of(r.getInput());
            case SmithingTrimRecipe r ->
                    Arrays.asList(
                            sample(r.getTemplate()),
                            sample(r.getBase()),
                            sample(r.getAddition()),
                            r.getTrimPattern());
            case SmithingTransformRecipe r ->
                    Arrays.asList(
                            sample(r.getTemplate()), sample(r.getBase()), sample(r.getAddition()));
            case TransmuteRecipe r -> List.of(sample(r.getInput()), sample(r.getMaterial()));
            case BrewingRecipe r -> List.of(sample(r.getInput()), sample(r.getIngredient()));
            default -> List.of(recipe);
        };
    }

    @SuppressWarnings("deprecation")
    private static ItemStack sample(RecipeChoice choice) {
        return choice == null || choice == RecipeChoice.empty() ? null : choice.getItemStack();
    }
}
