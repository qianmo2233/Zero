package dev.akinova.zero.api.item;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Minimal strict JSON codec shared by the item snapshot and persistent-data codecs; avoids a
 * runtime Gson dependency. Integers without a fraction or exponent are parsed as {@link Long} when
 * they fit and as {@link BigInteger} otherwise, so 64-bit persistent values keep their exact value.
 * The parser rejects duplicate object keys, malformed numbers and raw control characters, and caps
 * nesting depth and document size so adversarial input fails as an ordinary data error instead of
 * exhausting the stack.
 */
final class Json {

    /** Maximum nesting depth accepted by the parser; deeper input is a corrupt snapshot. */
    static final int MAX_DEPTH = 64;

    /** Maximum accepted snapshot length in characters; larger input is a corrupt snapshot. */
    static final int MAX_INPUT_LENGTH = 1024 * 1024;

    private Json() {}

    static String write(Object value) {
        StringBuilder output = new StringBuilder();
        writeValue(output, value, 0);
        return output.toString();
    }

    static Object parse(String input) {
        Objects.requireNonNull(input, "input");
        if (input.length() > MAX_INPUT_LENGTH) {
            throw new IllegalArgumentException(
                    "item snapshot exceeds the " + MAX_INPUT_LENGTH + " character limit");
        }
        Parser parser = new Parser(input);
        Object value = parser.value();
        parser.skipWhitespace();
        if (!parser.atEnd()) {
            throw parser.error("trailing content");
        }
        return value;
    }

