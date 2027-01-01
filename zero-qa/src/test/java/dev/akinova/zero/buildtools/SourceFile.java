package dev.akinova.zero.buildtools;

import java.nio.file.Path;
import java.util.List;

/** One Java source file participating in the structure report and the source-rule gate. */
public record SourceFile(
        String module,
        String relativePath,
        Path path,
        String packageName,
        List<String> lines,
        String strippedText) {

    public int lineCount() {
        return lines.size();
    }

    public String source() {
        return String.join("\n", lines);
    }
}
