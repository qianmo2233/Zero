package dev.akinova.zero.data.database.internal;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** SQL binding, reading and query-operand normalization for supported entity column types. */
final class SqlValueCodec {

    private SqlValueCodec() {}

    static boolean supported(Class<?> type) {
        return type == String.class
                || type == boolean.class
                || type == Boolean.class
                || type == int.class
                || type == Integer.class
                || type == long.class
                || type == Long.class
                || type == double.class
                || type == Double.class
                || type == float.class
                || type == Float.class
                || type == UUID.class
                || type == List.class
                || type.isEnum();
    }

    static void bind(PreparedStatement statement, int index, Object value, Class<?> type)
            throws SQLException {
        if (value == null) {
            statement.setNull(index, jdbcType(type));
            return;
        }
        if (type == String.class) {
            statement.setString(index, String.valueOf(value));
        } else if (type == boolean.class || type == Boolean.class) {
            statement.setBoolean(index, (Boolean) value);
        } else if (type == int.class || type == Integer.class) {
            statement.setInt(index, ((Number) value).intValue());
        } else if (type == long.class || type == Long.class) {
            statement.setLong(index, ((Number) value).longValue());
        } else if (type == double.class || type == Double.class) {
            statement.setDouble(index, ((Number) value).doubleValue());
        } else if (type == float.class || type == Float.class) {
            statement.setFloat(index, ((Number) value).floatValue());
        } else if (type == UUID.class) {
            statement.setString(index, ((UUID) value).toString());
        } else if (type == List.class) {
            @SuppressWarnings("unchecked")
            List<String> strings = (List<String>) value;
            statement.setString(index, StringListCodec.encode(strings));
        } else if (type.isEnum()) {
            statement.setString(index, ((Enum<?>) value).name());
        } else {
            throw new IllegalArgumentException("unsupported column type: " + type.getSimpleName());
        }
    }

    static Object read(Object raw, Class<?> type) {
        if (raw == null) {
            return null;
        }
        if (type == String.class) {
            return String.valueOf(raw);
        }
        if (type == boolean.class || type == Boolean.class) {
            if (raw instanceof Boolean value) {
                return value;
            }
            if (raw instanceof Number number) {
                return number.intValue() != 0;
            }
            String text = String.valueOf(raw).toLowerCase(Locale.ROOT);
            if (text.equals("true")
                    || text.equals("1")
                    || text.equals("yes")
                    || text.equals("on")) {
                return Boolean.TRUE;
            }
            if (text.equals("false")
                    || text.equals("0")
                    || text.equals("no")
                    || text.equals("off")) {
                return Boolean.FALSE;
            }
            throw new IllegalArgumentException("stored value is not a boolean");
        }
        if (type == int.class || type == Integer.class) {
            return Integer.valueOf((int) exactLong(raw, Integer.MIN_VALUE, Integer.MAX_VALUE));
        }
        if (type == long.class || type == Long.class) {
            return Long.valueOf(exactLong(raw, Long.MIN_VALUE, Long.MAX_VALUE));
        }
        if (type == double.class || type == Double.class) {
            return Double.valueOf(decimal(raw));
        }
        if (type == float.class || type == Float.class) {
            float value = (float) decimal(raw);
            if (!Float.isFinite(value)) {
                throw new IllegalArgumentException("stored value is not finite");
            }
            return Float.valueOf(value);
        }
        if (type == UUID.class) {
            if (raw instanceof UUID value) {
                return value;
            }
            return UUID.fromString(String.valueOf(raw).trim());
        }
        if (type == List.class) {
            if (raw instanceof List<?> list) {
                List<String> values = new ArrayList<>(list.size());
                for (Object element : list) {
                    values.add(String.valueOf(element));
                }
                return List.copyOf(values);
            }
            return StringListCodec.decode(String.valueOf(raw));
        }
        if (type.isEnum()) {
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object value = enumValue((Class) type, String.valueOf(raw));
            return value;
        }
        throw new IllegalArgumentException("unsupported column type: " + type.getSimpleName());
    }

