package dev.akinova.zero.data.internal;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Strict conversion between the JSON/YAML scalar shapes and the declared column types, plus the
 * comparison and query-shape rules shared by the store metadata and the query matcher.
 *
 * <p>Integral columns accept only exactly-integral numbers that fit the target range: fractional
 * values and out-of-range literals are conversion errors instead of silent truncation or wrapping.
 * Floating-point columns reject non-finite values so a {@code NaN} can never reach a file.
 */
final class ValueCodec {

    private ValueCodec() {}

    /** Converts a stored or supplied value to the declared field type. */
    static Object convert(Object raw, Class<?> target) {
        if (raw == null) {
            if (target.isPrimitive()) {
                throw new IllegalArgumentException("null is not allowed for " + target.getName());
            }
            return null;
        }
        if (target == String.class) {
            if (raw instanceof Map<?, ?> || raw instanceof Iterable<?>) {
                throw new IllegalArgumentException("expected a string");
            }
            return String.valueOf(raw);
        }
        if (target == boolean.class || target == Boolean.class) {
            if (raw instanceof Boolean value) {
                return value;
            }
            String text = String.valueOf(raw).toLowerCase(Locale.ROOT);
            if (text.equals("true") || text.equals("yes") || text.equals("on")) {
                return Boolean.TRUE;
            }
            if (text.equals("false") || text.equals("no") || text.equals("off")) {
                return Boolean.FALSE;
            }
            throw new IllegalArgumentException("expected a boolean");
        }
        if (target == int.class || target == Integer.class) {
            return Integer.valueOf((int) integral(raw, Integer.MIN_VALUE, Integer.MAX_VALUE));
        }
        if (target == long.class || target == Long.class) {
            return Long.valueOf(integral(raw, Long.MIN_VALUE, Long.MAX_VALUE));
        }
        if (target == double.class || target == Double.class) {
            return Double.valueOf(finiteDouble(raw));
        }
        if (target == float.class || target == Float.class) {
            return Float.valueOf(finiteFloat(raw));
        }
        if (target == UUID.class) {
            try {
                return UUID.fromString(String.valueOf(raw).trim());
            } catch (IllegalArgumentException failure) {
                throw new IllegalArgumentException("expected a UUID");
            }
        }
        if (target == List.class) {
            if (!(raw instanceof List<?> list)) {
                throw new IllegalArgumentException("expected a list");
            }
            List<String> values = new ArrayList<>(list.size());
            for (Object element : list) {
                if (element instanceof Map<?, ?> || element instanceof List<?>) {
                    throw new IllegalArgumentException("list elements must be scalars");
                }
                values.add(String.valueOf(element));
            }
            return List.copyOf(values);
        }
        if (target.isEnum()) {
            return enumValue(target, String.valueOf(raw));
        }
        throw new IllegalArgumentException("unsupported type: " + target.getSimpleName());
    }

    /** Normalizes a value to the plain shape written to JSON. */
    static Object normalize(Object value) {
        if (value instanceof Enum<?> constant) {
            return constant.name();
        }
        if (value instanceof UUID uuid) {
            return uuid.toString();
        }
        if (value instanceof Double number && !Double.isFinite(number)) {
            throw new IllegalArgumentException("non-finite numbers cannot be stored");
        }
        if (value instanceof Float number && !Float.isFinite(number)) {
            throw new IllegalArgumentException("non-finite numbers cannot be stored");
        }
        if (value instanceof List<?> list) {
            List<String> values = new ArrayList<>(list.size());
            for (Object element : list) {
                if (element instanceof Double number && !Double.isFinite(number)) {
                    throw new IllegalArgumentException("non-finite numbers cannot be stored");
                }
                values.add(String.valueOf(element));
            }
            return values;
        }
        return value;
    }

    /** Orders two values: enums by constant name, numbers numerically, otherwise naturally. */
    static int compare(Object left, Object right) {
        if (left == right) {
            return 0;
        }
        if (left == null) {
            return 1;
        }
        if (right == null) {
            return -1;
        }
        if (left instanceof Enum<?> leftEnum && right instanceof Enum<?> rightEnum) {
            return leftEnum.name().compareTo(rightEnum.name());
        }
        if (left instanceof Comparable<?> comparable && left.getClass().isInstance(right)) {
            @SuppressWarnings("unchecked")
            Comparable<Object> cast = (Comparable<Object>) comparable;
            return cast.compareTo(right);
        }
        return String.valueOf(left).compareTo(String.valueOf(right));
    }

    /** Comparator used for enum-name ordering without unchecked casts at call sites. */
    static <E extends Enum<E>> Comparator<E> enumComparator() {
        return Comparator.comparing(Enum::name);
    }

    /**
     * Validates one query value against a column type before any comparison happens. A {@code null}
     * value is always accepted (it means IS NULL equality). A fractional number for an integral
     * column is accepted here and simply never matches; a value of a completely different shape is
     * reported as an invalid query.
     */
    static void validateQueryValue(Class<?> type, Object value) {
        if (value == null) {
            return;
        }
        if (isIntegral(type)) {
            if (!(value instanceof Number number)) {
                throw new IllegalArgumentException("expected a number");
            }
            if (isIntegral(number)) {
                integral(number, lowerBound(type), upperBound(type));
            }
            return;
        }
        if (isDecimal(type)) {
            if (!(value instanceof Number number)) {
                throw new IllegalArgumentException("expected a number");
            }
            if (number.doubleValue() == Double.POSITIVE_INFINITY) {
                throw new IllegalArgumentException("number is out of range");
            }
            return;
        }
        if (type == String.class) {
            if (value instanceof Iterable<?> || value instanceof java.util.Map<?, ?>) {
                throw new IllegalArgumentException("expected a scalar");
            }
            return;
        }
        if (type == boolean.class || type == Boolean.class) {
            if (!(value instanceof Boolean) && !(value instanceof String)) {
                throw new IllegalArgumentException("expected a boolean");
            }
            return;
        }
        if (type == UUID.class) {
            if (!(value instanceof UUID) && !(value instanceof String)) {
                throw new IllegalArgumentException("expected a UUID");
            }
            return;
        }
        if (type == List.class) {
            if (!(value instanceof List<?>)) {
                throw new IllegalArgumentException("expected a list");
            }
            return;
        }
        if (type.isEnum()) {
            if (value instanceof Enum<?> constant && type.isInstance(constant)) {
                return;
            }
            if (value instanceof String text) {
                enumValue(type, text);
                return;
            }
            throw new IllegalArgumentException("expected an enum name");
        }
    }

