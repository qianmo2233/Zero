package dev.akinova.zero.bukkit.config.internal;

import dev.akinova.zero.kernel.config.spi.ConfigConverter;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;

/**
 * Converts YAML values to configuration field types and back. Built-in scalars are handled here;
 * application types go through a registered {@link ConfigConverter}, which also applies to the
 * elements of a collection.
 *
 * <p>Numeric conversion is strict: an integral field rejects fractional and out-of-range literals
 * instead of truncating or wrapping, and floating-point fields reject non-finite values. The writer
 * always double-quotes strings (and converter output) so values such as {@code yes}, {@code 100.00}
 * or a multi-line message round-trip unchanged.
 */
final class ConfigValues {

    private static final Pattern COMPACT_DURATION =
            Pattern.compile("^(\\d+)(ms|s|m|h|d)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern PLAIN_SCALAR = Pattern.compile("[A-Za-z0-9_./:@+-]+");
    private static final Pattern NUMBER_LIKE =
            Pattern.compile("[-+]?(?:(?:\\d+(?:\\.\\d*)?)|(?:\\.\\d+))(?:[eE][-+]?\\d+)?");
    private static final Pattern DATE_LIKE =
            Pattern.compile("\\d{4}-\\d{1,2}-\\d{1,2}(?:[Tt ].*)?");
    private static final Set<String> YAML_KEYWORDS =
            Set.of("true", "false", "yes", "no", "on", "off", "null", "y", "n", "~");

    private ConfigValues() {}

    static Object convert(Object raw, Type type) {
        return convert(raw, type, Map.of());
    }

    static Object convert(Object raw, Type type, Map<Class<?>, ConfigConverter<?>> converters) {
        if (type instanceof ParameterizedType parameterized) {
            Type rawType = parameterized.getRawType();
            if (!(rawType instanceof Class<?> clazz)) {
                throw new IllegalArgumentException(
                        "unsupported configuration type: " + type.getTypeName());
            }
            if (List.class.isAssignableFrom(clazz)
                    || Set.class.isAssignableFrom(clazz)
                    || clazz == Collection.class) {
                Type elementType = parameterized.getActualTypeArguments()[0];
                return convertCollection(raw, elementType, clazz, converters);
            }
            throw new IllegalArgumentException(
                    "unsupported configuration type: " + type.getTypeName());
        }
        if (!(type instanceof Class<?> clazz)) {
            throw new IllegalArgumentException(
                    "unsupported configuration type: " + type.getTypeName());
        }
        if (List.class.isAssignableFrom(clazz)
                || Set.class.isAssignableFrom(clazz)
                || clazz == Collection.class) {
            return convertCollection(raw, String.class, clazz, converters);
        }
        return convertScalar(raw, clazz, converters);
    }

    private static Object convertCollection(
            Object raw,
            Type elementType,
            Class<?> collectionType,
            Map<Class<?>, ConfigConverter<?>> converters) {
        if (!(raw instanceof Collection<?> values)) {
            throw new IllegalArgumentException("expected a list");
        }
        List<Object> converted = new ArrayList<>(values.size());
        for (Object element : values) {
            converted.add(convert(element, elementType, converters));
        }
        if (Set.class.isAssignableFrom(collectionType)) {
            return Collections.unmodifiableSet(new LinkedHashSet<>(converted));
        }
        return List.copyOf(converted);
    }

    private static Object convertScalar(
            Object raw, Class<?> type, Map<Class<?>, ConfigConverter<?>> converters) {
        ConfigConverter<?> custom = converters.get(type);
        if (custom != null) {
            Object value = custom.read(raw);
            if (value == null) {
                throw new IllegalArgumentException(
                        "converter for " + type.getSimpleName() + " returned null");
            }
            return value;
        }
        if (type == String.class) {
            if (raw instanceof Collection<?> || raw instanceof Map<?, ?>) {
                throw new IllegalArgumentException("expected a string");
            }
            return String.valueOf(raw);
        }
        if (type == boolean.class || type == Boolean.class) {
            if (raw instanceof Boolean value) {
                return value;
            }
            String value = String.valueOf(raw).toLowerCase(Locale.ROOT);
            if (value.equals("true") || value.equals("yes") || value.equals("on")) {
                return true;
            }
            if (value.equals("false") || value.equals("no") || value.equals("off")) {
                return false;
            }
            throw new IllegalArgumentException("expected a boolean");
        }
        if (type == int.class || type == Integer.class) {
            return (int) integral(raw, Integer.MIN_VALUE, Integer.MAX_VALUE);
        }
        if (type == long.class || type == Long.class) {
            return integral(raw, Long.MIN_VALUE, Long.MAX_VALUE);
        }
        if (type == double.class || type == Double.class) {
            return decimal(raw);
        }
        if (type == float.class || type == Float.class) {
            return floatValue(raw);
        }
        if (type == UUID.class) {
            try {
                return UUID.fromString(String.valueOf(raw).trim());
            } catch (IllegalArgumentException failure) {
                throw new IllegalArgumentException("expected a UUID");
            }
        }
        if (type == Duration.class) {
            return parseDuration(String.valueOf(raw));
        }
        if (type == Material.class) {
            Material material = Material.matchMaterial(String.valueOf(raw).trim());
            if (material == null) {
                throw new IllegalArgumentException("unknown material: " + raw);
            }
            return material;
        }
        if (type == NamespacedKey.class) {
            NamespacedKey key = NamespacedKey.fromString(String.valueOf(raw).trim());
            if (key == null) {
                throw new IllegalArgumentException("expected a namespaced key");
            }
            return key;
        }
        if (type == World.class) {
            World world = Bukkit.getWorld(String.valueOf(raw).trim());
            if (world == null) {
                throw new IllegalArgumentException("unknown world: " + raw);
            }
            return world;
        }
        if (type.isEnum()) {
            return enumValue(type, String.valueOf(raw));
        }
        throw new IllegalArgumentException(
                "unsupported configuration type: " + type.getSimpleName());
    }

    static Object normalizeValue(Object value) {
        if (value instanceof List<?> list) {
            List<Object> normalized = new ArrayList<>(list.size());
            for (Object element : list) {
                normalized.add(normalizeValue(element));
            }
            return normalized;
        }
        return value;
    }

    /**
     * Renders one value as a single-line YAML scalar or flow sequence. Strings (including converter
     * output) are always double-quoted so YAML keywords, numbers, dates and newlines round-trip.
     */
    static String yamlValue(
            Object value, Type declaredType, Map<Class<?>, ConfigConverter<?>> converters) {
        if (value == null) {
            return "null";
        }
        Class<?> declared = rawClass(declaredType);
        if (value instanceof Collection<?> collection) {
            return flowSequence(collection, elementType(declaredType), converters);
        }
        ConfigConverter<?> custom = declared == null ? null : converters.get(declared);
        if (custom == null) {
            custom = converters.get(value.getClass());
        }
        if (custom != null) {
            return converterValue(writeWith(custom, value));
        }
        return scalar(value);
    }

    private static String scalar(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof String text) {
            return quote(text);
        }
        if (value instanceof Boolean) {
            return value.toString();
        }
        if (value instanceof Number number) {
            checkFinite(number);
            return number.toString();
        }
        if (value instanceof Enum<?> constant) {
            return plainOrQuote(constant.name());
        }
        if (value instanceof Duration duration) {
            return plainOrQuote(durationText(duration));
        }
        if (value instanceof Material material) {
            return plainOrQuote(material.name());
        }
        if (value instanceof NamespacedKey key) {
            return plainOrQuote(key.toString());
        }
        if (value instanceof World world) {
            return plainOrQuote(world.getName());
        }
        if (value instanceof UUID uuid) {
            return uuid.toString();
        }
        return quote(String.valueOf(value));
    }

