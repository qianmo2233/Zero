package dev.akinova.zero.bukkit.config.internal;

import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.Mark;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.Tag;

/**
 * Line-preserving YAML document used by the configuration writer. It composes the file with
 * SnakeYAML to learn the exact character range of every key and value, then rewrites only those
 * ranges. Existing comments, key order, indentation and unknown keys therefore survive.
 *
 * <p>Supported constructs: block mappings (any indentation step), block sequences, block scalars,
 * flow sequences, quoted keys and flat dotted keys. Inserting generated keys into a flow mapping is
 * rejected explicitly instead of writing a corrupt document. A missing key declared under an
 * existing scalar is a ZERO-2101 conflict.
 */
final class YamlDocument {

    private final Path file;
    private final List<String> lines;
    private final String eol;
    private Node root;
    private Map<String, Entry> entries;

    private YamlDocument(Path file, List<String> lines, String eol) {
        this.file = file;
        this.lines = lines;
        this.eol = eol;
        refresh();
    }

    /** Reads the file; a missing file is an empty document. The UTF-8 BOM is stripped. */
    static YamlDocument read(Path file) {
        if (!Files.exists(file)) {
            return new YamlDocument(file, new ArrayList<>(), "\n");
        }
        String text = readText(file);
        boolean crlf = text.contains("\r\n");
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        List<String> lines =
                normalized.isEmpty()
                        ? new ArrayList<>()
                        : new ArrayList<>(Arrays.asList(normalized.split("\n", -1)));
        if (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) {
            lines.remove(lines.size() - 1);
        }
        return new YamlDocument(file, lines, crlf ? "\r\n" : "\n");
    }