    /** Normalizes a query operand to the stored representation for the declared column type. */
    static Object queryOperand(Object raw, Class<?> type) {
        if (raw == null) {
            throw new IllegalArgumentException("null operands use isNull() or isNotNull()");
        }
        if (type == List.class) {
            throw new IllegalArgumentException("list columns cannot be filtered or ordered");
        }
        if (type == String.class) {
            if (raw instanceof Iterable<?> || raw instanceof java.util.Map<?, ?>) {
                throw new IllegalArgumentException("expected a scalar");
            }
            return String.valueOf(raw);
        }
        if (type == boolean.class || type == Boolean.class) {
            if (raw instanceof Boolean value) {
                return value;
            }
            if (raw instanceof String text) {
                return SqlValueCodec.read(text, Boolean.class);
            }
            throw new IllegalArgumentException("expected a boolean");
        }
        if (type == int.class || type == Integer.class) {
            if (!(raw instanceof Number number)) {
                throw new IllegalArgumentException("expected an integer number");
            }
            return Integer.valueOf((int) exactLong(number, Integer.MIN_VALUE, Integer.MAX_VALUE));
        }
        if (type == long.class || type == Long.class) {
            if (!(raw instanceof Number number)) {
                throw new IllegalArgumentException("expected an integer number");
            }
            return Long.valueOf(exactLong(number, Long.MIN_VALUE, Long.MAX_VALUE));
        }
        if (type == double.class || type == Double.class) {
            if (!(raw instanceof Number number)) {
                throw new IllegalArgumentException("expected a number");
            }
            double value = number.doubleValue();
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("number must be finite");
            }
            return Double.valueOf(value);
        }
        if (type == float.class || type == Float.class) {
            if (!(raw instanceof Number number)) {
                throw new IllegalArgumentException("expected a number");
            }
            float value = number.floatValue();
            if (!Float.isFinite(value)) {
                throw new IllegalArgumentException("number must be finite");
            }
            return Float.valueOf(value);
        }
        if (type == UUID.class) {
            if (raw instanceof UUID value) {
                return value;
            }
            if (raw instanceof String text) {
                try {
                    return UUID.fromString(text.trim());
                } catch (IllegalArgumentException failure) {
                    throw new IllegalArgumentException("expected a UUID");
                }
            }
            throw new IllegalArgumentException("expected a UUID");
        }
        if (type.isEnum()) {
            if (type.isInstance(raw)) {
                return raw;
            }
            if (raw instanceof String text) {
                @SuppressWarnings({"unchecked", "rawtypes"})
                Object value = enumValue((Class) type, text);
                return value;
            }
            throw new IllegalArgumentException("expected an enum name");
        }
        throw new IllegalArgumentException("unsupported column type: " + type.getSimpleName());
    }

    private static int jdbcType(Class<?> type) {
        if (type == String.class || type == UUID.class || type.isEnum() || type == List.class) {
            return Types.VARCHAR;
        }
        if (type == boolean.class || type == Boolean.class) {
            return Types.BOOLEAN;
        }
        if (type == int.class || type == Integer.class) {
            return Types.INTEGER;
        }
        if (type == long.class || type == Long.class) {
            return Types.BIGINT;
        }
        if (type == float.class || type == Float.class) {
            return Types.REAL;
        }
        return Types.DOUBLE;
    }

    private static long exactLong(Object raw, long minimum, long maximum) {
        BigInteger integer;
        if (raw instanceof BigInteger value) {
            integer = value;
        } else if (raw instanceof BigDecimal value) {
            try {
                integer = value.toBigIntegerExact();
            } catch (ArithmeticException failure) {
                throw new IllegalArgumentException("expected an integral number");
            }
        } else if (raw instanceof Byte
                || raw instanceof Short
                || raw instanceof Integer
                || raw instanceof Long) {
            integer = BigInteger.valueOf(((Number) raw).longValue());
        } else if (raw instanceof Number value) {
            double number = value.doubleValue();
            if (!Double.isFinite(number) || number != Math.rint(number)) {
                throw new IllegalArgumentException("expected an integral number");
            }
            if (number < Long.MIN_VALUE || number > Long.MAX_VALUE) {
                throw new IllegalArgumentException("number is out of range");
            }
            integer = BigInteger.valueOf((long) number);
        } else {
            try {
                integer = new BigInteger(String.valueOf(raw).trim());
            } catch (NumberFormatException failure) {
                throw new IllegalArgumentException("expected an integral number");
            }
        }
        if (integer.compareTo(BigInteger.valueOf(minimum)) < 0
                || integer.compareTo(BigInteger.valueOf(maximum)) > 0) {
            throw new IllegalArgumentException("number is out of range");
        }
        return integer.longValue();
    }

    private static double decimal(Object raw) {
        Number number;
        if (raw instanceof Number parsed) {
            number = parsed;
        } else {
            try {
                number = Double.valueOf(String.valueOf(raw).trim());
            } catch (NumberFormatException failure) {
                throw new IllegalArgumentException("stored value is not a number");
            }
        }
        double value = number.doubleValue();
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("stored value is not finite");
        }
        return value;
    }

    private static Object enumValue(Class<?> type, String text) {
        for (Object constant : type.getEnumConstants()) {
            if (((Enum<?>) constant).name().equals(text)) {
                return constant;
            }
        }
        throw new IllegalArgumentException(
                "unknown " + type.getSimpleName() + " constant: " + text);
    }
}
