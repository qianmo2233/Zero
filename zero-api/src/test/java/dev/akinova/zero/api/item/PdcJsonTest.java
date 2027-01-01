package dev.akinova.zero.api.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataAdapterContext;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

class PdcJsonTest {

    private static final PersistentDataType<String, StringBuilder> TEXT_BUILDER =
            new PersistentDataType<>() {
                @Override
                public Class<String> getPrimitiveType() {
                    return String.class;
                }

                @Override
                public Class<StringBuilder> getComplexType() {
                    return StringBuilder.class;
                }

                @Override
                public String toPrimitive(
                        StringBuilder complex, PersistentDataAdapterContext context) {
                    return complex.toString();
                }

                @Override
                public StringBuilder fromPrimitive(
                        String primitive, PersistentDataAdapterContext context) {
                    return new StringBuilder(primitive);
                }
            };

    private Plugin plugin;
    private Plugin other;
    private String namespace;
    private String otherNamespace;

    @BeforeEach
    void setUp() {
        MockBukkit.mock();
        plugin = MockBukkit.createMockPlugin("PdcJsonDemo");
        other = MockBukkit.createMockPlugin("PdcJsonOther");
        namespace = plugin.namespace();
        otherNamespace = other.namespace();
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    private <P, T> Pdc.Key<T> key(String name, PersistentDataType<P, T> type) {
        return Pdc.Key.of(plugin, name, type);
    }

    private String encode(Pdc data) {
        return Pdc.Json.encode(plugin, data.view());
    }

    private static PersistentDataContainer newContainer(ItemStack stack) {
        return stack.getItemMeta()
                .getPersistentDataContainer()
                .getAdapterContext()
                .newPersistentDataContainer();
    }

    @Test
    void encodesPluginEntriesDeterministicallyAndExcludesForeignNamespaces() {
        Pdc.Key<Integer> level = key("level", PersistentDataType.INTEGER);
        Pdc.Key<String> name = key("name", PersistentDataType.STRING);
        Pdc.Key<String> foreign = Pdc.Key.of(other, "name", PersistentDataType.STRING);
        ItemStack stack = new ItemStack(Material.STONE);
        Pdc data = Pdc.of(stack);
        data.set(name, "Ada");
        data.set(level, 7);
        data.set(foreign, "skip");

        String encoded = encode(data);

        assertThat(encoded)
                .isEqualTo(
                        "{\"version\":1,\"entries\":{"
                                + "\""
                                + namespace
                                + ":level\":{\"type\":\"integer\",\"value\":7},"
                                + "\""
                                + namespace
                                + ":name\":{\"type\":\"string\",\"value\":\"Ada\"}}}");
        assertThat(encoded).doesNotContain(otherNamespace + ":name");
        assertThat(encode(data)).isEqualTo(encoded);
    }

    @Test
    void roundTripsEverySupportedStorageTypeAndNestedContainers() {
        ItemStack source = new ItemStack(Material.STONE);
        Pdc data = Pdc.of(source);
        Pdc.Key<Byte> byteKey = key("byte", PersistentDataType.BYTE);
        Pdc.Key<Short> shortKey = key("short", PersistentDataType.SHORT);
        Pdc.Key<Integer> integerKey = key("integer", PersistentDataType.INTEGER);
        Pdc.Key<Long> longKey = key("long", PersistentDataType.LONG);
        Pdc.Key<Float> floatKey = key("float", PersistentDataType.FLOAT);
        Pdc.Key<Double> doubleKey = key("double", PersistentDataType.DOUBLE);
        Pdc.Key<String> stringKey = key("string", PersistentDataType.STRING);
        Pdc.Key<Boolean> booleanKey = key("boolean", PersistentDataType.BOOLEAN);
        Pdc.Key<byte[]> byteArrayKey = key("bytes", PersistentDataType.BYTE_ARRAY);
        Pdc.Key<int[]> intArrayKey = key("ints", PersistentDataType.INTEGER_ARRAY);
        Pdc.Key<long[]> longArrayKey = key("longs", PersistentDataType.LONG_ARRAY);
        Pdc.Key<StringBuilder> customKey = key("custom", TEXT_BUILDER);
        Pdc.Key<PersistentDataContainer> containerKey =
                key("container", PersistentDataType.TAG_CONTAINER);
        long precise = 9_007_199_254_740_993L;

        data.set(byteKey, (byte) -128);
        data.set(shortKey, (short) -32_768);
        data.set(integerKey, Integer.MIN_VALUE);
        data.set(longKey, precise);
        data.set(floatKey, 1.5F);
        data.set(doubleKey, -2.25D);
        data.set(stringKey, "Ada");
        data.set(booleanKey, true);
        data.set(byteArrayKey, new byte[] {1, -2, 127});
        data.set(intArrayKey, new int[] {Integer.MIN_VALUE, 0, Integer.MAX_VALUE});
        data.set(longArrayKey, new long[] {Long.MIN_VALUE, precise, Long.MAX_VALUE});
        data.set(customKey, new StringBuilder("custom"));
        PersistentDataContainer nested = newContainer(source);
        nested.set(new NamespacedKey(plugin, "level"), PersistentDataType.INTEGER, 7);
        nested.set(new NamespacedKey(plugin, "label"), PersistentDataType.STRING, "inner");
        nested.set(new NamespacedKey(other, "hidden"), PersistentDataType.STRING, "skip");
        data.set(containerKey, nested);

        String encoded = encode(data);
        ItemStack target = new ItemStack(Material.STONE);
        Pdc targetData = Pdc.of(target);
        Pdc.Json.decode(plugin, encoded, targetData);

        assertThat(targetData.get(byteKey)).contains((byte) -128);
        assertThat(targetData.get(shortKey)).contains((short) -32_768);
        assertThat(targetData.get(integerKey)).contains(Integer.MIN_VALUE);
        assertThat(targetData.get(longKey)).contains(precise);
        assertThat(targetData.get(floatKey)).contains(1.5F);
        assertThat(targetData.get(doubleKey)).contains(-2.25D);
        assertThat(targetData.get(stringKey)).contains("Ada");
        assertThat(targetData.get(booleanKey)).contains(true);
        assertThat(targetData.get(byteArrayKey).orElseThrow())
                .containsExactly((byte) 1, (byte) -2, (byte) 127);
        assertThat(targetData.get(intArrayKey).orElseThrow())
                .containsExactly(Integer.MIN_VALUE, 0, Integer.MAX_VALUE);
        assertThat(targetData.get(longArrayKey).orElseThrow())
                .containsExactly(Long.MIN_VALUE, precise, Long.MAX_VALUE);
        assertThat(targetData.get(customKey).orElseThrow().toString()).isEqualTo("custom");

        PersistentDataContainer decodedContainer = targetData.get(containerKey).orElseThrow();
        assertThat(
                        decodedContainer.get(
                                new NamespacedKey(plugin, "level"), PersistentDataType.INTEGER))
                .isEqualTo(7);
        assertThat(
                        decodedContainer.get(
                                new NamespacedKey(plugin, "label"), PersistentDataType.STRING))
                .isEqualTo("inner");
        assertThat(decodedContainer.has(new NamespacedKey(other, "hidden"))).isFalse();
        assertThat(encoded)
                .contains("\"type\":\"byte\",\"value\":1")
                .contains("\"type\":\"long\",\"value\":" + precise)
                .contains("\"type\":\"byte_array\"")
                .contains("\"type\":\"long_array\"");
    }

    @Test
    void booleanStorageRoundTripsThroughABooleanTypedKey() {
        ItemStack stack = new ItemStack(Material.STONE);
        Pdc.Key<Boolean> flag = key("flag", PersistentDataType.BOOLEAN);
        Pdc.Key<Byte> rawByte = key("flag", PersistentDataType.BYTE);
        Pdc data = Pdc.of(stack);
        data.set(flag, true);

        String encoded = encode(data);
        assertThat(encoded).contains("\"type\":\"byte\",\"value\":1");

        ItemStack target = new ItemStack(Material.STONE);
        Pdc targetData = Pdc.of(target);
        Pdc.Json.decode(plugin, encoded, targetData);
        assertThat(targetData.get(flag)).contains(true);
        assertThat(targetData.get(rawByte)).contains((byte) 1);
    }

    @Test
    void decodeReplacesOwnKeysAndPreservesOtherNamespaces() {
        Pdc.Key<String> name = key("name", PersistentDataType.STRING);
        Pdc.Key<String> stale = key("stale", PersistentDataType.STRING);
        Pdc.Key<String> foreign = Pdc.Key.of(other, "keep", PersistentDataType.STRING);
        ItemStack source = new ItemStack(Material.STONE);
        Pdc sourceData = Pdc.of(source);
        sourceData.set(name, "Ada");

        ItemStack target = new ItemStack(Material.STONE);
        Pdc targetData = Pdc.of(target);
        targetData.set(stale, "old");
        targetData.set(foreign, "keep");
        Pdc.Json.decode(plugin, encode(sourceData), targetData);

        assertThat(targetData.get(name)).contains("Ada");
        assertThat(targetData.get(stale)).isEmpty();
        assertThat(targetData.get(foreign)).contains("keep");

        Pdc.Json.decode(plugin, "{\"version\":1,\"entries\":{}}", targetData);
        assertThat(targetData.get(name)).isEmpty();
        assertThat(targetData.get(foreign)).contains("keep");
    }

    @Test
    void invalidDocumentsAreRejectedBeforeTheTargetChanges() {
        Pdc.Key<Integer> level = key("level", PersistentDataType.INTEGER);
        Pdc.Key<String> foreign = Pdc.Key.of(other, "keep", PersistentDataType.STRING);
        ItemStack target = new ItemStack(Material.STONE);
        Pdc targetData = Pdc.of(target);
        targetData.set(level, 5);
        targetData.set(foreign, "keep");
        String prefix = "{\"version\":1,\"entries\":{\"" + namespace + ":x\":";
        String foreignEntry =
                "{\"version\":1,\"entries\":{\""
                        + otherNamespace
                        + ":x\":{\"type\":\"string\",\"value\":\"x\"}}}";
        List<String> invalid =
                List.of(
                        "{",
                        "[]",
                        "{\"version\":2,\"entries\":{}}",
                        "{\"version\":\"1\",\"entries\":{}}",
                        "{\"version\":1}",
                        "{\"version\":1,\"entries\":[]}",
                        prefix + "{\"type\":\"unknown\",\"value\":1}}}",
                        prefix + "{\"type\":\"integer\",\"value\":1.5}}}",
                        prefix + "{\"type\":\"integer\",\"value\":\"1\"}}}",
                        prefix + "{\"type\":\"byte\",\"value\":128}}}",
                        prefix + "{\"type\":\"short\",\"value\":40000}}}",
                        prefix + "{\"type\":\"integer\",\"value\":3000000000}}}",
                        prefix + "{\"type\":\"long\",\"value\":1.5}}}",
                        prefix + "{\"type\":\"float\",\"value\":1e999}}}",
                        prefix + "{\"type\":\"string\"}}}",
                        prefix + "{\"type\":\"string\",\"value\":null}}}",
                        prefix + "{\"type\":\"byte_array\",\"value\":[1,128]}}}",
                        prefix + "{\"type\":\"long_array\",\"value\":[9223372036854775808]}}}",
                        "{\"version\":1,\"entries\":{\"x\":{\"type\":\"string\",\"value\":\"x\"}}}",
                        foreignEntry,
                        "{\"version\":1,\"entries\":{\""
                                + namespace
                                + ":x\":{\"type\":\"string\",\"value\":\"x\"},"
                                + "\""
                                + namespace
                                + ":x\":{\"type\":\"string\",\"value\":\"y\"}}}");
        for (String json : invalid) {
            assertThatThrownBy(() -> Pdc.Json.decode(plugin, json, targetData))
                    .as("invalid document %s", json)
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(targetData.get(level)).contains(5);
        assertThat(targetData.get(foreign)).contains("keep");
    }

    @Test
    void documentAndContainerLimitsAreEnforced() {
        Pdc.Key<String> huge = key("huge", PersistentDataType.STRING);
        ItemStack oversizedStack = new ItemStack(Material.STONE);
        Pdc oversizedData = Pdc.of(oversizedStack);
        oversizedData.set(huge, "x".repeat(Json.MAX_INPUT_LENGTH));
        assertThatThrownBy(() -> encode(oversizedData))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("exceeds");

        String oversizedJson =
                "{\"version\":1,\"entries\":{\""
                        + namespace
                        + ":x\":{\"type\":\"string\",\"value\":\""
                        + "x".repeat(Json.MAX_INPUT_LENGTH)
                        + "\"}}}";
        ItemStack target = new ItemStack(Material.STONE);
        assertThatThrownBy(() -> Pdc.Json.decode(plugin, oversizedJson, Pdc.of(target)))
                .isInstanceOf(IllegalArgumentException.class);

        ItemStack deepStack = new ItemStack(Material.STONE);
        PersistentDataContainer current = newContainer(deepStack);
        for (int level = 0; level < 32; level++) {
            PersistentDataContainer parent = newContainer(deepStack);
            parent.set(
                    new NamespacedKey(plugin, "child"), PersistentDataType.TAG_CONTAINER, current);
            current = parent;
        }
        Pdc deepData = Pdc.of(deepStack);
        deepData.set(key("root", PersistentDataType.TAG_CONTAINER), current);
        assertThatThrownBy(() -> encode(deepData))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nesting");
    }

    @Test
    void unsupportedListStorageIsRejectedByName() {
        ItemStack stack = new ItemStack(Material.STONE);
        var meta = stack.getItemMeta();
        meta.getPersistentDataContainer()
                .set(
                        new NamespacedKey(plugin, "list"),
                        PersistentDataType.LIST.strings(),
                        List.of("a", "b"));
        stack.setItemMeta(meta);

        assertThatThrownBy(() -> encode(Pdc.of(stack)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(namespace + ":list");
    }

    @Test
    void nullArgumentsAndMissingContainersAreRejected() {
        ItemStack stack = new ItemStack(Material.STONE);
        Pdc data = Pdc.of(stack);
        assertThatThrownBy(() -> Pdc.Json.encode(null, data.view()))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Pdc.Json.encode(plugin, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Pdc.Json.decode(plugin, null, data))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Pdc.Json.decode(plugin, "{\"version\":1,\"entries\":{}}", null))
                .isInstanceOf(NullPointerException.class);

        ItemStack air = new ItemStack(Material.AIR);
        assertThatThrownBy(
                        () ->
                                Pdc.Json.decode(
                                        plugin, "{\"version\":1,\"entries\":{}}", Pdc.of(air)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("metadata");
    }
}
