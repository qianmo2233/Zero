package dev.akinova.zero.bukkit.config.internal;

import java.nio.file.Path;
import java.util.List;

/**
 * Writes configuration values back into a YAML document through {@link YamlDocument}, which
 * rewrites only the affected character ranges. Existing comments, indentation, key order and
 * unknown keys are preserved; a missing key is appended with its declared comment.
 */
final class YamlConfigWriter {

    private YamlConfigWriter() {}

    /** One path to write, with its value already rendered as a single-line YAML scalar/list. */
    record EntryValue(String path, String rendered, String comment) {}

    /**
     * Applies every planned value atomically: the document is edited in memory and written once, so
     * a path conflict or an I/O failure leaves the file untouched.
     */
    static void write(Path file, List<EntryValue> entries) {
        YamlDocument document = YamlDocument.read(file);
        document.validate(entries);
        for (EntryValue entry : entries) {
            document.set(entry.path(), entry.rendered(), entry.comment());
        }
        document.write();
    }
}
