package dev.akinova.zero.api.particle;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Vibration;
import org.bukkit.block.data.BlockData;
import org.bukkit.inventory.ItemStack;

/** Maps data-bearing vanilla particle options to the typed values expected by Paper. */
final class ParticleOptions {
    private ParticleOptions() {}

    static Object decode(Particle particle, Map<String, Object> fields) {
        if (particle.getDataType() == BlockData.class)
            return block(required(fields, "block_state"));
        if (particle.getDataType() == Color.class) return color(required(fields, "color"), true);
        return switch (particle) {
            case DUST ->
                    new Particle.DustOptions(
                            color(required(fields, "color"), false),
                            scalar(required(fields, "scale")));
            case DUST_COLOR_TRANSITION ->
                    new Particle.DustTransition(
                            color(required(fields, "from_color"), false),
                            color(required(fields, "to_color"), false),
                            scalar(required(fields, "scale")));
            case EFFECT, INSTANT_EFFECT ->
                    new Particle.Spell(
                            fields.containsKey("color")
                                    ? color(fields.remove("color"), false)
                                    : Color.WHITE,
                            power(fields));
            case DRAGON_BREATH -> power(fields);
            case SCULK_CHARGE -> scalar(required(fields, "roll"));
            case SHRIEK -> positiveOrZero(required(fields, "delay"));
            case GEYSER, GEYSER_PLUME ->
                    new Particle.Geyser(positiveOrZero(required(fields, "water_blocks")));
            case GEYSER_BASE, GEYSER_POOF ->
                    new Particle.GeyserBase(
                            positiveOrZero(required(fields, "water_blocks")),
                            scalar(required(fields, "burst_impulse_base")));
            case TRAIL ->
                    new Particle.Trail(
                            position(required(fields, "target"), false),
                            color(required(fields, "color"), false),
                            positiveOrZero(required(fields, "duration")));
            case VIBRATION -> vibration(fields);
            case ITEM -> item(required(fields, "item"));
            default -> null;
        };
    }

    private static Object required(Map<String, Object> fields, String name) {
        Object value = fields.remove(name);
        if (value == null) throw new IllegalArgumentException("Missing particle option " + name);
        return value;
    }

    private static String text(Object value) {
        if (value instanceof String s) return s;
        throw new IllegalArgumentException("Expected scalar option");
    }

    private static float scalar(Object value) {
        String raw = text(value);
        if (!raw.matches("[-+]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[Ee][-+]?[0-9]+)?[fFdD]?"))
            throw new IllegalArgumentException("Invalid numeric option");
        float n = Float.parseFloat(raw);
        if (!Float.isFinite(n)) throw new IllegalArgumentException("Non-finite option");
        return n;
    }

    private static int positiveOrZero(Object value) {
        int n = Integer.parseInt(text(value));
        if (n < 0) throw new IllegalArgumentException("Expected nonnegative integer");
        return n;
    }

    private static float power(Map<String, Object> fields) {
        return fields.containsKey("power") ? scalar(fields.remove("power")) : 1f;
    }

    private static int channel(Object value) {
        float n = scalar(value);
        if (n < 0 || n > 1)
            throw new IllegalArgumentException("Expected a color component between 0 and 1");
        return (int) (n * 255);
    }

    private static Color color(Object value, boolean alpha) {
        if (value instanceof List<?> list) {
            if (list.size() != 3 && !(alpha && list.size() == 4))
                throw new IllegalArgumentException("Invalid number of color channels");
            int a = list.size() == 4 ? channel(list.get(3)) : 255;
            return Color.fromARGB(
                    a, channel(list.get(0)), channel(list.get(1)), channel(list.get(2)));
        }
        String raw = text(value);
        long packed =
                raw.startsWith("0x") || raw.startsWith("0X")
                        ? Long.parseLong(raw.substring(2), 16)
                        : Long.parseLong(raw);
        if (packed < Integer.MIN_VALUE || packed > 0xffffffffL)
            throw new IllegalArgumentException("Invalid packed color");
        return alpha ? Color.fromARGB((int) packed) : Color.fromRGB((int) packed & 0xffffff);
    }