    @SuppressWarnings("unchecked")
    private static Object writeWith(ConfigConverter<?> converter, Object value) {
        return ((ConfigConverter<Object>) converter).write(value);
    }

    private static String converterValue(Object written) {
        if (written == null) {
            return "null";
        }
        if (written instanceof String text) {
            return quote(text);
        }
        if (written instanceof Boolean) {
            return written.toString();
        }
        if (written instanceof Number number) {
            checkFinite(number);
            return number.toString();
        }
        if (written instanceof Collection<?> collection) {
            List<String> values = new ArrayList<>(collection.size());
            for (Object element : collection) {
                values.add(converterValue(element));
            }
            return "[" + String.join(", ", values) + "]";
        }
        throw new IllegalArgumentException(
                "converter returned an unsupported value: " + written.getClass().getSimpleName());
    }

    private static String flowSequence(
            Collection<?> collection,
            Type elementType,
            Map<Class<?>, ConfigConverter<?>> converters) {
        if (collection.isEmpty()) {
            return "[]";
        }
        List<String> values = new ArrayList<>(collection.size());
        Class<?> declared = rawClass(elementType);
        for (Object element : collection) {
            if (element == null) {
                values.add("null");
                continue;
            }
            ConfigConverter<?> custom = declared == null ? null : converters.get(declared);
            if (custom == null) {
                custom = converters.get(element.getClass());
            }
            values.add(
                    custom == null ? scalar(element) : converterValue(writeWith(custom, element)));
        }
        return "[" + String.join(", ", values) + "]";
    }

