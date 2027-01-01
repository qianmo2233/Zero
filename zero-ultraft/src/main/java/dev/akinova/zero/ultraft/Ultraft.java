package dev.akinova.zero.ultraft;

import dev.akinova.zero.api.item.Recipes;
import java.util.Map;
import java.util.function.Predicate;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

/**
 * Optional rule provider for plugin authors. Pass {@code Ultraft.extension()} to the Zero builder
 * before enable. Station listeners are attached only for advanced recipes, and disposed by Zero.
 * Use factories on the caller thread, register on the global thread.
 *
 * @since 0.11.0
 */
public final class Ultraft {
    private Ultraft() {}

    public static Recipes.Extension extension() {
        return new Recipes.Extension() {
            public boolean supports(Recipes.Rules rules) {
                return rules instanceof Policy;
            }

            public AutoCloseable install(Plugin owner, Map<NamespacedKey, Recipes.Active> recipes) {
                return new Stations(owner, recipes);
            }
        };
    }

    /** Read-only matching with a recipe-book example. */
    public static Recipes.Ingredient matching(ItemStack example, Predicate<ItemStack> predicate) {
        return Recipes.Ingredient.matching(example, predicate);
    }

    public static UltraftBuilder shaped() {
        return new UltraftBuilder(Recipes.Kind.SHAPED);
    }

    public static UltraftBuilder shapeless() {
        return new UltraftBuilder(Recipes.Kind.SHAPELESS);
    }

    public static UltraftBuilder furnace() {
        return new UltraftBuilder(Recipes.Kind.FURNACE);
    }

    public static UltraftBuilder blasting() {
        return new UltraftBuilder(Recipes.Kind.BLASTING);
    }

    public static UltraftBuilder smoking() {
        return new UltraftBuilder(Recipes.Kind.SMOKING);
    }

    public static UltraftBuilder campfire() {
        return new UltraftBuilder(Recipes.Kind.CAMPFIRE);
    }

    public static UltraftBuilder stonecutting() {
        return new UltraftBuilder(Recipes.Kind.STONECUTTING);
    }

    public static UltraftBuilder smithingTransform() {
        return new UltraftBuilder(Recipes.Kind.SMITHING_TRANSFORM);
    }

    public static UltraftBuilder smithingTrim() {
        return new UltraftBuilder(Recipes.Kind.SMITHING_TRIM);
    }

    public static UltraftBuilder transmute() {
        return new UltraftBuilder(Recipes.Kind.TRANSMUTE);
    }

    public static UltraftBuilder brewing() {
        return new UltraftBuilder(Recipes.Kind.BREWING);
    }
}
