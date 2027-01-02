package dev.akinova.zero.kernel.config.internal;

import dev.akinova.zero.kernel.runtime.Diagnostic;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Paths in declaration order for one configuration model. */
public final class ConfigPaths {
    private static final Pattern PATH = Pattern.compile("[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)*+");
    private final Set<String> paths = new LinkedHashSet<>();
    private final String source;

    public ConfigPaths(String source) {
        this.source = source;
    }

    /** Returns a diagnostic if the path cannot be registered. */
    public Diagnostic add(String path) {
        if (!PATH.matcher(path).matches()) {
            return new Diagnostic(
                    ErrorCode.CONFIG_VALIDATION_FAILED, source + ":" + path, "invalid entry path");
        }
        if (!paths.add(path)) {
            return new Diagnostic(
                    ErrorCode.CONFIG_DUPLICATE_KEY, source + ":" + path, "entry declared twice");
        }
        return null;
    }

    /** Report parent collisions after all fields, even when the child was declared first. */
    public void checkParents(List<Diagnostic> errors) {
        for (String parent : paths) {
            String prefix = parent + ".";
            for (String child : paths) {
                if (child.startsWith(prefix)) {
                    errors.add(
                            new Diagnostic(
                                    ErrorCode.CONFIG_DUPLICATE_KEY,
                                    source + ":" + parent,
                                    "entry path is both a value and the parent of '"
                                            + child
                                            + "'"));
                }
            }
        }
    }
}