    private static String quote(String text) {
        StringBuilder output = new StringBuilder(text.length() + 2);
        output.append('"');
        for (int index = 0; index < text.length(); index++) {
            char current = text.charAt(index);
            switch (current) {
                case '"' -> output.append("\\\"");
                case '\\' -> output.append("\\\\");
                case '\n' -> output.append("\\n");
                case '\r' -> output.append("\\r");
                case '\t' -> output.append("\\t");
                case '\b' -> output.append("\\b");
                case '\f' -> output.append("\\f");
                default -> {
                    if (current < 0x20) {
                        output.append(String.format("\\u%04x", (int) current));
                    } else {
                        output.append(current);
                    }
                }
            }
        }
        output.append('"');
        return output.toString();
    }

    /**
     * Renders one generated YAML mapping key. Keys that YAML would retag (boolean/date/number-like
     * words) are double-quoted so a path such as {@code flags.no} stays a string key.
     */
    static String yamlKey(String text) {
        return plainOrQuote(text);
    }

    /** Keeps plain platform identifiers (materials, keys, enum names) unquoted when safe. */
    private static String plainOrQuote(String text) {
        if (text.isEmpty() || !PLAIN_SCALAR.matcher(text).matches()) {
            return quote(text);
        }
        String lower = text.toLowerCase(Locale.ROOT);
        if (YAML_KEYWORDS.contains(lower)
                || NUMBER_LIKE.matcher(text).matches()
                || DATE_LIKE.matcher(text).matches()) {
            return quote(text);
        }
        return text;
    }