    static boolean isIntegral(Class<?> type) {
        return type == int.class
                || type == Integer.class
                || type == long.class
                || type == Long.class;
    }

    static boolean isDecimal(Class<?> type) {
        return type == double.class
                || type == Double.class
                || type == float.class
                || type == Float.class;
    }

    /** Converts a raw identifier to the exact declared id type, rejecting out-of-range values. */
    static Object idFrom(Object raw, Class<?> idType) {
        if (raw == null) {
            throw new IllegalArgumentException("entity snapshot has no id");
        }
        if (idType == Long.class) {
            if (raw instanceof Number number) {
                if (number instanceof BigInteger integer) {
                    if (integer.bitLength() >= 64) {
                        throw new IllegalArgumentException("entity id is out of range");
                    }
                    return Long.valueOf(integer.longValueExact());
                }
                if (isIntegral(number)) {
                    return Long.valueOf(integral(number, Long.MIN_VALUE, Long.MAX_VALUE));
                }
                throw new IllegalArgumentException("entity id must be an integer");
            }
            try {
                return Long.valueOf(Long.parseLong(String.valueOf(raw)));
            } catch (NumberFormatException failure) {
                throw new IllegalArgumentException("entity id must be a number");
            }
        }
        return String.valueOf(raw);
    }

    private static long lowerBound(Class<?> type) {
        return type == int.class || type == Integer.class ? Integer.MIN_VALUE : Long.MIN_VALUE;
    }

    private static long upperBound(Class<?> type) {
        return type == int.class || type == Integer.class ? Integer.MAX_VALUE : Long.MAX_VALUE;
    }

    private static long integral(Object raw, long minimum, long maximum) {
        if (raw instanceof BigInteger integer) {
            return integral(integer, minimum, maximum);
        }
        if (raw instanceof BigDecimal decimal) {
            return integral(decimal, minimum, maximum);
        }
        if (raw instanceof Long
                || raw instanceof Integer
                || raw instanceof Short
                || raw instanceof Byte) {
            long value = ((Number) raw).longValue();
            if (value < minimum || value > maximum) {
                throw new IllegalArgumentException("number is out of range");
            }
            return value;
        }
        if (raw instanceof Double || raw instanceof Float) {
            double value = ((Number) raw).doubleValue();
            if (!Double.isFinite(value) || value != Math.rint(value)) {
                throw new IllegalArgumentException("expected an integer");
            }
            if (value < minimum || value > maximum) {
                throw new IllegalArgumentException("number is out of range");
            }
            return (long) value;
        }
        if (raw instanceof Number number) {
            return integral(number.longValue(), minimum, maximum);
        }
        return integral(String.valueOf(raw), minimum, maximum);
    }

    private static long integral(BigInteger integer, long minimum, long maximum) {
        if (integer.compareTo(BigInteger.valueOf(minimum)) < 0
                || integer.compareTo(BigInteger.valueOf(maximum)) > 0) {
            throw new IllegalArgumentException("number is out of range");
        }
        return integer.longValueExact();
    }

    private static long integral(BigDecimal decimal, long minimum, long maximum) {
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

    private static long integral(String raw, long minimum, long maximum) {
        BigDecimal decimal;
        try {
            decimal = new BigDecimal(raw.trim());
        } catch (NumberFormatException failure) {
            throw new IllegalArgumentException("expected a number");
        }
        return integral(decimal, minimum, maximum);
    }

    private static double finiteDouble(Object raw) {
        double value;
        if (raw instanceof Number number) {
            value = number.doubleValue();
        } else {
            try {
                value = Double.parseDouble(String.valueOf(raw).trim());
            } catch (NumberFormatException failure) {
                throw new IllegalArgumentException("expected a number");
            }
        }
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("expected a finite number");
        }
        return value;
    }

    private static float finiteFloat(Object raw) {
        double value = finiteDouble(raw);
        if (Math.abs(value) > Float.MAX_VALUE) {
            throw new IllegalArgumentException("number is out of float range");
        }
        return (float) value;
    }

    private static boolean isIntegral(Number number) {
        if (number instanceof BigInteger
                || number instanceof Long
                || number instanceof Integer
                || number instanceof Short
                || number instanceof Byte) {
            return true;
        }
        if (number instanceof BigDecimal decimal) {
            return decimal.stripTrailingZeros().scale() <= 0;
        }
        double value = number.doubleValue();
        return Double.isFinite(value) && value == Math.rint(value);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object enumValue(Class<?> target, String value) {
        for (Object constant : ((Class<? extends Enum>) target).getEnumConstants()) {
            if (((Enum) constant).name().equalsIgnoreCase(value)) {
                return constant;
            }
        }
        throw new IllegalArgumentException("unknown enum value: " + value);
    }
}
