package dev.akinova.zero.api.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.akinova.zero.kernel.text.Arg;
import dev.akinova.zero.kernel.text.Text;
import java.util.List;
import java.util.Optional;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

/**
 * Negative matrix for the JSON snapshot reader: wrong-typed known fields, fractional numbers,
 * invalid registry keys, excessive nesting/size and version drift are all rejected as a whole
 * snapshot (AUD-ITEM-01/02/03, AUD-LEAD-03, GAP-3).
 */
class ItemSnapshotValidationTest {

    private static final NamespacedKey SPEC_KEY =
            java.util.Objects.requireNonNull(NamespacedKey.fromString("zero:item_spec"));

    @BeforeEach
    void setUp() {
        MockBukkit.mock();
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    void wrongTypedKnownFieldsAreRejectedAsBadSnapshots() {
        List<String> corrupt =
                List.of(
                        "{\"material\":\"STONE\",\"amount\":\"5\"}",
                        "{\"material\":\"STONE\",\"amount\":1.9}",
                        "{\"material\":\"STONE\",\"amount\":1e30}",
                        "{\"material\":\"STONE\",\"enchantments\":[\"minecraft:sharpness\"]}",
                        "{\"material\":\"STONE\",\"glint\":\"true\"}",
                        "{\"material\":\"STONE\",\"glow\":\"true\"}",
                        "{\"material\":\"STONE\",\"tooltip\":[]}",
                        "{\"material\":\"STONE\",\"tooltip\":{\"hide\":\"true\"}}",
                        "{\"material\":\"STONE\",\"tooltip\":{\"hidden\":[1]}}",
                        "{\"material\":\"STONE\",\"components\":[]}",
                        "{\"material\":\"STONE\",\"components\":{\"minecraft:max_stack_size\":\"x\"}}",
                        "{\"material\":\"STONE\",\"components\":"
                                + "{\"minecraft:enchantment_glint_override\":\"true\"}}",
                        "{\"material\":\"STONE\",\"lore\":\"not-a-list\"}",
                        "{\"material\":\"STONE\",\"lore\":[\"not-a-text\"]}",
                        "{\"material\":\"STONE\",\"name\":{\"value\":5}}",
                        "{\"material\":\"STONE\",\"marker\":5}",
                        "{\"material\":\"STONE\",\"flags\":\"minecraft:unbreakable\"}",
                        "{\"material\":\"STONE\",\"flags\":[1]}",
                        "{\"material\":\"STONE\",\"removed\":[1]}",
                        "{\"material\":\"STONE\",\"reset\":[null]}",
                        "{\"material\":\"STONE\",\"version\":\"1\"}",
                        "{\"material\":\"STONE\",\"version\":2}",
                        "{\"material\":\"STONE\",\"customModelData\":1.5}",
                        "{\"material\":\"STONE\",\"customModelDataComponent\":"
                                + "{\"floats\":[1e999]}}",
                        "{\"material\":\"STONE\",\"customModelDataComponent\":"
                                + "{\"colors\":[1.5]}}",
                        "{\"material\":\"STONE\",\"enchantments\":"
                                + "{\"minecraft:sharpness\":2.5}}");
        for (String json : corrupt) {
            assertThat(Items.read(stackWithSnapshot(json)))
                    .as("corrupt snapshot %s", json)
                    .isEmpty();
            assertThatThrownBy(() -> ItemJson.read(json))
                    .as("direct read of %s", json)
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void malformedStructuralValuesAreRejected() {
        List<String> bad =
                List.of(
                        "",
                        "not json",
                        "[]",
                        "{}",
                        "{\"material\":\"NOT_A_MATERIAL\"}",
                        "{\"material\":\"AIR\"}",
                        "{\"material\":\"STONE\",\"amount\":0}",
                        "{\"material\":\"STONE\",\"amount\":100}",
                        "{\"material\":\"STONE\",\"enchantments\":"
                                + "{\"minecraft:sharpness\":\"3\"}}",
                        "{\"material\":\"STONE\",\"enchantments\":"
                                + "{\"minecraft:sharpness\":0}}",
                        "{\"material\":\"STONE\",\"customModelData\":-1}",
                        "{\"material\":\"STONE\",\"customModelDataComponent\":"
                                + "{\"flags\":[\"yes\"]}}",
                        "{\"material\":\"STONE\",\"name\":{\"value\":5}}",
                        "{\"material\":\"STONE\",\"name\":{\"key\":\"demo:name\","
                                + "\"value\":\"both\"}}");
        for (String json : bad) {
            assertThat(Items.read(stackWithSnapshot(json)))
                    .as("malformed snapshot %s", json)
                    .isEmpty();
        }
    }

    @Test
    void invalidRegistryKeysDoNotLeakInvalidKeyException() {
        List<String> corrupt =
                List.of(
                        "{\"material\":\"STONE\",\"components\":"
                                + "{\"minecraft:item_model\":\"not a valid key\"}}",
                        "{\"material\":\"STONE\",\"components\":"
                                + "{\"minecraft:tooltip_style\":\"not a valid key\"}}");
        for (String json : corrupt) {
            assertThat(Items.read(stackWithSnapshot(json))).isEmpty();
        }
    }

    @Test
    void deeplyNestedAndOversizedSnapshotsAreRejected() {
        String nestedArrays = "[".repeat(5_000) + "]".repeat(5_000);
        assertThat(Items.read(stackWithSnapshot(nestedArrays))).isEmpty();

        StringBuilder deepObject = new StringBuilder("{\"material\":\"STONE\",\"x\":");
        deepObject.append("[".repeat(Json.MAX_DEPTH + 10));
        deepObject.append("]".repeat(Json.MAX_DEPTH + 10));
        deepObject.append('}');
        assertThat(Items.read(stackWithSnapshot(deepObject.toString()))).isEmpty();

        String oversized =
                "{\"material\":\"STONE\",\"name\":{\"value\":\""
                        + "x".repeat(Json.MAX_INPUT_LENGTH)
                        + "\"}}";
        assertThat(Items.read(stackWithSnapshot(oversized))).isEmpty();
    }

    @Test
    void versionFieldIsValidatedButOptional() {
        ItemSpec legacy = ItemJson.read("{\"material\":\"STONE\"}");
        assertThat(legacy.material()).isEqualTo(Material.STONE);

        ItemSpec current = ItemJson.read("{\"version\":1,\"material\":\"STONE\"}");
        assertThat(current.material()).isEqualTo(Material.STONE);

        assertThatThrownBy(() -> ItemJson.read("{\"version\":2,\"material\":\"STONE\"}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("version");
    }

    @Test
    void writtenSnapshotsCarryTheVersionAndRoundTrip() {
        ItemSpec spec =
                Items.builder(Material.DIAMOND_SWORD)
                        .name(Text.parsed("<red>Blade"))
                        .glow()
                        .build();
        String json = ItemJson.write(spec);
        assertThat(json).contains("\"version\":1");
        assertThat(ItemJson.read(json)).isEqualTo(spec);
    }

    @Test
    void unknownFieldsAndRegistryKeysStayForwardCompatible() {
        ItemSpec spec =
                ItemJson.read(
                        "{\"version\":1,\"material\":\"STONE\",\"futureField\":{\"a\":1},"
                                + "\"enchantments\":{\"demo:missing\":3},"
                                + "\"tooltip\":{\"hidden\":[\"demo:missing\"]},"
                                + "\"components\":{\"demo:missing\":{\"x\":1}},"
                                + "\"flags\":[\"demo:missing\"],"
                                + "\"removed\":[\"demo:missing\"],"
                                + "\"reset\":[\"demo:missing\"]}");

        assertThat(spec.enchantments()).isEmpty();
        assertThat(spec.hiddenComponents()).isEmpty();
        assertThat(spec.components()).isEmpty();
        assertThat(spec.flags()).isEmpty();
        assertThat(spec.removedComponents()).isEmpty();
        assertThat(spec.resetComponents()).isEmpty();
    }

    @Test
    void airStackDoesNotCarryASnapshotAndReadsEmpty() {
        assertThat(Items.read(new ItemStack(Material.AIR))).isEmpty();
        assertThat(Items.read(new ItemStack(Material.AIR), ItemMarker.defaultMarker())).isEmpty();
    }

    @Test
    void textArgumentsWithDottedNamesAreRejectedInSnapshots() {
        // AUD-TEXT-01: dotted names cannot be rendered by MiniMessage, so a snapshot carrying one
        // is
        // a bad snapshot rather than an exception later during rendering.
        String json =
                "{\"material\":\"STONE\",\"name\":{\"value\":\"<user.name>\",\"parsed\":true,"
                        + "\"args\":[{\"name\":\"user.name\",\"value\":\"Alice\"}]}}";
        assertThat(Items.read(stackWithSnapshot(json))).isEmpty();
        assertThatThrownBy(() -> ItemJson.read(json)).isInstanceOf(IllegalArgumentException.class);
        // Lower-case snake_case names stay valid.
        ItemSpec spec =
                ItemJson.read(
                        "{\"material\":\"STONE\",\"name\":{\"value\":\"<user_name>\","
                                + "\"parsed\":true,\"args\":[{\"name\":\"user_name\","
                                + "\"value\":\"Alice\"}]}}");
        assertThat(spec.name().orElseThrow().arguments())
                .containsExactly(Arg.string("user_name", "Alice"));
    }

    @Test
    void jsonParserRejectsNonFiniteNumbersOnWrite() {
        assertThatThrownBy(() -> Json.write(Float.NaN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Json.write(Double.POSITIVE_INFINITY))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(Json.write(0.5F)).isEqualTo("0.5");
        assertThat(Json.write(List.of(1, -2))).isEqualTo("[1,-2]");
    }

    @Test
    void readIsStableForAValidRenderedStack() {
        ItemSpec spec =
                Items.builder(Material.DIAMOND_SWORD)
                        .name(Text.plain("Blade"))
                        .enchant(org.bukkit.enchantments.Enchantment.SHARPNESS, 3)
                        .build();
        ItemStack stack = Items.render(spec);
        Optional<ItemSpec> read = Items.read(stack);
        assertThat(read).contains(spec);
        assertThat(read.orElseThrow().removedComponents()).isEmpty();
        assertThat(read.orElseThrow().components()).isEmpty();
        assertThat(read.orElseThrow().flags()).isEmpty();
    }

    private static ItemStack stackWithSnapshot(String json) {
        ItemStack stack = new ItemStack(Material.STONE);
        ItemMeta meta = stack.getItemMeta();
        meta.getPersistentDataContainer().set(SPEC_KEY, PersistentDataType.STRING, json);
        stack.setItemMeta(meta);
        return stack;
    }
}
