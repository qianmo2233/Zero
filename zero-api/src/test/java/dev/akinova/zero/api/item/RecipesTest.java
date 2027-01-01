package dev.akinova.zero.api.item;

import static org.assertj.core.api.Assertions.*;
import static org.bukkit.Material.*;

import java.util.*;
import org.bukkit.*;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.*;
import org.mockbukkit.mockbukkit.MockBukkit;

class RecipesTest {
    @BeforeEach
    void setUp() {
        MockBukkit.mock();
    }

    @AfterEach
    void close() {
        MockBukkit.unmock();
    }

    @Test
    void rejectsInvalidDeclarations() {
        List<Runnable> invalid =
                List.of(
                        () ->
                                Recipes.shaped()
                                        .shape(" A", "B")
                                        .ingredient('A', STONE)
                                        .result(DIRT)
                                        .build(),
                        () ->
                                Recipes.shaped()
                                        .shape("A")
                                        .ingredient('B', STONE)
                                        .result(DIRT)
                                        .build(),
                        () ->
                                Recipes.shaped()
                                        .shape("A")
                                        .ingredient('A', STONE)
                                        .ingredient('A', IRON_AXE),
                        () -> Recipes.shaped().shape("    ").build(),
                        () -> Recipes.shaped().shape(" ").result(DIRT).build(),
                        () -> Recipes.shaped().ingredient(' ', STONE),
                        () -> Recipes.shapeless().ingredient('X', STONE),
                        () -> Recipes.shapeless().result(DIRT).build(),
                        () -> Recipes.furnace().ingredient(AIR),
                        () -> Recipes.furnace().ingredient(STONE).build(),
                        () -> Recipes.furnace().result(STONE).build(),
                        () -> Recipes.furnace().experience(Float.NaN),
                        () -> Recipes.furnace().cookingTime(0),
                        () ->
                                Recipes.transmute()
                                        .ingredient(STONE)
                                        .ingredient(DIRT)
                                        .result(new ItemStack(IRON_AXE))
                                        .build(),
                        () ->
                                Recipes.smithingTrim()
                                        .ingredient(STONE)
                                        .ingredient(DIRT)
                                        .ingredient(GOLD_INGOT)
                                        .build(),
                        () -> Recipes.smithingTransform().ingredient(STONE).build(),
                        () -> Recipes.brewing().ingredient(POTION).build());
        invalid.forEach(
                test -> assertThatThrownBy(test::run).isInstanceOf(IllegalArgumentException.class));
        assertThatIllegalStateException().isThrownBy(() -> Recipes.shaped().ingredient(STONE));
        assertThatIllegalStateException().isThrownBy(() -> Recipes.shapeless().shape("A"));
        assertThatIllegalStateException().isThrownBy(() -> Recipes.furnace().copyComponents(false));
    }

    @Test
    void nativeFactoriesHaveStableSnapshots() {
        var supplied = new ItemStack(IRON_INGOT, 3);
        var builder =
                Recipes.furnace().ingredient(STONE).result(supplied).experience(3).cookingTime(30);
        var spec = builder.build();
        supplied.setAmount(7);
        assertThat(spec.sameNativeDefinition(builder.build())).isTrue();
        assertThat(spec.sameNativeDefinition(builder.cookingTime(60).build())).isFalse();
        assertThat(spec.ticks()).isEqualTo(30);
        assertThat(spec.experience()).isEqualTo(3);
        assertThat(spec.result().orElseThrow().render(Items::render).getAmount()).isEqualTo(3);
        assertThatThrownBy(() -> spec.inputs().clear())
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(
                        Recipes.smithingTrim()
                                .ingredient(STONE)
                                .ingredient(DIRT)
                                .ingredient(IRON_INGOT)
                                .pattern(NamespacedKey.minecraft("sentry"))
                                .copyComponents(false)
                                .build()
                                .copyComponents())
                .isFalse();
        assertThat(
                        Recipes.smithingTransform()
                                .ingredient(STONE)
                                .ingredient(DIRT)
                                .ingredient(IRON_INGOT)
                                .result(GOLD_INGOT)
                                .build()
                                .copyComponents())
                .isTrue();
        assertThat(
                        Recipes.transmute()
                                .ingredient(STONE)
                                .ingredient(DIRT)
                                .result(COBBLESTONE)
                                .build()
                                .kind())
                .isEqualTo(Recipes.Kind.TRANSMUTE);
        assertThat(
                        Recipes.brewing()
                                .ingredient(POTION)
                                .ingredient(IRON_INGOT)
                                .result(GLASS_BOTTLE)
                                .build()
                                .inputs())
                .containsOnlyKeys('A', 'B');
        for (var recipe :
                List.of(
                        Recipes.furnace(),
                        Recipes.blasting(),
                        Recipes.smoking(),
                        Recipes.campfire()))
            assertThat(recipe.ingredient(IRON_ORE).result(IRON_INGOT).build().ticks()).isPositive();
        assertThat(Recipes.stonecutting().ingredient(STONE).result(STONE_SLAB).build().ticks())
                .isZero();
    }

    @Test
    void smartIdentitySurvivesAnvilButNotImitation() {
        var plugin = MockBukkit.createMockPlugin();
        var marker = ItemMarker.forPlugin(plugin);
        var gem = Items.builder(EMERALD).marker("magic:gem").build();
        var match = Recipes.Ingredient.of(gem).matcher(s -> Items.render(s, marker), marker);
        var stack = Items.render(gem, marker);
        stack.editMeta(m -> m.displayName(net.kyori.adventure.text.Component.text("renamed")));
        assertThat(match.test(stack)).isTrue();
        assertThat(match.test(Items.render(gem))).isFalse();
        var fake = new ItemStack(EMERALD);
        fake.editMeta(m -> m.displayName(net.kyori.adventure.text.Component.text("renamed")));
        assertThat(match.test(fake)).isFalse();
        var exact = Recipes.Ingredient.exact(stack).matcher(Items::render, marker);
        assertThat(exact.test(stack.asQuantity(3))).isTrue();
        assertThat(exact.test(fake)).isFalse();
        assertThat(Recipes.Ingredient.of(EMERALD).matcher(Items::render, marker).test(fake))
                .isTrue();
        assertThat(
                        Recipes.Ingredient.matching(
                                        stack,
                                        item -> {
                                            item.setAmount(2);
                                            return true;
                                        })
                                .matcher(Items::render, marker)
                                .test(stack))
                .isTrue();
        assertThat(stack.getAmount()).isOne();
    }
}
