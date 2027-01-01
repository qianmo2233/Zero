package dev.akinova.zero.api.item;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/**
 * Implementation of the plugin-scoped PDC JSON codec. Encoding probes the fixed built-in storage
 * types instead of relying on {@code getPrimitiveStorageType}, which is unavailable on some server
 * implementations and cannot distinguish byte storage from a boolean's byte primitive. Decoding
 * validates the complete document before the target is mutated.
 */
final class PdcJsonCodec {

    private static final int VERSION = 1;

    /**
     * Maximum nested PDC containers accepted by encoding. With the root, entries, envelope and
     * array objects accounted for, this stays within {@link Json#MAX_DEPTH}.
     */
    private static final int MAX_CONTAINER_DEPTH = (Json.MAX_DEPTH - 4) / 2;

    private PdcJsonCodec() {}

    static String encode(Plugin plugin, Pdc.View view) {
        Objects.requireNonNull(plugin, "plugin");
        Objects.requireNonNull(view, "view");
        String namespace = plugin.namespace();
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("version", VERSION);
        root.put("entries", encodeEntries(plugin, namespace, view, 0));
        String encoded = Json.write(root);
        if (encoded.length() > Json.MAX_INPUT_LENGTH) {
            throw new IllegalArgumentException(
                    "PDC JSON document exceeds " + Json.MAX_INPUT_LENGTH + " characters");
        }
        return encoded;
    }

    static void decode(Plugin plugin, String json, Pdc target) {
        Objects.requireNonNull(plugin, "plugin");
        Objects.requireNonNull(json, "json");
        Objects.requireNonNull(target, "target");
        String namespace = plugin.namespace();
        Map<NamespacedKey, Decoded> entries = parseDocument(Json.parse(json), namespace);
        target.mutate(
                container -> {
                    for (NamespacedKey key : new ArrayList<>(container.getKeys())) {
                        if (namespace.equals(key.getNamespace())) {
                            container.remove(key);
                        }
                    }
                    for (Map.Entry<NamespacedKey, Decoded> entry : entries.entrySet()) {
                        write(container, entry.getKey(), entry.getValue());
                    }
                });
    }

    private static Map<String, Object> encodeEntries(
            Plugin plugin, String namespace, Pdc.View view, int depth) {
        List<NamespacedKey> keys = new ArrayList<>();
        for (NamespacedKey key : view.keys()) {
            if (namespace.equals(key.getNamespace())) {
                keys.add(key);
            }
        }
        keys.sort(Comparator.comparing(NamespacedKey::toString));
        Map<String, Object> entries = new LinkedHashMap<>();
        for (NamespacedKey key : keys) {
            entries.put(key.toString(), encodeEntry(plugin, namespace, view, key, depth));
        }
        return entries;
    }

    private static Map<String, Object> encodeEntry(
            Plugin plugin, String namespace, Pdc.View view, NamespacedKey key, int depth) {
        Optional<String> string = read(plugin, view, key, PersistentDataType.STRING);
        if (string.isPresent()) {
            return envelope("string", string.get());
        }
        Optional<Byte> byteValue = read(plugin, view, key, PersistentDataType.BYTE);
        if (byteValue.isPresent()) {
            return envelope("byte", byteValue.get());
        }
        Optional<Short> shortValue = read(plugin, view, key, PersistentDataType.SHORT);
        if (shortValue.isPresent()) {
            return envelope("short", shortValue.get());
        }
        Optional<Integer> integerValue = read(plugin, view, key, PersistentDataType.INTEGER);
        if (integerValue.isPresent()) {
            return envelope("integer", integerValue.get());
        }
        Optional<Long> longValue = read(plugin, view, key, PersistentDataType.LONG);
        if (longValue.isPresent()) {
            return envelope("long", longValue.get());
        }
        Optional<Float> floatValue = read(plugin, view, key, PersistentDataType.FLOAT);
        if (floatValue.isPresent()) {
            return envelope("float", floatValue.get());
        }
        Optional<Double> doubleValue = read(plugin, view, key, PersistentDataType.DOUBLE);
        if (doubleValue.isPresent()) {
            return envelope("double", doubleValue.get());
        }
        Optional<byte[]> byteArray = read(plugin, view, key, PersistentDataType.BYTE_ARRAY);
        if (byteArray.isPresent()) {
            return envelope("byte_array", numbers(byteArray.get()));
        }
        Optional<int[]> integerArray = read(plugin, view, key, PersistentDataType.INTEGER_ARRAY);
        if (integerArray.isPresent()) {
            return envelope("integer_array", numbers(integerArray.get()));
        }
        Optional<long[]> longArray = read(plugin, view, key, PersistentDataType.LONG_ARRAY);
        if (longArray.isPresent()) {
            return envelope("long_array", numbers(longArray.get()));
        }
        Optional<PersistentDataContainer> container =
                read(plugin, view, key, PersistentDataType.TAG_CONTAINER);
        if (container.isPresent()) {
            if (depth >= MAX_CONTAINER_DEPTH) {
                throw new IllegalArgumentException(
                        "PDC container nesting exceeds " + MAX_CONTAINER_DEPTH + " levels");
            }
            return envelope(
                    "container",
                    encodeEntries(plugin, namespace, PdcReadView.of(container.get()), depth + 1));
        }
        throw new IllegalArgumentException("unsupported persistent data type for key: " + key);
    }

