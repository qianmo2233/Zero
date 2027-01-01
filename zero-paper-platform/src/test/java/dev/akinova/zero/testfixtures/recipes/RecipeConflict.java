package dev.akinova.zero.testfixtures.recipes;

import dev.akinova.zero.api.item.*;
import dev.akinova.zero.kernel.runtime.Component;
import org.bukkit.Material;

@Component
public final class RecipeConflict {
    private static Recipes.Spec spec(Material output) {
        return Recipes.shaped()
                .shape("AA")
                .ingredient('A', Material.EMERALD)
                .result(output)
                .build();
    }

    @RegisterRecipe("duplicate")
    Recipes.Spec one() {
        return spec(Material.STONE);
    }

    @RegisterRecipe("duplicate")
    Recipes.Spec two() {
        return spec(Material.IRON_INGOT);
    }
}
