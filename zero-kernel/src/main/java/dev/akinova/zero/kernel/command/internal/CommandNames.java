package dev.akinova.zero.kernel.command.internal;

import dev.akinova.zero.kernel.command.annotation.Command;
import dev.akinova.zero.kernel.runtime.Diagnostics;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Canonical names in the command namespace for one activation. */
public record CommandNames(String name, List<String> aliases) {
    private static final Pattern ROOT_NAME = Pattern.compile("[a-z0-9_-]+");

    public CommandNames {
        aliases = List.copyOf(aliases);
    }

    public static CommandNames compile(
            Command root, String location, Diagnostics diagnostics, Set<String> usedRootNames) {
        String name = root.name().trim().toLowerCase(Locale.ROOT);
        if (!ROOT_NAME.matcher(name).matches()) {
            diagnostics.add(
                    ErrorCode.DECLARATION_FAILED, location, "invalid command name: " + root.name());
        }
        List<String> aliases = new ArrayList<>();
        for (String alias : root.aliases()) {
            String normalized = alias.trim().toLowerCase(Locale.ROOT);
            if (!ROOT_NAME.matcher(normalized).matches()) {
                diagnostics.add(ErrorCode.DECLARATION_FAILED, location, "invalid alias: " + alias);
                continue;
            }
            if (normalized.equals(name) || aliases.contains(normalized)) {
                diagnostics.add(ErrorCode.DUPLICATE_ROUTE, location, "duplicate alias: " + alias);
                continue;
            }
            aliases.add(normalized);
        }
        List<String> roots = new ArrayList<>();
        roots.add(name);
        roots.addAll(aliases);
        for (String candidate : roots) {
            if (!usedRootNames.add(candidate)) {
                diagnostics.add(
                        ErrorCode.DUPLICATE_ROUTE,
                        location,
                        "command root or alias is already registered: " + candidate);
            }
        }

        return new CommandNames(name, aliases);
    }
}
