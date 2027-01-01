package dev.akinova.zero.api.item;

import dev.akinova.zero.kernel.text.Arg;
import dev.akinova.zero.kernel.text.Text;
import io.papermc.paper.datacomponent.DataComponentType;
import io.papermc.paper.datacomponent.item.CustomModelData;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.kyori.adventure.key.Key;
import org.bukkit.Color;
import org.bukkit.enchantments.Enchantment;

/**
 * Encodes an item spec as JSON and reads it back; the format is deliberately additive. Reading
 * lives in {@link ItemSnapshotReader} because it validates the snapshot strictly.
 */
final class ItemJson {

    /** The snapshot schema version written by this build. Older snapshots omit the field. */
    static final int SNAPSHOT_VERSION = 1;

    private ItemJson() {}

    static String write(ItemSpec spec) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("version", SNAPSHOT_VERSION);
        root.put("material", spec.material().name());
        root.put("amount", spec.amount());
        spec.name().ifPresent(name -> root.put("name", text(name)));
        if (!spec.lore().isEmpty()) {
            List<Object> lore = new ArrayList<>(spec.lore().size());
            for (Text line : spec.lore()) {
                lore.add(text(line));
            }
            root.put("lore", lore);
        }
        // The typed glint field is the snapshotted intent; controlled/raw overrides are separate
        // stages and must not be folded into the typed value here.
        spec.typedGlint()
                .ifPresent(
                        glint -> {
                            root.put("glint", glint);
                            if (glint) {
                                // Older readers only know the boolean glow flag.
                                root.put("glow", true);
                            }
                        });
        // Legacy and modern custom model data are mutually exclusive in the builder; write both
        // defensively so a hand-built spec is still readable.
        spec.customModelData().ifPresent(data -> root.put("customModelData", data));
        spec.customModelDataComponent()
                .ifPresent(value -> root.put("customModelDataComponent", customModelData(value)));
        if (!spec.enchantments().isEmpty()) {
            Map<String, Object> enchantments = new LinkedHashMap<>();
            for (Map.Entry<Enchantment, Integer> entry : spec.enchantments().entrySet()) {
                enchantments.put(entry.getKey().getKey().asString(), entry.getValue());
            }
            root.put("enchantments", enchantments);
        }
        if (spec.tooltipHidden() || !spec.hiddenComponents().isEmpty()) {
            Map<String, Object> tooltip = new LinkedHashMap<>();
            if (spec.tooltipHidden()) {
                tooltip.put("hide", true);
            }
            if (!spec.hiddenComponents().isEmpty()) {
                tooltip.put("hidden", componentKeys(spec.hiddenComponents()));
            }
            root.put("tooltip", tooltip);
        }
        spec.marker().ifPresent(marker -> root.put("marker", marker));
        if (!spec.components().isEmpty()) {
            Map<String, Object> components = new LinkedHashMap<>();
            for (Map.Entry<DataComponentType, Object> entry : spec.components().entrySet()) {
                components.put(entry.getKey().key().asString(), encodeComponent(entry.getValue()));
            }
            root.put("components", components);
        }
        if (!spec.flags().isEmpty()) {
            List<String> flags = new ArrayList<>(spec.flags().size());
            for (DataComponentType flag : spec.flags()) {
                flags.add(flag.key().asString());
            }
            root.put("flags", flags);
        }
        if (!spec.removedComponents().isEmpty()) {
            root.put("removed", componentKeys(spec.removedComponents()));
        }
        if (!spec.resetComponents().isEmpty()) {
            root.put("reset", componentKeys(spec.resetComponents()));
        }
        return Json.write(root);
    }

    /** Reads and validates a snapshot; see {@link ItemSnapshotReader#read(String)}. */
    static ItemSpec read(String json) {
        return ItemSnapshotReader.read(json);
    }

    private static Map<String, Object> customModelData(CustomModelData value) {
        Map<String, Object> encoded = new LinkedHashMap<>();
        encoded.put("floats", List.copyOf(value.floats()));
        encoded.put("flags", List.copyOf(value.flags()));
        encoded.put("strings", List.copyOf(value.strings()));
        List<Integer> colors = new ArrayList<>(value.colors().size());
        for (Color color : value.colors()) {
            colors.add(color.asARGB());
        }
        encoded.put("colors", colors);
        return encoded;
    }

    private static List<String> componentKeys(Set<DataComponentType> types) {
        List<String> keys = new ArrayList<>(types.size());
        for (DataComponentType type : types) {
            keys.add(type.key().asString());
        }
        return keys;
    }

    private static Object encodeComponent(Object value) {
        if (value instanceof Key key) {
            return key.asString();
        }
        if (value instanceof Enum<?> constant) {
            return constant.name();
        }
        return value;
    }

    private static Map<String, Object> text(Text text) {
        Map<String, Object> value = new LinkedHashMap<>();
        if (text.isKey()) {
            value.put("key", text.key().orElseThrow().toString());
        } else {
            value.put("value", text.value());
            if (text.isParsed()) {
                value.put("parsed", true);
            }
        }
        if (!text.arguments().isEmpty()) {
            List<Object> arguments = new ArrayList<>(text.arguments().size());
            for (Arg argument : text.arguments()) {
                Map<String, Object> encoded = new LinkedHashMap<>();
                encoded.put("name", argument.name());
                encoded.put("value", argument.value());
                if (argument.parsed()) {
                    encoded.put("parsed", true);
                }
                arguments.add(encoded);
            }
            value.put("args", arguments);
        }
        return value;
    }
}
