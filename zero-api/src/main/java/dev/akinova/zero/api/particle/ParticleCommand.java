package dev.akinova.zero.api.particle;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.bukkit.Location;
import org.bukkit.Particle;

/** Reads one Java Edition particle command. No command source, permission checks or dispatch. */
final class ParticleCommand {
    private final String input;
    private int cursor;

    private ParticleCommand(String input) {
        Objects.requireNonNull(input, "command");
        if (input.length() > 32768
                || input.chars().anyMatch(ch -> Character.isISOControl(ch) && ch != '\t'))
            throw new IllegalArgumentException(
                    "Expected a single particle command (at most 32768 characters)");
        this.input = input.strip();
    }

    static Shape parse(String command) {
        ParticleCommand parser = new ParticleCommand(command);
        try {
            return parser.read();
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "Invalid particle command at character "
                            + parser.cursor
                            + ": "
                            + e.getMessage(),
                    e);
        }
    }

    private Shape read() {
        take('/');
        String verb = word();
        if (!verb.equals("particle") && !verb.equals("minecraft:particle"))
            throw new IllegalArgumentException("Expected /particle");
        spaces();
        int start = cursor;
        while (more() && !Character.isWhitespace(peek()) && peek() != '{') cursor++;
        String name = input.substring(start, cursor);
        String key = name.indexOf(':') < 0 ? "minecraft:" + name : name;
        Particle particle = null;
        for (Particle candidate : Particle.values()) {
            if (candidate.getKey().toString().equals(key)) {
                particle = candidate;
                break;
            }
        }
        if (particle == null) throw new IllegalArgumentException("Unknown particle '" + name + "'");
        Map<String, Object> fields = take('{') ? compound(0, false) : new LinkedHashMap<>();
        Object data = ParticleOptions.decode(particle, fields);
        if (!fields.isEmpty())
            throw new IllegalArgumentException(
                    "Unexpected option " + fields.keySet().iterator().next());
        if (more() && !Character.isWhitespace(peek()))
            throw new IllegalArgumentException("Expected a space after particle options");
        Coordinates position = null, delta = null;
        int count = 0;
        double speed = 0;
        boolean force = false;
        String audience = null;
        if (more()) position = coordinates(true);
        if (more()) {
            delta = coordinates(false);
            speed = number(word());
            if (speed < 0 || speed > Float.MAX_VALUE)
                throw new IllegalArgumentException("Invalid speed");
            count = Integer.parseInt(word());
            if (count < 0 || count > 65536)
                throw new IllegalArgumentException("Count must be 0 to 65536");
        }
        if (more()) {
            force =
                    switch (word()) {
                        case "normal" -> false;
                        case "force" -> true;
                        default -> throw new IllegalArgumentException("Expected normal or force");
                    };
            if (more()) {
                spaces();
                audience = input.substring(cursor);
                if (!validAudience(audience))
                    throw new IllegalArgumentException(
                            "Expected one player selector or player name");
                cursor = input.length();
            }
        }
        return Shape.command(particle, data, position, delta, speed, count, force, audience);
    }

    private static boolean validAudience(String selector) {
        if (!selector.startsWith("@"))
            return selector.matches(
                    "[A-Za-z0-9_]{1,16}|[a-fA-F0-9]{8}(?:-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}");
        if (selector.length() < 2 || "apsre".indexOf(selector.charAt(1)) < 0) return false;
        if (selector.length() == 2) return selector.charAt(1) != 'e';
        if (selector.charAt(2) != '[' || !selector.endsWith("]")) return false;
        int depth = 0;
        char quote = 0;
        for (int i = 2; i < selector.length(); i++) {
            char ch = selector.charAt(i);
            if (quote != 0) {
                if (ch == '\\') i++;
                else if (ch == quote) quote = 0;
            } else if (ch == '\'' || ch == '"') quote = ch;
            else if (ch == '[') depth++;
            else if (ch == ']' && --depth == 0) return i == selector.length() - 1;
        }
        return false;
    }

    private Coordinates coordinates(boolean center) {
        String x = word(), y = word(), z = word();
        boolean local = x.startsWith("^");
        if (local != y.startsWith("^") || local != z.startsWith("^"))
            throw new IllegalArgumentException("Local coordinates require three ^ values");
        return new Coordinates(axis(x, center), axis(y, false), axis(z, center), local);
    }

    private static Axis axis(String token, boolean center) {
        boolean relative = token.startsWith("~") || token.startsWith("^");
        String raw = relative ? token.substring(1) : token;
        double value = relative && raw.isEmpty() ? 0 : number(raw);
        if (center && !relative && !raw.contains(".")) value += 0.5;
        return new Axis(relative, value);
    }

    private static double number(String value) {
        if (!value.matches("-?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)"))
            throw new IllegalArgumentException("Expected number, got '" + value + "'");
        double parsed = Double.parseDouble(value);
        if (!Double.isFinite(parsed)) throw new IllegalArgumentException("Non-finite coordinate");
        return parsed;
    }

    record Axis(boolean relative, double value) {
        double resolve(double origin) {
            return relative ? origin + value : value;
        }
    }

    record Coordinates(Axis x, Axis y, Axis z, boolean local) {
        Location resolve(Location origin) {
            Location result = origin.clone();
            if (local) {
                double yaw = Math.toRadians(origin.getYaw()),
                        pitch = Math.toRadians(origin.getPitch());
                double forward = z.value * Math.cos(pitch) + y.value * Math.sin(pitch);
                return result.add(
                        x.value * Math.cos(yaw) - forward * Math.sin(yaw),
                        y.value * Math.cos(pitch) - z.value * Math.sin(pitch),
                        x.value * Math.sin(yaw) + forward * Math.cos(yaw));
            }
            result.setX(x.resolve(origin.getX()));
            result.setY(y.resolve(origin.getY()));
            result.setZ(z.resolve(origin.getZ()));
            return result;
        }
    }

    private boolean more() {
        return cursor < input.length();
    }

    private char peek() {
        return more() ? input.charAt(cursor) : 0;
    }

    private void spaces() {
        while (Character.isWhitespace(peek())) cursor++;
    }

    private boolean take(char ch) {
        if (peek() != ch) return false;
        cursor++;
        return true;
    }

    private void expect(char ch) {
        spaces();
        if (!take(ch)) throw new IllegalArgumentException("Expected '" + ch + "'");
        spaces();
    }

    private String word() {
        spaces();
        int start = cursor;
        while (more() && !Character.isWhitespace(peek())) cursor++;
        if (start == cursor) throw new IllegalArgumentException("Missing argument");
        return input.substring(start, cursor);
    }

    private Map<String, Object> compound(int depth, boolean rawValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        spaces();
        while (!take('}')) {
            String key = literal(true);
            expect(':');
            int start = cursor;
            Object parsed = value(depth + 1, key.equals("components"));
            if (map.putIfAbsent(key, rawValues ? input.substring(start, cursor) : parsed) != null)
                throw new IllegalArgumentException("Duplicate option " + key);
            spaces();
            if (take('}')) break;
            expect(',');
        }
        return map;
    }

    private Object value(int depth, boolean rawValues) {
        if (depth > 16) throw new IllegalArgumentException("Particle options nested too deeply");
        if (take('{')) return compound(depth, rawValues);
        if (take('[')) {
            List<Object> list = new ArrayList<>();
            spaces();
            if (input.startsWith("I;", cursor)
                    || input.startsWith("B;", cursor)
                    || input.startsWith("L;", cursor)) {
                cursor += 2;
                spaces();
            }
            while (!take(']')) {
                list.add(value(depth + 1, false));
                spaces();
                if (take(']')) break;
                expect(',');
            }
            return list;
        }
        return literal(false);
    }

    private String literal(boolean key) {
        char quote = peek();
        if (quote == '\'' || quote == '"') {
            cursor++;
            StringBuilder text = new StringBuilder();
            while (more()) {
                char ch = input.charAt(cursor++);
                if (ch == quote) return text.toString();
                if (ch == '\\') {
                    if (!more() || (peek() != quote && peek() != '\\'))
                        throw new IllegalArgumentException("Invalid escape");
                    ch = input.charAt(cursor++);
                }
                text.append(ch);
            }
            throw new IllegalArgumentException("Unterminated string");
        }
        int start = cursor;
        while (more()
                && !Character.isWhitespace(peek())
                && "{}[],\"'".indexOf(peek()) < 0
                && (!key || peek() != ':')) cursor++;
        if (cursor == start) throw new IllegalArgumentException("Expected option value");
        return input.substring(start, cursor);
    }
}