    private static <P, T> Optional<T> read(
            Plugin plugin, Pdc.View view, NamespacedKey key, PersistentDataType<P, T> type) {
        return view.get(Pdc.Key.of(plugin, key.getKey(), type));
    }

    private static Map<String, Object> envelope(String type, Object value) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("type", type);
        entry.put("value", value);
        return entry;
    }

    private static List<Object> numbers(byte[] values) {
        List<Object> numbers = new ArrayList<>(values.length);
        for (byte value : values) {
            numbers.add(value);
        }
        return numbers;
    }

    private static List<Object> numbers(int[] values) {
        List<Object> numbers = new ArrayList<>(values.length);
        for (int value : values) {
            numbers.add(value);
        }
        return numbers;
    }

    private static List<Object> numbers(long[] values) {
        List<Object> numbers = new ArrayList<>(values.length);
        for (long value : values) {
            numbers.add(value);
        }
        return numbers;
    }

    private static Map<NamespacedKey, Decoded> parseDocument(Object parsed, String namespace) {
        if (!(parsed instanceof Map<?, ?> root)) {
            throw new IllegalArgumentException("PDC JSON root must be an object");
        }
        Object version = root.get("version");
        if (!(version instanceof Long number) || number != VERSION) {
            throw new IllegalArgumentException("unsupported PDC JSON version: " + version);
        }
        Object entries = root.get("entries");
        if (!(entries instanceof Map<?, ?> entryMap)) {
            throw new IllegalArgumentException("PDC JSON entries must be an object");
        }
        return parseEntries(entryMap, namespace, "");
    }

    private static Map<NamespacedKey, Decoded> parseEntries(
            Map<?, ?> entries, String namespace, String path) {
        Map<NamespacedKey, Decoded> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : entries.entrySet()) {
            if (!(entry.getKey() instanceof String text)) {
                throw new IllegalArgumentException(
                        "PDC JSON key must be a string at " + displayPath(path));
            }
            NamespacedKey key = parseKey(text, namespace, path);
            if (result.containsKey(key)) {
                throw new IllegalArgumentException("duplicate PDC JSON key: " + key);
            }
            result.put(key, parseValue(entry.getValue(), namespace, childPath(path, text)));
        }
        return result;
    }

    private static NamespacedKey parseKey(String text, String namespace, String path) {
        NamespacedKey key = NamespacedKey.fromString(text);
        String canonical = key == null ? null : key.getNamespace() + ":" + key.getKey();
        if (key == null || !text.equals(canonical)) {
            throw new IllegalArgumentException(
                    "invalid PDC JSON key at " + displayPath(path) + ": " + text);
        }
        if (!namespace.equals(key.getNamespace())) {
            throw new IllegalArgumentException(
                    "PDC JSON key is outside the plugin namespace: " + text);
        }
        return key;
    }

    private static Decoded parseValue(Object raw, String namespace, String path) {
        if (!(raw instanceof Map<?, ?> entry)) {
            throw new IllegalArgumentException(path + " must be an entry object");
        }
        if (!(entry.get("type") instanceof String tag)) {
            throw new IllegalArgumentException(path + ".type must be a string");
        }
        if (!entry.containsKey("value")) {
            throw new IllegalArgumentException(path + ".value is required");
        }
        Object value = entry.get("value");
        return switch (tag) {
            case "byte" ->
                    new Decoded(
                            Kind.BYTE, (byte) integer(value, Byte.MIN_VALUE, Byte.MAX_VALUE, path));
            case "short" ->
                    new Decoded(
                            Kind.SHORT,
                            (short) integer(value, Short.MIN_VALUE, Short.MAX_VALUE, path));
            case "integer" ->
                    new Decoded(
                            Kind.INTEGER,
                            (int) integer(value, Integer.MIN_VALUE, Integer.MAX_VALUE, path));
            case "long" ->
                    new Decoded(Kind.LONG, integer(value, Long.MIN_VALUE, Long.MAX_VALUE, path));
            case "float" -> new Decoded(Kind.FLOAT, finiteFloat(value, path));
            case "double" -> new Decoded(Kind.DOUBLE, finiteDouble(value, path));
            case "string" -> new Decoded(Kind.STRING, requireString(value, path));
            case "byte_array" -> new Decoded(Kind.BYTE_ARRAY, byteArray(value, path));
            case "integer_array" -> new Decoded(Kind.INTEGER_ARRAY, integerArray(value, path));
            case "long_array" -> new Decoded(Kind.LONG_ARRAY, longArray(value, path));
            case "container" -> parseContainer(value, namespace, path);
            default ->
                    throw new IllegalArgumentException(
                            path + " has unsupported PDC JSON type: " + tag);
        };
    }

    private static Decoded parseContainer(Object raw, String namespace, String path) {
        if (!(raw instanceof Map<?, ?> nested)) {
            throw new IllegalArgumentException(path + ".value must be a container object");
        }
        return new Decoded(
                Kind.CONTAINER, null, parseEntries(nested, namespace, childPath(path, "value")));
    }

    private static long integer(Object raw, long minimum, long maximum, String path) {
        if (!(raw instanceof Long value)) {
            throw new IllegalArgumentException(path + ".value must be an integer");
        }
        if (value < minimum || value > maximum) {
            throw new IllegalArgumentException(path + ".value is out of range: " + value);
        }
        return value;
    }

    private static float finiteFloat(Object raw, String path) {
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(path + ".value must be a number");
        }
        double value = number.doubleValue();
        float result = (float) value;
        if (!Double.isFinite(value) || !Float.isFinite(result)) {
            throw new IllegalArgumentException(path + ".value must be a finite float");
        }
        return result;
    }

    private static double finiteDouble(Object raw, String path) {
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(path + ".value must be a number");
        }
        double value = number.doubleValue();
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(path + ".value must be a finite double");
        }
        return value;
    }

    private static String requireString(Object raw, String path) {
        if (!(raw instanceof String text)) {
            throw new IllegalArgumentException(path + ".value must be a string");
        }
        return text;
    }

    private static byte[] byteArray(Object raw, String path) {
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException(path + ".value must be an array");
        }
        byte[] values = new byte[list.size()];
        for (int index = 0; index < list.size(); index++) {
            values[index] =
                    (byte)
                            integer(
                                    list.get(index),
                                    Byte.MIN_VALUE,
                                    Byte.MAX_VALUE,
                                    path + ".value[" + index + "]");
        }
        return values;
    }

    private static int[] integerArray(Object raw, String path) {
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException(path + ".value must be an array");
        }
        int[] values = new int[list.size()];
        for (int index = 0; index < list.size(); index++) {
            values[index] =
                    (int)
                            integer(
                                    list.get(index),
                                    Integer.MIN_VALUE,
                                    Integer.MAX_VALUE,
                                    path + ".value[" + index + "]");
        }
        return values;
    }

    private static long[] longArray(Object raw, String path) {
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException(path + ".value must be an array");
        }
        long[] values = new long[list.size()];
        for (int index = 0; index < list.size(); index++) {
            values[index] =
                    integer(
                            list.get(index),
                            Long.MIN_VALUE,
                            Long.MAX_VALUE,
                            path + ".value[" + index + "]");
        }
        return values;
    }

    private static String displayPath(String path) {
        return path.isEmpty() ? "root" : path;
    }

    private static String childPath(String path, String name) {
        return path.isEmpty() ? name : path + "/" + name;
    }

    private static void write(
            PersistentDataContainer container, NamespacedKey key, Decoded decoded) {
        switch (decoded.kind()) {
            case BYTE -> container.set(key, PersistentDataType.BYTE, (Byte) decoded.value());
            case SHORT -> container.set(key, PersistentDataType.SHORT, (Short) decoded.value());
            case INTEGER ->
                    container.set(key, PersistentDataType.INTEGER, (Integer) decoded.value());
            case LONG -> container.set(key, PersistentDataType.LONG, (Long) decoded.value());
            case FLOAT -> container.set(key, PersistentDataType.FLOAT, (Float) decoded.value());
            case DOUBLE -> container.set(key, PersistentDataType.DOUBLE, (Double) decoded.value());
            case STRING -> container.set(key, PersistentDataType.STRING, (String) decoded.value());
            case BYTE_ARRAY ->
                    container.set(key, PersistentDataType.BYTE_ARRAY, (byte[]) decoded.value());
            case INTEGER_ARRAY ->
                    container.set(key, PersistentDataType.INTEGER_ARRAY, (int[]) decoded.value());
            case LONG_ARRAY ->
                    container.set(key, PersistentDataType.LONG_ARRAY, (long[]) decoded.value());
            case CONTAINER -> {
                PersistentDataContainer nested =
                        container.getAdapterContext().newPersistentDataContainer();
                for (Map.Entry<NamespacedKey, Decoded> entry : decoded.children().entrySet()) {
                    write(nested, entry.getKey(), entry.getValue());
                }
                container.set(key, PersistentDataType.TAG_CONTAINER, nested);
            }
        }
    }

    private enum Kind {
        BYTE,
        SHORT,
        INTEGER,
        LONG,
        FLOAT,
        DOUBLE,
        STRING,
        BYTE_ARRAY,
        INTEGER_ARRAY,
        LONG_ARRAY,
        CONTAINER
    }

    private record Decoded(Kind kind, Object value, Map<NamespacedKey, Decoded> children) {

        Decoded(Kind kind, Object value) {
            this(kind, value, Map.of());
        }
    }
}
