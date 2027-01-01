package com.example.zerodemo;

import dev.akinova.zero.Zero;
import dev.akinova.zero.api.item.Items;
import dev.akinova.zero.api.item.Recipes;
import dev.akinova.zero.api.item.RegisterRecipe;
import dev.akinova.zero.kernel.runtime.Component;
import java.util.List;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;

/** A Core-only component. A marked gem can be renamed without changing its identity. */
@Component
public final class RecipeExamples {
    @RegisterRecipe("magic_sword")
    public Recipes.Spec sword() {
        var gem = Items.builder(Material.EMERALD).marker("magic:gem").build();
        return Recipes.shaped()
                .shape("G", "G", "S")
                .ingredient('G', gem)
                .ingredient('S', Material.STICK)
                .result(Items.builder(Material.IRON_SWORD).marker("magic:sword").build())
                .build();
    }

    /** Register short-lived examples to exercise all other native converters on a real server. */
    static void check(Zero zero) {
        var server = zero.plugin().getServer();
        if (!server.hasRecipe(new NamespacedKey(zero.plugin(), "magic_sword"))) {
            throw new IllegalStateException("Component recipe missing");
        }
        var entries = List.of(
                Recipes.shapeless().ingredient(Material.FLINT).result(Material.GRAVEL).build(),
                Recipes.furnace().ingredient(Material.FLINT).result(Material.STONE).build(),
                Recipes.blasting().ingredient(Material.FLINT).result(Material.STONE).build(),
                Recipes.smoking().ingredient(Material.FLINT).result(Material.STONE).build(),
                Recipes.campfire().ingredient(Material.FLINT).result(Material.STONE).build(),
                Recipes.stonecutting().ingredient(Material.FLINT).result(Material.STONE).build(),
                Recipes.transmute().ingredient(Material.IRON_SWORD).ingredient(Material.EMERALD)
                        .result(Material.DIAMOND_SWORD).build(),
                Recipes.smithingTransform().ingredient(Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE)
                        .ingredient(Material.IRON_SWORD).ingredient(Material.EMERALD)
                        .result(Material.DIAMOND_SWORD).build(),
                Recipes.smithingTrim().ingredient(Material.SENTRY_ARMOR_TRIM_SMITHING_TEMPLATE)
                        .ingredient(Material.IRON_CHESTPLATE).ingredient(Material.IRON_INGOT)
                        .pattern(NamespacedKey.minecraft("sentry")).build(),
                Recipes.brewing().ingredient(Material.POTION).ingredient(Material.FLINT)
                        .result(Material.GLASS_BOTTLE).build());
        for (var entry : entries) {
            String name = "smoke/" + entry.kind().name().toLowerCase(java.util.Locale.ROOT);
            try (var handle = zero.recipes().register(name, entry)) {
                if (!server.hasRecipe(handle.key())) throw new IllegalStateException(name);
            }
            if (server.hasRecipe(new NamespacedKey(zero.plugin(), name))) {
                throw new IllegalStateException("Recipe leaked: " + name);
            }
        }
    }
}
