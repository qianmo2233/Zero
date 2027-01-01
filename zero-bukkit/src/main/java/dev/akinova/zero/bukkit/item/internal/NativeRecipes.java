package dev.akinova.zero.bukkit.item.internal;

import dev.akinova.zero.api.item.*;
import dev.akinova.zero.api.item.spi.ItemRenderer;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import java.util.*;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.*;

final class NativeRecipes {
    private NativeRecipes() {}

    static Recipe compile(
            NamespacedKey key, Recipes.Spec spec, ItemRenderer renderer, ItemMarker marker) {
        Map<Character, RecipeChoice> choices = new LinkedHashMap<>();
        spec.inputs()
                .forEach(
                        (symbol, input) -> {
                            RecipeChoice choice;
                            if (input.materialOnly())
                                choice =
                                        RecipeChoice.itemType(
                                                Objects.requireNonNull(
                                                        input.material().asItemType()));
                            else if (input.conditional())
                                choice =
                                        RecipeChoice.predicateChoice(
                                                input.matcher(renderer, marker),
                                                input.render(renderer));
                            else choice = RecipeChoice.exactChoice(input.render(renderer));
                            choices.put(symbol, choice);
                        });
        var c = List.copyOf(choices.values());
        ItemStack result = spec.result().map(output -> output.render(renderer)).orElse(null);
        if (result != null && (result.isEmpty() || result.getAmount() > result.getMaxStackSize()))
            throw new IllegalArgumentException("Invalid result for " + key);
        float xp = spec.experience();
        int ticks = spec.ticks();
        return switch (spec.kind()) {
            case SHAPED -> {
                var recipe =
                        new ShapedRecipe(key, result).shape(spec.shape().toArray(String[]::new));
                choices.forEach(recipe::setIngredient);
                yield recipe;
            }
            case SHAPELESS -> {
                var recipe = new ShapelessRecipe(key, result);
                c.forEach(recipe::addIngredient);
                yield recipe;
            }
            case STONECUTTING -> new StonecuttingRecipe(key, result, c.getFirst());
            case FURNACE -> new FurnaceRecipe(key, result, c.getFirst(), xp, ticks);
            case BLASTING -> new BlastingRecipe(key, result, c.getFirst(), xp, ticks);
            case SMOKING -> new SmokingRecipe(key, result, c.getFirst(), xp, ticks);
            case CAMPFIRE -> new CampfireRecipe(key, result, c.getFirst(), xp, ticks);
            case TRANSMUTE -> new TransmuteRecipe(key, result.getType(), c.get(0), c.get(1));
            case SMITHING_TRANSFORM ->
                    new SmithingTransformRecipe(
                            key, result, c.get(0), c.get(1), c.get(2), spec.copyComponents());
            case SMITHING_TRIM -> {
                var pattern =
                        RegistryAccess.registryAccess()
                                .getRegistry(RegistryKey.TRIM_PATTERN)
                                .get(spec.pattern().orElseThrow());
                if (pattern == null)
                    throw new IllegalArgumentException("Unknown trim pattern for " + key);
                yield new SmithingTrimRecipe(
                        key, c.get(0), c.get(1), c.get(2), pattern, spec.copyComponents());
            }
            case BREWING -> new BrewingRecipe(key, result, c.get(0), c.get(1));
        };
    }
}
