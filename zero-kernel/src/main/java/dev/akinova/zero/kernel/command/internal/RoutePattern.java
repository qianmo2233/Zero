package dev.akinova.zero.kernel.command.internal;

import dev.akinova.zero.kernel.runtime.Diagnostics;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Route syntax shared by command matching and completion, before sender or value binding. */
public record RoutePattern(List<Segment> segments, String path, int literalCount) {
    private static final Pattern LITERAL = Pattern.compile("[A-Za-z0-9_-]+");
    private static final Pattern REQUIRED_ARGUMENT =
            Pattern.compile("<([A-Za-z0-9_-]+)(\\.\\.\\.)?>");
    private static final Pattern OPTIONAL_ARGUMENT =
            Pattern.compile("\\[([A-Za-z0-9_-]+)(\\.\\.\\.)?\\]");

    public RoutePattern {
        segments = List.copyOf(segments);
    }

    /** Arguments are indexed in route order, independent of the Java parameter order. */
    public record Segment(
            String literal, String name, int specIndex, boolean optional, boolean greedy) {}

    public record Match(List<List<String>> captured, int score) {}

    public static RoutePattern compile(String format, String location, Diagnostics diagnostics) {
        String trimmed = format.trim();
        if (trimmed.isEmpty()) {
            return new RoutePattern(List.of(), "", 0);
        }
        List<Segment> tokens = new ArrayList<>();
        Set<String> names = new HashSet<>();
        boolean seenOptional = false;
        boolean seenGreedy = false;
        for (String raw : trimmed.split("\\s+")) {
            Matcher required = REQUIRED_ARGUMENT.matcher(raw);
            Matcher optional = OPTIONAL_ARGUMENT.matcher(raw);
            Segment token;
            if (required.matches()) {
                token =
                        new Segment(
                                null,
                                required.group(1),
                                names.size(),
                                false,
                                required.group(2) != null);
            } else if (optional.matches()) {
                token =
                        new Segment(
                                null,
                                optional.group(1),
                                names.size(),
                                true,
                                optional.group(2) != null);
            } else if (LITERAL.matcher(raw).matches()) {
                token = new Segment(raw.toLowerCase(Locale.ROOT), null, -1, false, false);
            } else {
                diagnostics.add(
                        ErrorCode.INVALID_ARGUMENT, location, "invalid route token: " + raw);
                return null;
            }
            if (token.literal() != null) {
                if (!names.isEmpty()) {
                    diagnostics.add(
                            ErrorCode.INVALID_ARGUMENT,
                            location,
                            "literal '" + raw + "' cannot follow an argument");
                    return null;
                }
            } else {
                if (seenGreedy) {
                    diagnostics.add(
                            ErrorCode.INVALID_ARGUMENT,
                            location,
                            "the greedy argument must be last");
                    return null;
                }
                if (!token.optional() && seenOptional) {
                    diagnostics.add(
                            ErrorCode.INVALID_ARGUMENT,
                            location,
                            "required argument '" + raw + "' cannot follow an optional argument");
                    return null;
                }
                if (!names.add(token.name())) {
                    diagnostics.add(
                            ErrorCode.INVALID_ARGUMENT,
                            location,
                            "duplicate argument name: " + token.name());
                    return null;
                }
                seenOptional |= token.optional();
                seenGreedy |= token.greedy();
            }
            tokens.add(token);
        }
        int literals = tokens.size() - names.size();
        String path =
                tokens.stream()
                        .limit(literals)
                        .map(Segment::literal)
                        .collect(Collectors.joining(" "));
        return new RoutePattern(tokens, path, literals);
    }

    /** Returns null for a mismatch. Omitted optional arguments retain their capture slot. */
    public Match match(List<String> raw) {
        if (raw.size() < literalCount) return null;
        for (int i = 0; i < literalCount; i++) {
            if (!segments.get(i).literal().equalsIgnoreCase(raw.get(i))) return null;
        }
        List<List<String>> captured = new ArrayList<>(segments.size() - literalCount);
        int index = literalCount;
        for (int i = literalCount; i < segments.size(); i++) {
            Segment segment = segments.get(i);
            if (index == raw.size()) {
                if (!segment.optional()) return null;
                captured.add(List.of());
            } else if (segment.greedy()) {
                captured.add(List.copyOf(raw.subList(index, raw.size())));
                index = raw.size();
            } else {
                captured.add(List.of(raw.get(index++)));
            }
        }
        if (index != raw.size()) return null;
        return new Match(List.copyOf(captured), literalCount * 100 + (index - literalCount));
    }
}
