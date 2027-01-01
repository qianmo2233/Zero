package dev.akinova.zero.data.internal;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal strict JSON codec for the data store; avoids a runtime Gson dependency. The item slice
 * keeps an equivalent copy because a public type or a cross-slice {@code .internal} import is
 * forbidden.
 *
 * <p>Integers without a fraction or an exponent are parsed as {@link Long} when they fit and as
 * {@link BigInteger} otherwise, so 64-bit identifiers and counters keep their exact value. The
 * parser is strict about the JSON grammar, rejects duplicate object keys and caps the nesting depth
 * and the document size so adversarial input is reported as a normal corrupt-file error instead of
 * exhausting the stack.
 */
final class Json {

    /** Maximum nesting depth of arrays and objects accepted by the parser and the writer. */
    static final int MAX_DEPTH = 256;

    /** Maximum size of one encoded document; larger tables are rejected before any allocation. */
    static final int MAX_DOCUMENT_CHARS = 64 * 1024 * 1024;

    private Json() {}

    static String write(Object value) {
        StringBuilder output = new StringBuilder();
        writeValue(output, value, 0);
        if (output.length() > MAX_DOCUMENT_CHARS) {
            throw new IllegalArgumentException("JSON document is too large");
        }
        return output.toString();
    }

    static Object parse(String input) {
        if (input.length() > MAX_DOCUMENT_CHARS) {
            throw new IllegalArgumentException("JSON document is too large");
        }
        Parser parser = new Parser(input);
        Object value = parser.value(0);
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
        } else if (value instanceof Double || value instanceof Float) {
            double number = ((Number) value).doubleValue();
            if (!Double.isFinite(number)) {
                throw new IllegalArgumentException("non-finite numbers cannot be written as JSON");
            }
            output.append(value);
        } else if (value instanceof Number || value instanceof Boolean) {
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

        Parser(String input) {
            this.input = input;
        }

        Object value(int depth) {
            if (depth > MAX_DEPTH) {
                throw error("JSON nesting is too deep");
            }
            skipWhitespace();
            if (atEnd()) {
                throw error("unexpected end of input");
            }
            char current = input.charAt(index);
            return switch (current) {
                case '{' -> object(depth);
                case '[' -> array(depth);
                case '"' -> string();
                case 't' -> literal("true", Boolean.TRUE);
                case 'f' -> literal("false", Boolean.FALSE);
                case 'n' -> literal("null", null);
                default -> number();
            };
        }

        private Map<String, Object> object(int depth) {
            expect('{');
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
                Object value = value(depth + 1);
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
        }

        private List<Object> array(int depth) {
            expect('[');
            List<Object> result = new ArrayList<>();
            skipWhitespace();
            if (peek(']')) {
                index++;
                return result;
            }
            while (true) {
                result.add(value(depth + 1));
                skipWhitespace();
                if (peek(']')) {
                    index++;
                    return result;
                }
                expect(',');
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
                if (integer.bitLength() < 64) {
                    return Long.valueOf(integer.longValue());
                }
                return integer;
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

        private Object literal(String text, Object value) {
            if (!input.startsWith(text, index)) {
                throw error("expected " + text);
            }
            index += text.length();
            return value;
        }

        private static boolean isDigit(char value) {
            return value >= '0' && value <= '9';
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