    private static void checkFinite(Number number) {
        if (number instanceof Double value && !Double.isFinite(value)) {
            throw new IllegalArgumentException("non-finite numbers cannot be written");
        }
        if (number instanceof Float value && !Float.isFinite(value)) {
            throw new IllegalArgumentException("non-finite numbers cannot be written");
        }
        double value = number.doubleValue();
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("non-finite numbers cannot be written");
        }
    }

    private static Class<?> rawClass(Type type) {
        if (type instanceof Class<?> clazz) {
            return clazz;
        }
        if (type instanceof ParameterizedType parameterized
                && parameterized.getRawType() instanceof Class<?> clazz) {
            return clazz;
        }
        return null;
    }

    private static Type elementType(Type type) {
        if (type instanceof ParameterizedType parameterized) {
            return parameterized.getActualTypeArguments()[0];
        }
        return String.class;
    }

    static String durationText(Duration duration) {
        try {
            long millis = duration.toMillis();
            if (millis == 0) {
                return "0s";
            }
            if (millis < 0) {
                return duration.toString();
            }
            if (millis % 86_400_000L == 0) {
                return (millis / 86_400_000L) + "d";
            }
            if (millis % 3_600_000L == 0) {
                return (millis / 3_600_000L) + "h";
            }
            if (millis % 60_000L == 0) {
                return (millis / 60_000L) + "m";
            }
            if (millis % 1_000L == 0) {
                return (millis / 1_000L) + "s";
            }
            return millis + "ms";
        } catch (ArithmeticException overflow) {
            return duration.toString();
        }
    }

    private static Duration parseDuration(String value) {
        String text = value.trim();
        if (text.isEmpty()) {
            throw new IllegalArgumentException("expected a duration");
        }
        Matcher matcher = COMPACT_DURATION.matcher(text);
        if (matcher.matches()) {
            try {
                long amount = Long.parseLong(matcher.group(1));
                return switch (matcher.group(2).toLowerCase(Locale.ROOT)) {
                    case "ms" -> Duration.ofMillis(amount);
                    case "s" -> Duration.ofSeconds(amount);
                    case "m" -> Duration.ofMinutes(amount);
                    case "h" -> Duration.ofHours(amount);
                    case "d" -> Duration.ofDays(amount);
                    default -> throw new IllegalArgumentException("expected a duration");
                };
            } catch (ArithmeticException | NumberFormatException failure) {
                throw new IllegalArgumentException("expected a duration like 30s, 5m or PT30S");
            }
        }
        try {
            return Duration.parse(text);
        } catch (DateTimeParseException failure) {
            throw new IllegalArgumentException("expected a duration like 30s, 5m or PT30S");
        }
    }

    private static long integral(Object raw, long minimum, long maximum) {
        BigDecimal decimal;
        if (raw instanceof BigDecimal value) {
            decimal = value;
        } else if (raw instanceof java.math.BigInteger value) {
            decimal = new BigDecimal(value);
        } else if (raw instanceof Byte
                || raw instanceof Short
                || raw instanceof Integer
                || raw instanceof Long) {
            long value = ((Number) raw).longValue();
            if (value < minimum || value > maximum) {
                throw new IllegalArgumentException("number is out of range");
            }
            return value;
        } else if (raw instanceof Double || raw instanceof Float) {
            double value = ((Number) raw).doubleValue();
            if (!Double.isFinite(value) || value != Math.rint(value)) {
                throw new IllegalArgumentException("expected an integer");
            }
            if (value < minimum || value > maximum) {
                throw new IllegalArgumentException("number is out of range");
            }
            return (long) value;
        } else if (raw instanceof Number number) {
            return integral(BigDecimal.valueOf(number.doubleValue()), minimum, maximum);
        } else {
            try {
                decimal = new BigDecimal(String.valueOf(raw).trim());
            } catch (NumberFormatException failure) {
                throw new IllegalArgumentException("expected a number");
            }
        }
        BigDecimal normalized = decimal.stripTrailingZeros();
        if (normalized.scale() > 0) {
            throw new IllegalArgumentException("expected an integer");
        }
        try {
            return integral(normalized.toBigIntegerExact(), minimum, maximum);
        } catch (ArithmeticException failure) {
            throw new IllegalArgumentException("expected an integer");
        }
    }

    private static long integral(java.math.BigInteger value, long minimum, long maximum) {
        if (value.compareTo(java.math.BigInteger.valueOf(minimum)) < 0
                || value.compareTo(java.math.BigInteger.valueOf(maximum)) > 0) {
            throw new IllegalArgumentException("number is out of range");
        }
        return value.longValueExact();
    }

    private static double decimal(Object raw) {
        double value;
        if (raw instanceof Number number) {
            value = number.doubleValue();
        } else {
            try {
                value = new BigDecimal(String.valueOf(raw).trim()).doubleValue();
            } catch (NumberFormatException failure) {
                throw new IllegalArgumentException("expected a number");
            }
        }
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("expected a finite number");
        }
        return value;
    }

    private static float floatValue(Object raw) {
        double value = decimal(raw);
        if (Math.abs(value) > Float.MAX_VALUE) {
            throw new IllegalArgumentException("number is out of float range");
        }
        return (float) value;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object enumValue(Class<?> type, String value) {
        for (Object constant : ((Class<? extends Enum>) type).getEnumConstants()) {
            if (((Enum) constant).name().equalsIgnoreCase(value)) {
                return constant;
            }
        }
        throw new IllegalArgumentException(
                "expected one of " + java.util.Arrays.toString(type.getEnumConstants()));
    }
}
