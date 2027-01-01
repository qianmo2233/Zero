package dev.akinova.zero.api.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.akinova.zero.kernel.text.Text;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.CustomModelData;
import io.papermc.paper.datacomponent.item.ItemEnchantments;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.exception.UnimplementedOperationException;

class ItemDataComponentsTest {

    @BeforeEach
    void setUp() {
        MockBukkit.mock();
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    void glintIsATriStateComponent() {
        ItemStack on = Items.render(Items.builder(Material.DIAMOND_SWORD).glint(true).build());
        assertThat(on.getData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE)).isTrue();

        ItemStack off = Items.render(Items.builder(Material.DIAMOND_SWORD).glint(false).build());
        assertThat(off.getData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE)).isFalse();

        ItemStack unset = Items.render(Items.builder(Material.DIAMOND_SWORD).build());
        assertThat(unset.hasData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE)).isFalse();

        ItemSpec explicitOff = Items.builder(Material.DIAMOND_SWORD).glint(false).build();
        assertThat(explicitOff.glint()).contains(false);
        assertThat(explicitOff.glow()).isFalse();
        assertThat(Items.read(off).orElseThrow().glint()).contains(false);
    }

    @Test
    void glowUsesTheGlintComponentWithoutAFakeEnchantment() {
        ItemSpec spec = Items.builder(Material.DIAMOND_SWORD).glow().build();

        ItemStack stack = Items.render(spec);

        assertThat(stack.getData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE)).isTrue();
        assertThat(stack.getItemMeta().hasEnchants()).isFalse();
        assertThat(spec.glow()).isTrue();
        assertThat(Items.read(stack).orElseThrow().glow()).isTrue();
    }

    @Test
    void enchantmentsRoundTripThroughTheSnapshot() {
        ItemSpec spec =
                Items.builder(Material.DIAMOND_SWORD)
                        .enchant(Enchantment.SHARPNESS, 5)
                        .enchant(Enchantment.UNBREAKING, 3)
                        .build();

        ItemStack stack = Items.render(spec);

        ItemEnchantments data = stack.getData(DataComponentTypes.ENCHANTMENTS);
        assertThat(data).isNotNull();
        assertThat(data.enchantments())
                .containsEntry(Enchantment.SHARPNESS, 5)
                .containsEntry(Enchantment.UNBREAKING, 3);
        ItemSpec read = Items.read(stack).orElseThrow();
        assertThat(read.enchantments())
                .containsEntry(Enchantment.SHARPNESS, 5)
                .containsEntry(Enchantment.UNBREAKING, 3);
        assertThat(read).isEqualTo(spec);
    }

    @Test
    void invalidEnchantmentLevelsAreRejected() {
        assertThatThrownBy(
                        () ->
                                Items.builder(Material.DIAMOND_SWORD)
                                        .enchant(Enchantment.SHARPNESS, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("between 1 and 255");
        assertThatThrownBy(
                        () ->
                                Items.builder(Material.DIAMOND_SWORD)
                                        .enchant(Enchantment.SHARPNESS, 256))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () ->
                                Items.builder(Material.DIAMOND_SWORD)
                                        .enchantments(Map.of(Enchantment.SHARPNESS, 0)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void tooltipDisplayRoundTrips() {
        ItemSpec spec =
                Items.builder(Material.DIAMOND_SWORD)
                        .tooltipHidden(true)
                        .hiddenComponents(List.of(DataComponentTypes.ATTRIBUTE_MODIFIERS))
                        .build();

        ItemStack stack = Items.render(spec);

        TooltipDisplay display = stack.getData(DataComponentTypes.TOOLTIP_DISPLAY);
        assertThat(display).isNotNull();
        assertThat(display.hideTooltip()).isTrue();
        assertThat(display.hiddenComponents()).contains(DataComponentTypes.ATTRIBUTE_MODIFIERS);
        ItemSpec read = Items.read(stack).orElseThrow();
        assertThat(read.tooltipHidden()).isTrue();
        assertThat(read.hiddenComponents()).contains(DataComponentTypes.ATTRIBUTE_MODIFIERS);
        assertThat(read).isEqualTo(spec);
    }

    @Test
    void tooltipHiddenCanBeCombinedWithASingleHiddenComponent() {
        ItemSpec spec =
                Items.builder(Material.DIAMOND_SWORD)
                        .addHiddenComponent(DataComponentTypes.ATTRIBUTE_MODIFIERS)
                        .build();

        TooltipDisplay display = Items.render(spec).getData(DataComponentTypes.TOOLTIP_DISPLAY);

        assertThat(display).isNotNull();
        assertThat(display.hideTooltip()).isFalse();
        assertThat(display.hiddenComponents()).contains(DataComponentTypes.ATTRIBUTE_MODIFIERS);
    }

    @Test
    void modernCustomModelDataRoundTrips() {
        CustomModelData value =
                CustomModelData.customModelData()
                        .addFloat(1.5F)
                        .addFlag(true)
                        .addString("blade")
                        .addColor(Color.fromRGB(0x112233))
                        .build();
        ItemSpec spec =
                Items.builder(Material.DIAMOND_SWORD).customModelDataComponent(value).build();

        ItemStack stack = Items.render(spec);

        assertThat(stack.getData(DataComponentTypes.CUSTOM_MODEL_DATA)).isEqualTo(value);
        ItemSpec read = Items.read(stack).orElseThrow();
        assertThat(read.customModelDataComponent()).contains(value);
        assertThat(read).isEqualTo(spec);
    }

    @Test
    void legacyAndModernCustomModelDataAreMutuallyExclusiveLastWriteWins() {
        CustomModelData modern = CustomModelData.customModelData().addString("model").build();

        ItemSpec legacyLast =
                Items.builder(Material.DIAMOND_SWORD)
                        .customModelDataComponent(modern)
                        .customModelData(7)
                        .build();
        assertThat(legacyLast.customModelData()).hasValue(7);
        assertThat(legacyLast.customModelDataComponent()).isEmpty();
        ItemStack legacyStack = Items.render(legacyLast);
        // MockBukkit keeps the legacy ItemMeta value separate from the data-component view, so
        // assert the legacy meta here (real Paper exposes both through the same component).
        assertThat(legacyStack.getItemMeta().getCustomModelData()).isEqualTo(7);
        assertThat(Items.read(legacyStack).orElseThrow()).isEqualTo(legacyLast);

        ItemSpec modernLast =
                Items.builder(Material.DIAMOND_SWORD)
                        .customModelData(7)
                        .customModelDataComponent(modern)
                        .build();
        assertThat(modernLast.customModelData()).isEmpty();
        assertThat(modernLast.customModelDataComponent()).contains(modern);
        ItemStack modernStack = Items.render(modernLast);
        assertThat(modernStack.getData(DataComponentTypes.CUSTOM_MODEL_DATA)).isEqualTo(modern);
        assertThat(Items.read(modernStack).orElseThrow()).isEqualTo(modernLast);
    }

    @Test
    void nullCustomModelDataSettersClearOnlyTheirOwnView() {
        CustomModelData modern = CustomModelData.customModelData().addString("model").build();

        ItemSpec clearedLegacy =
                Items.builder(Material.DIAMOND_SWORD)
                        .customModelData(7)
                        .customModelData(null)
                        .build();
        assertThat(clearedLegacy.customModelData()).isEmpty();
        assertThat(clearedLegacy.customModelDataComponent()).isEmpty();

        ItemSpec keptModern =
                Items.builder(Material.DIAMOND_SWORD)
                        .customModelDataComponent(modern)
                        .customModelData(null)
                        .build();
        assertThat(keptModern.customModelDataComponent()).contains(modern);
    }

    @Test
    void nonFiniteCustomModelDataFloatsAreRejected() {
        assertThatThrownBy(
                        () ->
                                Items.builder(Material.DIAMOND_SWORD)
                                        .customModelDataComponent(
                                                CustomModelData.customModelData()
                                                        .addFloat(Float.NaN)
                                                        .build()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("finite");
        assertThatThrownBy(
                        () ->
                                Items.builder(Material.DIAMOND_SWORD)
                                        .customModelDataComponent(
                                                CustomModelData.customModelData()
                                                        .addFloat(Float.POSITIVE_INFINITY)
                                                        .build()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () ->
                                Items.builder(Material.DIAMOND_SWORD)
                                        .customModelDataComponent(
                                                CustomModelData.customModelData()
                                                        .addFloat(Float.NEGATIVE_INFINITY)
                                                        .build()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void removedComponentsAreUnsetAfterRendering() {
        ItemSpec spec =
                Items.builder(Material.DIAMOND_SWORD)
                        .component(DataComponentTypes.MAX_DAMAGE, 1000)
                        .remove(DataComponentTypes.MAX_DAMAGE)
                        .build();

        ItemStack stack = Items.render(spec);

        assertThat(spec.components()).isEmpty();
        assertThat(spec.removedComponents()).contains(DataComponentTypes.MAX_DAMAGE);
        assertThat(stack.hasData(DataComponentTypes.MAX_DAMAGE)).isFalse();
        assertThat(Items.read(stack).orElseThrow().removedComponents())
                .contains(DataComponentTypes.MAX_DAMAGE);
    }

    @Test
    void resetIsDelegatedToTheServerStack() {
        ItemSpec spec =
                Items.builder(Material.DIAMOND_SWORD)
                        .reset(DataComponentTypes.ATTRIBUTE_MODIFIERS)
                        .build();

        assertThat(spec.resetComponents()).contains(DataComponentTypes.ATTRIBUTE_MODIFIERS);
        // MockBukkit 4.134.0 does not implement ItemStack#resetData; real Paper does. The test
        // pins the delegation so the gap is visible when the test library catches up.
        assertThatThrownBy(() -> Items.render(spec))
                .isInstanceOf(UnimplementedOperationException.class);
    }

    @Test
    void amountRangeIsOneToNinetyNine() {
        assertThat(Items.builder(Material.STONE).amount(99).build().amount()).isEqualTo(99);
        assertThatThrownBy(() -> Items.builder(Material.STONE).amount(0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Items.builder(Material.STONE).amount(100))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void equalsAndHashCodeCoverEveryAttribute() {
        ItemSpec base = Items.builder(Material.DIAMOND_SWORD).build();
        List<ItemSpec> variants =
                List.of(
                        base.toBuilder().amount(2).build(),
                        base.toBuilder().name(Text.plain("name")).build(),
                        base.toBuilder().addLore(Text.plain("lore")).build(),
                        base.toBuilder().glint(true).build(),
                        base.toBuilder().enchant(Enchantment.SHARPNESS, 1).build(),
                        base.toBuilder().tooltipHidden(true).build(),
                        base.toBuilder()
                                .addHiddenComponent(DataComponentTypes.ATTRIBUTE_MODIFIERS)
                                .build(),
                        base.toBuilder().customModelData(3).build(),
                        base.toBuilder()
                                .customModelDataComponent(
                                        CustomModelData.customModelData().addFloat(1).build())
                                .build(),
                        base.toBuilder().component(DataComponentTypes.MAX_STACK_SIZE, 32).build(),
                        base.toBuilder()
                                .data(DataComponentTypes.ITEM_NAME, Component.text("raw"))
                                .build(),
                        base.toBuilder().remove(DataComponentTypes.LORE).build(),
                        base.toBuilder().reset(DataComponentTypes.ATTRIBUTE_MODIFIERS).build());

        for (ItemSpec variant : variants) {
            assertThat(variant).isNotEqualTo(base).isEqualTo(variant.toBuilder().build());
            assertThat(variant.toBuilder().build()).hasSameHashCodeAs(variant);
        }
        assertThat(base.equals(base)).isTrue();
        assertThat(base).isNotEqualTo(null).isNotEqualTo("other");
        assertThat(base.toString()).contains("material=DIAMOND_SWORD", "amount=1");
    }

    @Test
    void laterAssignmentOverridesAnEarlierRemoval() {
        ItemSpec spec =
                Items.builder(Material.DIAMOND_SWORD)
                        .remove(DataComponentTypes.ENCHANTMENTS)
                        .enchant(Enchantment.SHARPNESS, 2)
                        .build();

        assertThat(spec.removedComponents()).isEmpty();
        assertThat(spec.enchantments()).containsEntry(Enchantment.SHARPNESS, 2);
        assertThat(Items.render(spec).getData(DataComponentTypes.ENCHANTMENTS).enchantments())
                .containsEntry(Enchantment.SHARPNESS, 2);
    }

    @Test
    void removalClearsTheMatchingTypedField() {
        ItemSpec spec =
                Items.builder(Material.DIAMOND_SWORD)
                        .name(Text.plain("name"))
                        .addLore(Text.plain("lore"))
                        .enchant(Enchantment.SHARPNESS, 2)
                        .glint(true)
                        .tooltipHidden(true)
                        .customModelData(3)
                        .remove(DataComponentTypes.ENCHANTMENTS)
                        .remove(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE)
                        .remove(DataComponentTypes.TOOLTIP_DISPLAY)
                        .remove(DataComponentTypes.CUSTOM_MODEL_DATA)
                        .remove(DataComponentTypes.LORE)
                        .build();

        assertThat(spec.enchantments()).isEmpty();
        assertThat(spec.glint()).isEmpty();
        assertThat(spec.tooltipHidden()).isFalse();
        assertThat(spec.customModelData()).isEmpty();
        assertThat(spec.customModelDataComponent()).isEmpty();
        assertThat(spec.lore()).isEmpty();
        assertThat(spec.name()).isPresent();
        assertThat(spec.removedComponents())
                .contains(
                        DataComponentTypes.ENCHANTMENTS,
                        DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE,
                        DataComponentTypes.TOOLTIP_DISPLAY,
                        DataComponentTypes.CUSTOM_MODEL_DATA,
                        DataComponentTypes.LORE);
    }

    @Test
    void rawComponentsStillWinOverTypedComponents() {
        ItemSpec spec =
                Items.builder(Material.DIAMOND_SWORD)
                        .glint(false)
                        .data(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true)
                        .build();

        ItemStack stack = Items.render(spec);

        assertThat(stack.getData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE)).isTrue();
        assertThat(Items.read(stack).orElseThrow().glint()).contains(false);
    }

    @Test
    void snapshottedCollectionsAreImmutable() {
        ItemSpec spec =
                Items.builder(Material.DIAMOND_SWORD)
                        .enchant(Enchantment.SHARPNESS, 2)
                        .addHiddenComponent(DataComponentTypes.ATTRIBUTE_MODIFIERS)
                        .remove(DataComponentTypes.LORE)
                        .reset(DataComponentTypes.MAX_DAMAGE)
                        .build();

        assertThatThrownBy(() -> spec.enchantments().clear())
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> spec.hiddenComponents().clear())
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> spec.removedComponents().clear())
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> spec.resetComponents().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void componentAndControlledValuesStaySnapshotSafe() {
        ItemSpec spec =
                Items.builder(Material.STONE)
                        .component(DataComponentTypes.ITEM_MODEL, Key.key("demo:block"))
                        .flag(DataComponentTypes.UNBREAKABLE)
                        .build();

        ItemSpec read = Items.read(Items.render(spec)).orElseThrow();

        assertThat(read.components()).containsKey(DataComponentTypes.ITEM_MODEL);
        assertThat(read.flags()).contains(DataComponentTypes.UNBREAKABLE);
        assertThat(read.rawComponents()).isEmpty();
    }

    // AUD-ITEM-06: every setter is a last write for its component, even the clearing value forms.
    @Test
    void emptyAndNullSettersClearAnEarlierRemovalOrReset() {
        assertThat(
                        Items.builder(Material.DIAMOND_SWORD)
                                .remove(DataComponentTypes.ENCHANTMENTS)
                                .enchantments(Map.of())
                                .build()
                                .removedComponents())
                .isEmpty();
        assertThat(
                        Items.builder(Material.DIAMOND_SWORD)
                                .reset(DataComponentTypes.ENCHANTMENTS)
                                .enchantments(Map.of())
                                .build()
                                .resetComponents())
                .isEmpty();
        assertThat(
                        Items.builder(Material.DIAMOND_SWORD)
                                .remove(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE)
                                .glint(null)
                                .build()
                                .removedComponents())
                .isEmpty();
        assertThat(
                        Items.builder(Material.DIAMOND_SWORD)
                                .remove(DataComponentTypes.TOOLTIP_DISPLAY)
                                .tooltipHidden(false)
                                .build()
                                .removedComponents())
                .isEmpty();
        assertThat(
                        Items.builder(Material.DIAMOND_SWORD)
                                .remove(DataComponentTypes.TOOLTIP_DISPLAY)
                                .hiddenComponents(List.of())
                                .build()
                                .removedComponents())
                .isEmpty();
        assertThat(
                        Items.builder(Material.DIAMOND_SWORD)
                                .remove(DataComponentTypes.CUSTOM_MODEL_DATA)
                                .customModelData(null)
                                .build()
                                .removedComponents())
                .isEmpty();
        assertThat(
                        Items.builder(Material.DIAMOND_SWORD)
                                .remove(DataComponentTypes.CUSTOM_MODEL_DATA)
                                .customModelDataComponent(null)
                                .build()
                                .removedComponents())
                .isEmpty();
    }

    // AUD-ITEM-05: glow() reports the effective glint override the rendered stack receives, so a
    // later controlled/raw component cannot contradict the getter.
    @Test
    void glowReportsTheEffectiveOverrideAcrossRenderStages() {
        ItemSpec rawWins =
                Items.builder(Material.DIAMOND_SWORD)
                        .glint(false)
                        .data(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true)
                        .build();
        assertThat(Items.render(rawWins).getData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE))
                .isTrue();
        assertThat(rawWins.glow()).isTrue();
        assertThat(rawWins.glint()).contains(true);

        ItemSpec controlledWins =
                Items.builder(Material.DIAMOND_SWORD)
                        .glow()
                        .component(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, false)
                        .build();
        assertThat(
                        Items.render(controlledWins)
                                .getData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE))
                .isFalse();
        assertThat(controlledWins.glow()).isFalse();
        assertThat(controlledWins.glint()).contains(false);
    }

    // AUD-ITEM-05: controlled overrides are snapshotted, so a read-back spec keeps the effective
    // state; raw overrides are runtime-only and intentionally lost (documented).
    @Test
    void readBackKeepsControlledGlintButLosesTheRawOverride() {
        ItemSpec controlled =
                Items.builder(Material.DIAMOND_SWORD)
                        .glow()
                        .component(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, false)
                        .build();
        ItemSpec controlledRead = Items.read(Items.render(controlled)).orElseThrow();
        assertThat(controlledRead.glow()).isFalse();
        assertThat(controlledRead).isEqualTo(controlled);

        ItemSpec raw =
                Items.builder(Material.DIAMOND_SWORD)
                        .glint(false)
                        .data(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true)
                        .build();
        ItemStack stack = Items.render(raw);
        ItemSpec rawRead = Items.read(stack).orElseThrow();
        assertThat(rawRead.rawComponents()).isEmpty();
        assertThat(rawRead.glow()).isFalse();
        // A remove/reset record always wins over a stale typed value.
        ItemSpec removed =
                Items.builder(Material.DIAMOND_SWORD)
                        .glow()
                        .remove(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE)
                        .build();
        assertThat(removed.glow()).isFalse();
        assertThat(removed.glint()).isEmpty();
    }

    @Test
    void airAndLegacyMaterialsAreRejectedByTheBuilder() {
        assertThatThrownBy(() -> Items.builder(Material.AIR))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("AIR");
        assertThatThrownBy(() -> Items.builder(Material.CAVE_AIR))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Items.builder(Material.LEGACY_STONE))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
