package dev.akinova.zero.api.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.akinova.zero.kernel.text.Text;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.CustomModelData;
import java.util.Map;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

class ItemJsonSnapshotTest {

    private static final String LEGACY =
            "{\"material\":\"DIAMOND_SWORD\",\"amount\":1,\"glow\":true}";

    @BeforeEach
    void setUp() {
        MockBukkit.mock();
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    void legacySnapshotsReadTheGlowFlag() {
        ItemSpec spec = ItemJson.read(LEGACY);

        assertThat(spec.glow()).isTrue();
        assertThat(spec.glint()).contains(true);
        assertThat(spec.material()).isEqualTo(Material.DIAMOND_SWORD);
    }

    @Test
    void snapshotsRoundTripEveryTypedField() {
        ItemSpec spec =
                Items.builder(Material.DIAMOND_SWORD)
                        .amount(2)
                        .name(Text.parsed("<red>Blade"))
                        .addLore(Text.plain("line"))
                        .glint(false)
                        .enchant(Enchantment.SHARPNESS, 4)
                        .tooltipHidden(true)
                        .addHiddenComponent(DataComponentTypes.ATTRIBUTE_MODIFIERS)
                        .customModelDataComponent(
                                CustomModelData.customModelData()
                                        .addFloat(1.5F)
                                        .addFlag(true)
                                        .addString("model")
                                        .build())
                        .remove(DataComponentTypes.LORE)
                        .reset(DataComponentTypes.MAX_DAMAGE)
                        .marker("demo:blade")
                        .build();

        ItemSpec read = ItemJson.read(ItemJson.write(spec));

        assertThat(read).isEqualTo(spec);
        assertThat(read.glint()).contains(false);
        assertThat(read.enchantments()).containsEntry(Enchantment.SHARPNESS, 4);
        assertThat(read.customModelData()).isEmpty();
        assertThat(read.customModelDataComponent()).isPresent();
        assertThat(read.removedComponents()).contains(DataComponentTypes.LORE);
        assertThat(read.resetComponents()).contains(DataComponentTypes.MAX_DAMAGE);
    }

    @Test
    void legacyCustomModelDataRoundTrips() {
        ItemSpec spec = Items.builder(Material.DIAMOND_SWORD).customModelData(7).build();

        ItemSpec read = ItemJson.read(ItemJson.write(spec));

        assertThat(read.customModelData()).hasValue(7);
        assertThat(read.customModelDataComponent()).isEmpty();
        assertThat(read).isEqualTo(spec);
    }

    @Test
    void rawComponentsStayOutOfTheSnapshot() {
        ItemSpec spec =
                Items.builder(Material.STONE)
                        .data(DataComponentTypes.ITEM_NAME, Component.text("raw"))
                        .build();

        ItemSpec read = ItemJson.read(ItemJson.write(spec));

        assertThat(read.rawComponents()).isEmpty();
        assertThat(spec.rawComponents()).containsKey(DataComponentTypes.ITEM_NAME);
    }

    @Test
    void unknownRegistryKeysAreSkipped() {
        ItemSpec spec =
                ItemJson.read(
                        "{\"material\":\"STONE\",\"enchantments\":{\"demo:missing\":3},"
                                + "\"tooltip\":{\"hidden\":[\"demo:missing\"]},"
                                + "\"removed\":[\"demo:missing\"],\"reset\":[\"demo:missing\"]}");

        assertThat(spec.enchantments()).isEmpty();
        assertThat(spec.hiddenComponents()).isEmpty();
        assertThat(spec.removedComponents()).isEmpty();
        assertThat(spec.resetComponents()).isEmpty();
    }

    @Test
    void malformedKnownFieldsAreRejected() {
        assertThatThrownBy(
                        () ->
                                ItemJson.read(
                                        "{\"material\":\"STONE\","
                                                + "\"enchantments\":{\"minecraft:sharpness\":\"3\"}}"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () ->
                                ItemJson.read(
                                        "{\"material\":\"STONE\",\"tooltip\":{\"hidden\":[1]}}"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () ->
                                ItemJson.read(
                                        "{\"material\":\"STONE\",\"customModelDataComponent\":"
                                                + "{\"flags\":[\"yes\"]}}"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void writtenSnapshotsKeepTheLegacyGlowFlagForOlderReaders() {
        String json = ItemJson.write(Items.builder(Material.STONE).glint(true).build());

        assertThat(json).contains("\"glint\":true").contains("\"glow\":true");
    }

    @Test
    void writingTheSameSpecTwiceIsDeterministic() {
        ItemSpec spec =
                Items.builder(Material.STONE)
                        .enchant(Enchantment.SHARPNESS, 2)
                        .enchant(Enchantment.UNBREAKING, 1)
                        .build();

        assertThat(ItemJson.write(spec)).isEqualTo(ItemJson.write(spec.toBuilder().build()));
    }

    @Test
    void legacyControlledComponentsStillRead() {
        ItemSpec spec =
                ItemJson.read(
                        "{\"material\":\"STONE\",\"components\":"
                                + "{\"minecraft:item_model\":\"demo:block\"},"
                                + "\"flags\":[\"minecraft:unbreakable\"]}");

        assertThat(spec.components())
                .containsEntry(
                        DataComponentTypes.ITEM_MODEL,
                        net.kyori.adventure.key.Key.key("demo:block"));
        assertThat(spec.flags()).contains(DataComponentTypes.UNBREAKABLE);
    }

    @Test
    void enchantmentMapOrderSurvivesASnapshot() {
        ItemSpec spec =
                Items.builder(Material.STONE)
                        .enchantments(
                                new java.util.LinkedHashMap<>(Map.of(Enchantment.SHARPNESS, 2)))
                        .build();

        assertThat(ItemJson.read(ItemJson.write(spec)).enchantments())
                .containsEntry(Enchantment.SHARPNESS, 2);
    }
}
