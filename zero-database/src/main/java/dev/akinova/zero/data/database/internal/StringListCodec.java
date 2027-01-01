package dev.akinova.zero.data.database.internal;

import java.util.ArrayList;
import java.util.List;

/** Minimal JSON string-array codec used for {@code List<String>} columns. */
final class StringListCodec {

    private StringListCodec() {}

    static String encode(List<String> values) {
        StringBuilder result = new StringBuilder("[");
        for (int index = 0; index < values.size(); index++) {
            if (index > 0) {
                result.append(',');
            }
            appendString(result, values.get(index));
        }
        return result.append(']').toString();
    }

    static List<String> decode(String text) {
        Parser parser = new Parser(text);
        parser.skipWhitespace();
        parser.expect('[');
        List<String> values = new ArrayList<>();
        parser.skipWhitespace();
        if (parser.peek(']')) {
            parser.advance();
            parser.skipWhitespace();
            parser.expectEnd();
            return List.copyOf(values);
        }
        while (true) {
            parser.skipWhitespace();
            values.add(parser.string());
            parser.skipWhitespace();
            if (parser.peek(']')) {
                parser.advance();
                break;
            }
            parser.expect(',');
        }
        parser.skipWhitespace();
        parser.expectEnd();
        return List.copyOf(values);
    }

    private static void appendString(StringBuilder result, String value) {
        result.append('"');
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            switch (character) {
                case '"' -> result.append("\\\"");
                case '\\' -> result.append("\\\\");
                case '\b' -> result.append("\\b");
                case '\f' -> result.append("\\f");
                case '\n' -> result.append("\\n");
                case '\r' -> result.append("\\r");
                case '\t' -> result.append("\\t");
                default -> {
                    if (character < 0x20) {
                        result.append(String.format("\\u%04x", (int) character));
                    } else {
                        result.append(character);
                    }
                }
            }
        }
        result.append('"');
    }

    private static final class Parser {

        private final String text;
        private int position;

        private Parser(String text) {
            if (text == null) {
                throw new IllegalArgumentException("list column is null");
            }
            this.text = text;
        }

        private void skipWhitespace() {
            while (position < text.length()
                    && (text.charAt(position) == ' '
                            || text.charAt(position) == '\n'
                            || text.charAt(position) == '\r'
                            || text.charAt(position) == '\t')) {
                position++;
            }
        }

        private boolean peek(char expected) {
            return position < text.length() && text.charAt(position) == expected;
        }

        private void advance() {
            position++;
        }

        private void expect(char expected) {
            if (!peek(expected)) {
                throw invalid();
            }
            position++;
        }

        private void expectEnd() {
            if (position != text.length()) {
                throw invalid();
            }
        }

        private String string() {
            expect('"');
            StringBuilder value = new StringBuilder();
            while (position < text.length()) {
                char character = text.charAt(position++);
                if (character == '"') {
                    return value.toString();
                }
                if (character != '\\') {
                    if (character < 0x20) {
                        throw invalid();
                    }
                    value.append(character);
                    continue;
                }
                if (position >= text.length()) {
                    throw invalid();
                }
                char escaped = text.charAt(position++);
                switch (escaped) {
                    case '"', '\\', '/' -> value.append(escaped);
                    case 'b' -> value.append('\b');
                    case 'f' -> value.append('\f');
                    case 'n' -> value.append('\n');
                    case 'r' -> value.append('\r');
                    case 't' -> value.append('\t');
                    case 'u' -> value.append(unicode());
                    default -> throw invalid();
                }
            }
            throw invalid();
        }

        private char unicode() {
            if (position + 4 > text.length()) {
                throw invalid();
            }
            String digits = text.substring(position, position + 4);
            position += 4;
            try {
                return (char) Integer.parseInt(digits, 16);
            } catch (NumberFormatException failure) {
                throw invalid();
            }
        }

        private static IllegalArgumentException invalid() {
            return new IllegalArgumentException("list column is not a valid JSON string array");
        }
    }
}
