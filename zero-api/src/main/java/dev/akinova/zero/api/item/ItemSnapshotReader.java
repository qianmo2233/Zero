package dev.akinova.zero.api.item;

import dev.akinova.zero.kernel.text.Arg;
import dev.akinova.zero.kernel.text.MessageKey;
import dev.akinova.zero.kernel.text.Text;
import io.papermc.paper.datacomponent.DataComponentType;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.CustomModelData;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.kyori.adventure.key.Key;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;

/**
 * Strict, version-aware reader for the item snapshot JSON. Every known field is validated against
 * its expected JSON type up front, so a snapshot that was produced by a schema drift, a hand edit
 * or another plugin is rejected as a whole instead of being silently rendered with dropped data.
 *
 * <p>Unknown top-level keys, unknown registry keys and unknown component keys stay tolerated so
 * newer snapshots remain forward compatible; wrong-typed <em>known</em> fields are not.
 */
final class ItemSnapshotReader {

    private ItemSnapshotReader() {}

    static ItemSpec read(String json) {
        Object parsed = Json.parse(json);
        if (!(parsed instanceof Map<?, ?> raw)) {
            throw new IllegalArgumentException("item snapshot must be an object");
        }
        validateVersion(raw);
        String materialName = requiredString(raw, "material");
        Material material = Material.matchMaterial(materialName);
        if (material == null) {
            throw new IllegalArgumentException("unknown material: " + materialName);
        }
        ItemSpec.Builder builder = ItemSpec.builder(material);
        if (raw.containsKey("amount")) {
            builder.amount(integer(raw.get("amount"), "amount"));
        }
        if (raw.containsKey("name")) {
            builder.name(readText(requireMap(raw.get("name"), "name")));
        }
        if (raw.containsKey("lore")) {
            List<Text> lines = new ArrayList<>();
            for (Object line : requireList(raw.get("lore"), "lore")) {
                lines.add(readText(requireMap(line, "lore entry")));
            }
            builder.lore(lines);
        }
        if (raw.containsKey("glint")) {
            builder.glint(requireBoolean(raw.get("glint"), "glint"));
        } else if (raw.containsKey("glow")) {
            // Legacy snapshots only know the boolean glow flag; glint wins when both are present.
            if (requireBoolean(raw.get("glow"), "glow")) {
                builder.glint(true);
            }
        }
        if (raw.containsKey("customModelData")) {
            builder.customModelData(integer(raw.get("customModelData"), "customModelData"));
        }
        if (raw.containsKey("customModelDataComponent")) {
            builder.customModelDataComponent(
                    readCustomModelData(
                            requireMap(
                                    raw.get("customModelDataComponent"),
                                    "customModelDataComponent")));
        }
        if (raw.containsKey("enchantments")) {
            readEnchantments(builder, requireMap(raw.get("enchantments"), "enchantments"));
        }
        if (raw.containsKey("tooltip")) {
            readTooltip(builder, requireMap(raw.get("tooltip"), "tooltip"));
        }
        if (raw.containsKey("marker")) {
            builder.marker(requiredString(raw, "marker"));
        }
        if (raw.containsKey("components")) {
            readComponents(builder, requireMap(raw.get("components"), "components"));
        }
        if (raw.containsKey("flags")) {
            readFlags(builder, requireList(raw.get("flags"), "flags"));
        }
        // Removals run last: the builder drops any earlier assignment for the same component.
        readOperations(builder, raw, "removed", true);
        readOperations(builder, raw, "reset", false);
        return builder.build();
    }

    private static void validateVersion(Map<?, ?> raw) {
        if (!raw.containsKey("version")) {
            // Snapshots written before the field existed are version 1 by definition.
            return;
        }
        int version = integer(raw.get("version"), "version");
        if (version != ItemJson.SNAPSHOT_VERSION) {
            throw new IllegalArgumentException(
                    "unsupported item snapshot version: "
                            + version
                            + " (this build reads "
                            + ItemJson.SNAPSHOT_VERSION
                            + ")");
        }
    }

    private static void readEnchantments(ItemSpec.Builder builder, Map<?, ?> enchantments) {
        for (Map.Entry<?, ?> entry : enchantments.entrySet()) {
            String key = requireStringKey(entry.getKey(), "enchantment");
            int level = integer(entry.getValue(), "enchantment level");
            Enchantment enchantment = resolveEnchantment(key);
            if (enchantment != null) {
                builder.enchant(enchantment, level);
            }
        }
    }

