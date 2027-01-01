package dev.akinova.zero.testfixtures.recipes;

import dev.akinova.zero.api.item.*;
import dev.akinova.zero.kernel.runtime.Component;
import org.bukkit.Material;

@Component
public final class RecipeDefinitions {
    private static Recipes.Spec spec(Material output) {
        return Recipes.shaped()
                .shape("AA")
                .ingredient('A', Material.EMERALD)
                .result(output)
                .build();
    }

    int calls;

    @RegisterRecipe("fixed")
    Recipes.Spec fixed() {
        return spec(Material.STONE);
    }

    @RegisterRecipe(value = "dynamic", reloadable = true)
    Recipes.Spec dynamic() {
        return spec(
                switch (++calls) {
                    case 1 -> Material.COAL;
                    case 2 -> Material.DIAMOND;
                    default -> Material.AIR;
                });
    }
}