    private static Location position(Object value, boolean block) {
        if (!(value instanceof List<?> list) || list.size() != 3)
            throw new IllegalArgumentException("Expected three coordinates");
        double[] xyz = new double[3];
        for (int i = 0; i < 3; i++)
            xyz[i] =
                    block
                            ? Integer.parseInt(text(list.get(i)))
                            : Double.parseDouble(text(list.get(i)));
        Location point = new Location(null, xyz[0], xyz[1], xyz[2]);
        point.checkFinite();
        return point;
    }

    private static Vibration vibration(Map<String, Object> fields) {
        if (!(required(fields, "destination") instanceof Map<?, ?> source)
                || source.size() != 2
                || !("block".equals(source.get("type"))
                        || "minecraft:block".equals(source.get("type"))))
            throw new IllegalArgumentException("Expected a block vibration destination");
        var block = new Vibration.Destination.BlockDestination(position(source.get("pos"), true));
        return new Vibration(block, positiveOrZero(required(fields, "arrival_in_ticks")));
    }

    private static Material material(Object key) {
        String id = text(key);
        if (!id.matches("(?:minecraft:)?[a-z0-9_]+"))
            throw new IllegalArgumentException("Invalid material " + id);
        Material material = Material.matchMaterial(id);
        if (material == null) throw new IllegalArgumentException("Unknown material " + id);
        return material;
    }

    private static BlockData block(Object value) {
        if (value instanceof String) return material(value).createBlockData();
        if (!(value instanceof Map<?, ?> state))
            throw new IllegalArgumentException("Expected block_state");
        Material block = material(state.get("Name"));
        if (state.size() == 1) return block.createBlockData();
        if (state.size() != 2 || !(state.get("Properties") instanceof Map<?, ?> properties))
            throw new IllegalArgumentException("Expected block state Properties");
        if (properties.isEmpty()) return block.createBlockData();
        StringJoiner options = new StringJoiner(",", "[", "]");
        properties.forEach(
                (key, v) -> {
                    if (!text(key).matches("[a-z0-9_]+") || !text(v).matches("[a-z0-9_-]+"))
                        throw new IllegalArgumentException("Invalid block property");
                    options.add(key + "=" + v);
                });
        return block.createBlockData(options.toString());
    }

    private static ItemStack item(Object value) {
        if (value instanceof String) return ItemStack.of(material(value));
        if (!(value instanceof Map<?, ?> item)
                || !item.containsKey("id")
                || !java.util.Set.of("id", "count", "components").containsAll(item.keySet()))
            throw new IllegalArgumentException("Expected item id, count or components");
        int count = item.containsKey("count") ? positiveOrZero(item.get("count")) : 1;
        if (count < 1 || count > 99) throw new IllegalArgumentException("Invalid item count");
        Material type = material(item.get("id"));
        if (!item.containsKey("components")) return ItemStack.of(type, count);
        if (!(item.get("components") instanceof Map<?, ?> components))
            throw new IllegalArgumentException("Expected item components compound");
        StringJoiner spec = new StringJoiner(",", type.getKey() + "[", "]");
        components.forEach(
                (key, raw) -> {
                    String id = text(key);
                    if (!id.matches("!?(?:minecraft:)?[a-z0-9_]+"))
                        throw new IllegalArgumentException("Invalid item component " + id);
                    spec.add(id.startsWith("!") ? id : id + "=" + raw);
                });
        try {
            var reader = new StringReader(spec.toString());
            ItemStack result = ArgumentTypes.itemStack().parse(reader);
            if (reader.canRead()) throw new IllegalArgumentException("Unexpected item data");
            result.setAmount(count);
            return result;
        } catch (CommandSyntaxException ex) {
            throw new IllegalArgumentException("Invalid item components", ex);
        }
    }
}