    private static void readTooltip(ItemSpec.Builder builder, Map<?, ?> tooltip) {
        if (tooltip.containsKey("hide")) {
            builder.tooltipHidden(requireBoolean(tooltip.get("hide"), "tooltip.hide"));
        }
        if (tooltip.containsKey("hidden")) {
            Set<DataComponentType> components = new LinkedHashSet<>();
            for (Object entry : requireList(tooltip.get("hidden"), "tooltip.hidden")) {
                DataComponentType type = resolveComponent(requireString(entry, "tooltip.hidden"));
                if (type != null) {
                    components.add(type);
                }
            }
            if (!components.isEmpty()) {
                builder.hiddenComponents(components);
            }
        }
    }

    private static void readComponents(ItemSpec.Builder builder, Map<?, ?> components) {
        for (Map.Entry<?, ?> entry : components.entrySet()) {
            applyComponent(
                    builder, requireStringKey(entry.getKey(), "component"), entry.getValue());
        }
    }

    private static void applyComponent(ItemSpec.Builder builder, String key, Object raw) {
        switch (key) {
            case "minecraft:max_stack_size" ->
                    builder.component(
                            DataComponentTypes.MAX_STACK_SIZE, integer(raw, "max_stack_size"));
            case "minecraft:max_damage" ->
                    builder.component(DataComponentTypes.MAX_DAMAGE, integer(raw, "max_damage"));
            case "minecraft:damage" ->
                    builder.component(DataComponentTypes.DAMAGE, integer(raw, "damage"));
            case "minecraft:enchantment_glint_override" ->
                    builder.component(
                            DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE,
                            requireBoolean(raw, "enchantment_glint_override"));
            case "minecraft:item_model" ->
                    builder.component(
                            DataComponentTypes.ITEM_MODEL, adventureKey(raw, "item_model"));
            case "minecraft:tooltip_style" ->
                    builder.component(
                            DataComponentTypes.TOOLTIP_STYLE, adventureKey(raw, "tooltip_style"));
            default -> {
                // Unknown components are tolerated for forward compatibility and skipped.
            }
        }
    }

    private static void readFlags(ItemSpec.Builder builder, List<?> flags) {
        for (Object flag : flags) {
            String key = requireString(flag, "flag");
            if ("minecraft:unbreakable".equals(key)) {
                builder.flag(DataComponentTypes.UNBREAKABLE);
            }
        }
    }

    private static void readOperations(
            ItemSpec.Builder builder, Map<?, ?> raw, String field, boolean remove) {
        if (!raw.containsKey(field)) {
            return;
        }
        for (Object entry : requireList(raw.get(field), field)) {
            DataComponentType type = resolveComponent(requireString(entry, field));
            if (type == null) {
                continue;
            }
            if (remove) {
                builder.remove(type);
            } else {
                builder.reset(type);
            }
        }
    }

    private static CustomModelData readCustomModelData(Map<?, ?> component) {
        CustomModelData.Builder builder = CustomModelData.customModelData();
        if (component.containsKey("floats")) {
            List<Float> values = new ArrayList<>();
            for (Object value : requireList(component.get("floats"), "customModelData.floats")) {
                values.add((float) finiteNumber(value, "customModelData float"));
            }
            builder.addFloats(values);
        }
        if (component.containsKey("flags")) {
            List<Boolean> values = new ArrayList<>();
            for (Object value : requireList(component.get("flags"), "customModelData.flags")) {
                values.add(requireBoolean(value, "customModelData flag"));
            }
            builder.addFlags(values);
        }
        if (component.containsKey("strings")) {
            List<String> values = new ArrayList<>();
            for (Object value : requireList(component.get("strings"), "customModelData.strings")) {
                values.add(requireString(value, "customModelData string"));
            }
            builder.addStrings(values);
        }
        if (component.containsKey("colors")) {
            List<Color> values = new ArrayList<>();
            for (Object value : requireList(component.get("colors"), "customModelData.colors")) {
                values.add(Color.fromARGB(integer(value, "customModelData color")));
            }
            builder.addColors(values);
        }
        return builder.build();
    }

