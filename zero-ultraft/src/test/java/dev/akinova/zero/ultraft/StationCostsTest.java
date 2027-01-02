package dev.akinova.zero.ultraft;

import static dev.akinova.zero.ultraft.UltraftTest.active;
import static org.assertj.core.api.Assertions.*;
import static org.bukkit.Material.*;

import dev.akinova.zero.api.item.Recipes;
import java.util.*;
import java.util.function.Supplier;
import org.bukkit.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.junit.jupiter.api.*;
import org.mockbukkit.mockbukkit.MockBukkit;

/**
 * Every station uses the same single-craft accounting, even if it delivers the output differently.
 */
class StationCostsTest {
    private enum Strategy {
        TAKE,
        KEEP,
        DAMAGE,
        RETURN,
        CUSTOM
    }

    private static org.bukkit.entity.Player actor;

    @BeforeAll
    static void start() {
        actor = MockBukkit.mock().addPlayer();
    }

    @AfterAll
    static void stop() {
        MockBukkit.unmock();
    }

    @Test
    void allFactoriesHonorEachStrategy() {
        Map<Recipes.Kind, Supplier<UltraftBuilder>> factories =
                Map.ofEntries(
                        Map.entry(Recipes.Kind.SHAPED, Ultraft::shaped),
                        Map.entry(Recipes.Kind.SHAPELESS, Ultraft::shapeless),
                        Map.entry(Recipes.Kind.FURNACE, Ultraft::furnace),
                        Map.entry(Recipes.Kind.BLASTING, Ultraft::blasting),
                        Map.entry(Recipes.Kind.SMOKING, Ultraft::smoking),
                        Map.entry(Recipes.Kind.CAMPFIRE, Ultraft::campfire),
                        Map.entry(Recipes.Kind.STONECUTTING, Ultraft::stonecutting),
                        Map.entry(Recipes.Kind.SMITHING_TRANSFORM, Ultraft::smithingTransform),
                        Map.entry(Recipes.Kind.SMITHING_TRIM, Ultraft::smithingTrim),
                        Map.entry(Recipes.Kind.TRANSMUTE, Ultraft::transmute),
                        Map.entry(Recipes.Kind.BREWING, Ultraft::brewing));
        assertThat(factories).containsOnlyKeys(Recipes.Kind.values());
        for (var kind : Recipes.Kind.values()) {
            for (var strategy : Strategy.values())
                exercise(kind, factories.get(kind).get(), strategy);
        }
    }

    private void exercise(Recipes.Kind kind, UltraftBuilder b, Strategy strategy) {
        ItemStack ingredient =
                switch (strategy) {
                    case TAKE -> new ItemStack(FLINT, 3);
                    case DAMAGE -> new ItemStack(IRON_AXE);
                    default -> new ItemStack(FLINT);
                };
        ItemStack[] inputs =
                switch (kind) {
                    case SHAPED, SHAPELESS -> new ItemStack[] {ingredient, null, null, null};
                    case TRANSMUTE -> new ItemStack[] {new ItemStack(IRON_SWORD), ingredient};
                    case BREWING -> new ItemStack[] {new ItemStack(POTION), ingredient};
                    case SMITHING_TRIM, SMITHING_TRANSFORM ->
                            new ItemStack[] {
                                new ItemStack(SENTRY_ARMOR_TRIM_SMITHING_TEMPLATE),
                                new ItemStack(IRON_HELMET),
                                ingredient
                            };
                    default -> new ItemStack[] {ingredient};
                };
        int index = 0;
        if (kind == Recipes.Kind.SHAPED) b.shape("G").ingredient('G', ingredient.getType());
        else {
            while (inputs[index] != ingredient) b.ingredient(inputs[index++].getType()).consume(1);
            b.ingredient(ingredient.getType());
        }
        switch (strategy) {
            case TAKE -> b.consume(2);
            case KEEP -> b.keep();
            case DAMAGE -> b.damage(2);
            case RETURN -> b.returnItem(GLASS_BOTTLE);
            case CUSTOM ->
                    b.consumeWith(
                            ctx -> {
                                assertThat(ctx.kind()).isEqualTo(kind);
                                assertThat(ctx.item()).isEqualTo(ingredient);
                                return new ItemStack(REDSTONE);
                            });
        }
        if (kind == Recipes.Kind.SMITHING_TRIM) b.pattern(NamespacedKey.minecraft("sentry"));
        else b.result(DIAMOND);
        Recipes.Active recipe = active(b.build());
        assertThat(recipe.spec().kind()).isEqualTo(kind);
        ItemStack original = ingredient.clone();
        var craft = Craft.compute(recipe, null, actor, inputs, recipe.result());
        assertThat(craft).as("%s %s", kind, strategy).isNotNull();
        ItemStack rest = craft.remaining()[index];
        switch (strategy) {
            case TAKE -> assertThat(rest).isEqualTo(new ItemStack(FLINT));
            case KEEP -> assertThat(rest).isEqualTo(ingredient);
            case DAMAGE -> assertThat(((Damageable) rest.getItemMeta()).getDamage()).isEqualTo(2);
            case RETURN -> assertThat(rest.getType()).isEqualTo(GLASS_BOTTLE);
            case CUSTOM -> assertThat(rest.getType()).isEqualTo(REDSTONE);
        }
        assertThat(ingredient).isEqualTo(original);
    }

    @Test
    void transmutationFindsReversedInputsInOffsetGridAndKeepsTheNativeOutput() {
        var recipe =
                active(
                        Ultraft.transmute()
                                // MockBukkit does not implement
                                // ItemType.getCraftingRemainingItem().
                                .ingredient(IRON_AXE)
                                .consume(1)
                                .ingredient(FLINT)
                                .consume(2)
                                .result(DIAMOND_AXE)
                                .build());
        var grid = new ItemStack[9];
        grid[5] = new ItemStack(FLINT, 3);
        grid[8] = new ItemStack(IRON_AXE);
        var named = new ItemStack(DIAMOND_AXE);
        named.editMeta(meta -> meta.displayName(net.kyori.adventure.text.Component.text("Ruby")));
        var craft = Craft.compute(recipe, null, actor, grid, named);
        assertThat(craft.output()).isEqualTo(named);
        assertThat(craft.remaining()[5]).isEqualTo(new ItemStack(FLINT));
        assertThat(craft.remaining()[8]).isNull();
        assertThat(grid[8].getType()).isEqualTo(IRON_AXE);
    }

    @Test
    void identicalCostsFromDifferentBottleDefinitionsAreChargedOnce() {
        var regular =
                active(
                        Ultraft.brewing()
                                .ingredient(POTION)
                                .ingredient(FLINT)
                                .consume(2)
                                .result(DIAMOND)
                                .build());
        var splash =
                active(
                        Ultraft.brewing()
                                .ingredient(SPLASH_POTION)
                                .ingredient(FLINT)
                                .consume(2)
                                .result(EMERALD)
                                .build());
        ItemStack[] slots = {
            new ItemStack(POTION), new ItemStack(SPLASH_POTION), null, new ItemStack(FLINT, 5), null
        };
        var batch =
                UltraftTest.brewingPlan(
                        List.of(regular, splash),
                        null,
                        slots,
                        List.of(new ItemStack(DIAMOND), new ItemStack(EMERALD)));
        assertThat(batch.items()[3]).isEqualTo(new ItemStack(FLINT, 3));
    }
}