    /** Reads the file as BOM-stripped UTF-8 text so SnakeYAML never sees the byte order mark. */
    static String readText(Path file) {
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            return text.startsWith("\uFEFF") ? text.substring(1) : text;
        } catch (IOException failure) {
            throw new ZeroException(ErrorCode.CONFIG_NOT_WRITABLE, "cannot read " + file, failure);
        }
    }

    /** Validates every planned path against the document before any line is changed. */
    void validate(List<YamlConfigWriter.EntryValue> entriesToWrite) {
        for (YamlConfigWriter.EntryValue planned : entriesToWrite) {
            Entry existing = entries.get(planned.path());
            if (existing != null && existing.valueNode() instanceof MappingNode) {
                throw conflict(planned.path(), "entry is a YAML section with child keys");
            }
            for (String ancestor : ancestors(planned.path())) {
                Entry node = entries.get(ancestor);
                if (node != null && !isContainer(node)) {
                    throw conflict(planned.path(), "parent path '" + ancestor + "' is a scalar");
                }
            }
            for (YamlConfigWriter.EntryValue other : entriesToWrite) {
                if (other == planned || !isAncestor(planned.path(), other.path())) {
                    continue;
                }
                throw conflict(
                        planned.path(),
                        "path is both a scalar and the parent of '" + other.path() + "'");
            }
        }
    }

    /** Replaces an existing value or appends a missing key, preserving every other line. */
    void set(String path, String rendered, String comment) {
        Entry existing = entries.get(path);
        if (existing != null) {
            replaceValue(existing, rendered);
            refresh();
            return;
        }
        String[] parts = path.split("\\.");
        Entry container = null;
        int containerDepth = 0;
        for (int length = parts.length - 1; length >= 1; length--) {
            Entry candidate = entries.get(String.join(".", Arrays.copyOf(parts, length)));
            if (candidate != null) {
                if (!isContainer(candidate)) {
                    throw conflict(path, "parent path is a scalar");
                }
                container = candidate;
                containerDepth = length;
                break;
            }
        }
        if (container == null && parts.length > 1 && hasFlatSibling(parts[0])) {
            insertRootLine(path, rendered, comment);
            refresh();
            return;
        }
        int insertion;
        int indent;
        String[] relative;
        if (container != null) {
            Node valueNode = container.valueNode();
            if (valueNode instanceof MappingNode mapping) {
                if (mapping.getFlowStyle() == DumperOptions.FlowStyle.FLOW) {
                    throw new ZeroException(
                            ErrorCode.CONFIG_VALIDATION_FAILED,
                            file
                                    + ":"
                                    + path
                                    + " - cannot generate a key inside a flow-style mapping");
                }
                insertion = mapping.getEndMark().getLine();
                indent = mapping.getStartMark().getColumn();
            } else {
                Mark keyMark = container.keyNode().getStartMark();
                insertion = keyMark.getLine() + 1;
                indent = keyMark.getColumn() + indentStep();
            }
            relative = Arrays.copyOfRange(parts, containerDepth, parts.length);
        } else {
            if (root instanceof MappingNode mapping
                    && mapping.getFlowStyle() == DumperOptions.FlowStyle.FLOW) {
                throw new ZeroException(
                        ErrorCode.CONFIG_VALIDATION_FAILED,
                        file + ": cannot generate a key inside a flow-style root mapping");
            }
            insertion = root == null ? lines.size() : root.getEndMark().getLine();
            indent = root == null ? 0 : root.getStartMark().getColumn();
            relative = parts;
        }
        insertion = Math.max(0, Math.min(insertion, lines.size()));
        List<String> block = new ArrayList<>();
        for (int index = 0; index < relative.length - 1; index++) {
            block.add(
                    " ".repeat(indent + index * indentStep())
                            + ConfigValues.yamlKey(relative[index])
                            + ":");
        }
        int leafIndent = indent + Math.max(0, relative.length - 1) * indentStep();
        if (comment != null && !comment.isBlank()) {
            block.add(" ".repeat(leafIndent) + "# " + comment);
        }
        block.add(
                " ".repeat(leafIndent)
                        + ConfigValues.yamlKey(relative[relative.length - 1])
                        + ": "
                        + rendered);
        lines.addAll(insertion, block);
        refresh();
    }

    /** Writes the document atomically, preserving the detected line separator. */
    void write() {
        StringBuilder output = new StringBuilder();
        for (String line : lines) {
            output.append(line).append(eol);
        }
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path temporary = Files.createTempFile(parent, file.getFileName().toString(), ".tmp");
            try {
                Files.writeString(temporary, output, StandardCharsets.UTF_8);
                try {
                    Files.move(
                            temporary,
                            file,
                            StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException unsupported) {
                    Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException failure) {
            throw new ZeroException(ErrorCode.CONFIG_NOT_WRITABLE, "cannot write " + file, failure);
        }
    }

    private void insertRootLine(String flatPath, String rendered, String comment) {
        int insertion =
                root == null ? lines.size() : Math.min(root.getEndMark().getLine(), lines.size());
        int indent = root == null ? 0 : root.getStartMark().getColumn();
        List<String> block = new ArrayList<>();
        if (comment != null && !comment.isBlank()) {
            block.add(" ".repeat(indent) + "# " + comment);
        }
        block.add(" ".repeat(indent) + ConfigValues.yamlKey(flatPath) + ": " + rendered);
        lines.addAll(insertion, block);
    }

    /** Whether one existing root key uses the flat dotted style of the same first segment. */
    private boolean hasFlatSibling(String firstSegment) {
        for (String existing : entries.keySet()) {
            if (existing.startsWith(firstSegment + ".")
                    && !entries.get(existing).path().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private void replaceValue(Entry entry, String rendered) {
        Node value = entry.valueNode();
        Mark start = value.getStartMark();
        Mark end = value.getEndMark();
        int keyLine = entry.keyNode().getStartMark().getLine();
        if (start.getLine() == end.getLine()) {
            String line = lines.get(start.getLine());
            int startColumn = start.getColumn();
            int endColumn = end.getColumn();
            String replacement;
            if (startColumn == endColumn) {
                replacement =
                        line.substring(0, startColumn) + " " + rendered + line.substring(endColumn);
            } else {
                replacement = line.substring(0, startColumn) + rendered + line.substring(endColumn);
            }
            lines.set(start.getLine(), replacement);
            return;
        }
        // A multi-line node's end mark points at the next token: either the start of a following
        // line (a sibling/EOF) or, for a flow collection that ends mid-line, at the character after
        // its closing bracket.
        int lastLine = end.getLine() - 1;
        String suffix = "";
        if (end.getLine() < lines.size()) {
            String endLineText = lines.get(end.getLine());
            int endColumn = end.getColumn();
            boolean startsNextToken = endColumn == 0 || endColumn == indentOf(endLineText);
            if (!startsNextToken && endColumn < endLineText.length()) {
                lastLine = end.getLine();
                suffix = endLineText.substring(endColumn);
            } else if (!startsNextToken) {
                lastLine = end.getLine();
            }
        } else {
            lastLine = lines.size() - 1;
        }
        lastLine = Math.min(lastLine, lines.size() - 1);
        String keyLineText = lines.get(keyLine);
        int colon = keyColon(keyLineText, entry.keyNode().getEndMark().getColumn());
        String keyPrefix = colon < 0 ? keyLineText + ":" : keyLineText.substring(0, colon + 1);
        String inline = colon < 0 ? "" : commentSuffix(keyLineText, colon + 1);
        lines.set(keyLine, keyPrefix + " " + rendered + inline + suffix);
        for (int line = Math.min(lastLine, lines.size() - 1); line > keyLine; line--) {
            lines.remove(line);
        }
    }

    private static int indentOf(String line) {
        int indent = 0;
        while (indent < line.length() && line.charAt(indent) == ' ') {
            indent++;
        }
        return indent;
    }

    private int keyColon(String line, int keyEndColumn) {
        for (int index = Math.max(0, keyEndColumn); index < line.length(); index++) {
            if (line.charAt(index) == ':') {
                return index;
            }
        }
        return -1;
    }

    private void refresh() {
        entries = new LinkedHashMap<>();
        if (lines.isEmpty()) {
            root = null;
            return;
        }
        try {
            root = yaml().compose(new StringReader(String.join("\n", lines)));
        } catch (YAMLException failure) {
            throw new ZeroException(
                    ErrorCode.CONFIG_VALIDATION_FAILED,
                    file
                            + ": cannot parse the configuration before writing: "
                            + failure.getMessage(),
                    failure);
        }
        if (root != null && !(root instanceof MappingNode)) {
            throw new ZeroException(
                    ErrorCode.CONFIG_VALIDATION_FAILED,
                    file + ": the configuration root must be a mapping");
        }
        index(root, "", entries);
    }

    private static Yaml yaml() {
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        return new Yaml(new SafeConstructor(options));
    }

    private void index(Node node, String prefix, Map<String, Entry> target) {
        if (!(node instanceof MappingNode mapping)) {
            return;
        }
        for (NodeTuple tuple : mapping.getValue()) {
            if (!(tuple.getKeyNode() instanceof ScalarNode keyNode)) {
                continue;
            }
            String key = keyNode.getValue();
            String path = prefix.isEmpty() ? key : prefix + "." + key;
            if (target.putIfAbsent(path, new Entry(path, keyNode, tuple.getValueNode())) != null) {
                throw new ZeroException(
                        ErrorCode.CONFIG_DUPLICATE_KEY,
                        file + ":" + path + " - the same key path is declared twice");
            }
            index(tuple.getValueNode(), path, target);
        }
    }

    private static boolean isContainer(Entry entry) {
        return entry.valueNode() instanceof MappingNode || isEmptyScalar(entry.valueNode());
    }

    private static boolean isEmptyScalar(Node node) {
        return node instanceof ScalarNode scalar
                && scalar.getValue().isEmpty()
                && Tag.NULL.equals(scalar.getTag());
    }

    private static List<String> ancestors(String path) {
        List<String> ancestors = new ArrayList<>();
        int index = path.indexOf('.');
        while (index > 0) {
            ancestors.add(path.substring(0, index));
            index = path.indexOf('.', index + 1);
        }
        return ancestors;
    }

    private static boolean isAncestor(String path, String candidate) {
        return candidate.startsWith(path + ".");
    }

    private int indentStep() {
        int step = Integer.MAX_VALUE;
        for (Entry entry : entries.values()) {
            int indent = entry.keyNode().getStartMark().getColumn();
            if (indent > 0 && indent < step) {
                step = indent;
            }
        }
        return step == Integer.MAX_VALUE ? 2 : Math.max(2, Math.min(step, 8));
    }

    private ZeroException conflict(String path, String message) {
        return new ZeroException(
                ErrorCode.CONFIG_DUPLICATE_KEY, file + ":" + path + " - " + message);
    }

    /** The inline comment starting at or after {@code from}, including its leading space. */
    private static String commentSuffix(String line, int from) {
        boolean inSingle = false;
        boolean inDouble = false;
        for (int index = from; index < line.length(); index++) {
            char current = line.charAt(index);
            if (current == '\'' && !inDouble) {
                inSingle = !inSingle;
            } else if (current == '"' && !inSingle) {
                inDouble = !inDouble;
            } else if (current == '#' && !inSingle && !inDouble) {
                return " " + line.substring(index);
            }
        }
        return "";
    }

    /** One indexed YAML key and its value node. */
    private record Entry(String path, ScalarNode keyNode, Node valueNode) {}
}