    private static Text readText(Map<?, ?> value) {
        List<Arg> args = readArguments(value);
        if (value.containsKey("key")) {
            if (value.containsKey("value")) {
                throw new IllegalArgumentException("text cannot have both a key and a value");
            }
            return Text.of(MessageKey.of(requiredString(value, "key")), args);
        }
        String text = requiredString(value, "value");
        if (value.containsKey("parsed") && requireBoolean(value.get("parsed"), "parsed")) {
            return Text.parsed(text, args.toArray(Arg[]::new));
        }
        return Text.plain(text);
    }

    private static List<Arg> readArguments(Map<?, ?> value) {
        if (!value.containsKey("args")) {
            return List.of();
        }
        List<?> rawArgs = requireList(value.get("args"), "text args");
        List<Arg> args = new ArrayList<>(rawArgs.size());
        for (Object rawArg : rawArgs) {
            Map<?, ?> encoded = requireMap(rawArg, "text argument");
            String name = requiredString(encoded, "name");
            String argument = requiredString(encoded, "value");
            boolean parsed =
                    encoded.containsKey("parsed")
                            && requireBoolean(encoded.get("parsed"), "text argument parsed");
            args.add(parsed ? Arg.parsed(name, argument) : Arg.string(name, argument));
        }
        return List.copyOf(args);
    }

    private static DataComponentType resolveComponent(String key) {
        NamespacedKey namespaced = namespacedKey(key);
        if (namespaced == null) {
            return null;
        }
        return RegistryAccess.registryAccess()
                .getRegistry(RegistryKey.DATA_COMPONENT_TYPE)
                .get(namespaced);
    }

    private static Enchantment resolveEnchantment(String key) {
        NamespacedKey namespaced = namespacedKey(key);
        if (namespaced == null) {
            return null;
        }
        return RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT).get(namespaced);
    }

    private static NamespacedKey namespacedKey(String key) {
        try {
            return NamespacedKey.fromString(key);
        } catch (IllegalArgumentException failure) {
            return null;
        }
    }

    private static Key adventureKey(Object raw, String field) {
        String text = requireString(raw, field);
        try {
            return Key.key(text);
        } catch (RuntimeException failure) {
            // InvalidKeyException is a RuntimeException, not an IllegalArgumentException: wrap it
            // so Items.read treats the snapshot as corrupt instead of leaking it (AUD-ITEM-03).
            throw new IllegalArgumentException("invalid " + field + " key: " + text, failure);
        }
    }

    private static String requiredString(Map<?, ?> value, String key) {
        if (!value.containsKey(key)) {
            throw new IllegalArgumentException("missing string field: " + key);
        }
        return requireString(value.get(key), key);
    }

    private static String requireString(Object raw, String field) {
        if (!(raw instanceof String text)) {
            throw new IllegalArgumentException("field " + field + " must be a string");
        }
        return text;
    }

    private static String requireStringKey(Object raw, String field) {
        if (!(raw instanceof String text)) {
            throw new IllegalArgumentException(field + " entries must use string keys");
        }
        return text;
    }

    private static Map<?, ?> requireMap(Object raw, String field) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("field " + field + " must be an object");
        }
        return map;
    }

    private static List<?> requireList(Object raw, String field) {
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException("field " + field + " must be an array");
        }
        return list;
    }

    private static boolean requireBoolean(Object raw, String field) {
        if (!(raw instanceof Boolean value)) {
            throw new IllegalArgumentException("field " + field + " must be a boolean");
        }
        return value;
    }

    private static double finiteNumber(Object raw, String field) {
        if (!(raw instanceof Number number) || !Double.isFinite(number.doubleValue())) {
            throw new IllegalArgumentException("field " + field + " must be a finite number");
        }
        return number.doubleValue();
    }

    /**
     * Reads an integer field. Integral JSON numbers arrive as longs and fractional/exponent numbers
     * as doubles; a fractional value or an out-of-range value is a bad snapshot rather than a
     * truncated integer (AUD-ITEM-01).
     */
    private static int integer(Object raw, String field) {
        double value = finiteNumber(raw, field);
        if (value != Math.rint(value) || value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("field " + field + " must be an integer: " + value);
        }
        return (int) value;
    }
}