    private static void writeValue(StringBuilder output, Object value, int depth) {
        if (depth > MAX_DEPTH) {
            throw new IllegalArgumentException("JSON nesting is too deep");
        }
        if (value == null) {
            output.append("null");
        } else if (value instanceof String text) {
            writeString(output, text);
        } else if (value instanceof Number number) {
            if (!isFinite(number)) {
                // NaN/Infinity are not JSON and would make the whole snapshot unreadable, so
                // reject the write instead of storing a broken value (AUD-ITEM-02).
                throw new IllegalArgumentException(
                        "non-finite numbers cannot be written: " + number);
            }
            output.append(number);
        } else if (value instanceof Boolean) {
            output.append(value);
        } else if (value instanceof Map<?, ?> map) {
            output.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!first) {
                    output.append(',');
                }
                first = false;
                writeString(output, String.valueOf(entry.getKey()));
                output.append(':');
                writeValue(output, entry.getValue(), depth + 1);
            }
            output.append('}');
        } else if (value instanceof Iterable<?> values) {
            output.append('[');
            boolean first = true;
            for (Object element : values) {
                if (!first) {
                    output.append(',');
                }
                first = false;
                writeValue(output, element, depth + 1);
            }
            output.append(']');
        } else {
            throw new IllegalArgumentException("Unsupported JSON value: " + value.getClass());
        }
    }

    private static boolean isFinite(Number number) {
        return switch (number) {
            case Float floating -> Float.isFinite(floating);
            case Double floating -> Double.isFinite(floating);
            default -> true;
        };
    }

    private static void writeString(StringBuilder output, String value) {
        output.append('"');
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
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
    }

    private static final class Parser {

        private final String input;
        private int index;
        private int depth;

        Parser(String input) {
            this.input = input;
        }

        Object value() {
            skipWhitespace();
            if (atEnd()) {
                throw error("unexpected end of input");
            }
            char current = input.charAt(index);
            return switch (current) {
                case '{' -> object();
                case '[' -> array();
                case '"' -> string();
                case 't' -> literal("true", Boolean.TRUE);
                case 'f' -> literal("false", Boolean.FALSE);
                case 'n' -> literal("null", null);
                default -> number();
            };
        }

        private Map<String, Object> object() {
            expect('{');
            enter();
            try {
                Map<String, Object> result = new LinkedHashMap<>();
                skipWhitespace();
                if (peek('}')) {
                    index++;
                    return result;
                }
                while (true) {
                    skipWhitespace();
                    String key = string();
                    skipWhitespace();
                    expect(':');
                    Object value = value();
                    if (result.containsKey(key)) {
                        throw error("duplicate object key: " + key);
                    }
                    result.put(key, value);
                    skipWhitespace();
                    if (peek('}')) {
                        index++;
                        return result;
                    }
                    expect(',');
                }
            } finally {
                depth--;
            }
        }

        private List<Object> array() {
            expect('[');
            enter();
            try {
                List<Object> result = new ArrayList<>();
                skipWhitespace();
                if (peek(']')) {
                    index++;
                    return result;
                }
                while (true) {
                    result.add(value());
                    skipWhitespace();
                    if (peek(']')) {
                        index++;
                        return result;
                    }
                    expect(',');
                }
            } finally {
                depth--;
            }
        }

        /**
         * Bounds the recursive descent so hostile/forward-incompatible snapshots fail fast as an
         * {@link IllegalArgumentException} instead of a {@link StackOverflowError}.
         */
        private void enter() {
            if (++depth > MAX_DEPTH) {
                throw error("nesting deeper than " + MAX_DEPTH);
            }
        }

        private String string() {
            expect('"');
            StringBuilder result = new StringBuilder();
            while (!atEnd()) {
                char current = input.charAt(index++);
                if (current == '"') {
                    return result.toString();
                }
                if (current < 0x20) {
                    throw error("raw control character in a string");
                }
                if (current != '\\') {
                    result.append(current);
                    continue;
                }
                if (atEnd()) {
                    throw error("unterminated escape");
                }
                char escaped = input.charAt(index++);
                switch (escaped) {
                    case '"' -> result.append('"');
                    case '\\' -> result.append('\\');
                    case '/' -> result.append('/');
                    case 'b' -> result.append('\b');
                    case 'f' -> result.append('\f');
                    case 'n' -> result.append('\n');
                    case 'r' -> result.append('\r');
                    case 't' -> result.append('\t');
                    case 'u' -> {
                        if (index + 4 > input.length()) {
                            throw error("invalid unicode escape");
                        }
                        int code = 0;
                        for (int offset = 0; offset < 4; offset++) {
                            int digit = Character.digit(input.charAt(index + offset), 16);
                            if (digit < 0) {
                                throw error("invalid unicode escape");
                            }
                            code = code * 16 + digit;
                        }
                        result.append((char) code);
                        index += 4;
                    }
                    default -> throw error("invalid escape");
                }
            }
            throw error("unterminated string");
        }

        private Object number() {
            int start = index;
            if (peek('-')) {
                index++;
            }
            if (atEnd()) {
                throw error("expected a value");
            }
            if (peek('0')) {
                index++;
                if (!atEnd() && isDigit(input.charAt(index))) {
                    throw error("numbers must not have leading zeros");
                }
            } else if (isDigit(input.charAt(index))) {
                while (!atEnd() && isDigit(input.charAt(index))) {
                    index++;
                }
            } else {
                throw error("invalid number");
            }
            boolean integral = true;
            if (!atEnd() && input.charAt(index) == '.') {
                integral = false;
                index++;
                if (atEnd() || !isDigit(input.charAt(index))) {
                    throw error("invalid number");
                }
                while (!atEnd() && isDigit(input.charAt(index))) {
                    index++;
                }
            }
            if (!atEnd() && (input.charAt(index) == 'e' || input.charAt(index) == 'E')) {
                integral = false;
                index++;
                if (!atEnd() && (input.charAt(index) == '+' || input.charAt(index) == '-')) {
                    index++;
                }
                if (atEnd() || !isDigit(input.charAt(index))) {
                    throw error("invalid number");
                }
                while (!atEnd() && isDigit(input.charAt(index))) {
                    index++;
                }
            }
            String text = input.substring(start, index);
            if (integral) {
                BigInteger integer = new BigInteger(text);
                return integer.bitLength() < 64 ? Long.valueOf(integer.longValue()) : integer;
            }
            double value;
            try {
                value = Double.parseDouble(text);
            } catch (NumberFormatException failure) {
                throw error("invalid number");
            }
            if (!Double.isFinite(value)) {
                throw error("number is out of range");
            }
            return Double.valueOf(value);
        }

        private static boolean isDigit(char value) {
            return value >= '0' && value <= '9';
        }

        private Object literal(String text, Object value) {
            if (!input.startsWith(text, index)) {
                throw error("expected " + text);
            }
            index += text.length();
            return value;
        }

        void skipWhitespace() {
            while (!atEnd() && Character.isWhitespace(input.charAt(index))) {
                index++;
            }
        }

        boolean atEnd() {
            return index >= input.length();
        }

        private boolean peek(char expected) {
            return !atEnd() && input.charAt(index) == expected;
        }

        private void expect(char expected) {
            if (!peek(expected)) {
                throw error("expected '" + expected + "'");
            }
            index++;
        }

        IllegalArgumentException error(String message) {
            return new IllegalArgumentException(message + " at " + index);
        }
    }
}
