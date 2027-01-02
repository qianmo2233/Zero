package dev.akinova.zero.buildtools;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.TreePathScanner;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.lang.model.element.Modifier;

/**
 * Generates and checks the public API index. The index is the single source of truth for which
 * types are public API, their status and their {@code @since}; a committed copy must match the
 * sources, and a public type without a Javadoc {@code @since} fails the gate.
 *
 * <p>Top-level public types and public nested types declared in the {@code api} and {@code kernel}
 * layers are indexed. Nested types carry their enclosing type and count against a separate budget
 * so the real public surface is visible without inflating the original top-level budget. Types in
 * {@code .internal} packages and nested types inside them are implementation details. A public type
 * in an unassigned package is rejected rather than silently accepted.
 */
public final class ApiIndex {

    /** Budget for top-level public types (ADR-0032). */
    public static final int MAX_TOP_LEVEL_TYPES = 132;

    /** Budget for public nested types in the api/kernel layers (ADR-0032). */
    public static final int MAX_NESTED_TYPES = 49;

    /**
     * The closed platform-type allowlist from ADR-0003, single-sourced in {@link PlatformTypes}.
     */
    public static final List<String> PLATFORM_TYPES = PlatformTypes.ALLOWED;

    private static final String ROOT = "dev.akinova.zero";
    private static final Pattern SINCE = Pattern.compile("@since\\s+([\\w.\\-]+)");
    private static final Pattern API_STATUS = Pattern.compile("API status:\\s*(\\w+)");
    private static final Set<String> INDEXED_LAYERS = Set.of("kernel", "api", "bootstrap");

    /**
     * Public platform entry packages. Every other public type in the platform layer is a
     * configuration error: adapters stay package-private or live in {@code .internal}.
     */
    public static final Set<String> PLATFORM_ENTRY_PACKAGES =
            Set.of(ROOT + ".platform.paper", ROOT + ".platform.folia");

    /**
     * Public extension packages in the platform layer. They are opt-in modules whose public
     * contracts are indexed without becoming platform adapters (ADR-0027).
     */
    public static final Set<String> PUBLIC_EXTENSION_PACKAGES =
            Set.of(ROOT + ".data.database", ROOT + ".ultraft", ROOT + ".particle");

    private ApiIndex() {}

    public static Path committedPath() {
        return RepoLayout.root().resolve("compatibility/api-index.json");
    }

    public static String render() {
        return Json.write(build());
    }

    public static Map<String, Object> build() {
        List<TypeEntry> entries = collect();
        entries.sort(Comparator.comparing(TypeEntry::fullyQualifiedName));
        int topLevel = (int) entries.stream().filter(entry -> !entry.nested()).count();
        int nested = entries.size() - topLevel;
        Map<String, Object> index = new LinkedHashMap<>();
        index.put("schemaVersion", 2);
        index.put("project", "Zero");
        index.put("version", RepoLayout.projectVersion());
        index.put("typeCount", entries.size());
        index.put("topLevelTypeCount", topLevel);
        index.put("nestedTypeCount", nested);
        index.put("maxTopLevelTypes", MAX_TOP_LEVEL_TYPES);
        index.put("maxNestedTypes", MAX_NESTED_TYPES);
        index.put("platformTypes", PLATFORM_TYPES);
        List<Object> types = new ArrayList<>();
        for (TypeEntry entry : entries) {
            Map<String, Object> type = new LinkedHashMap<>();
            type.put("name", entry.fullyQualifiedName());
            type.put("simpleName", entry.simpleName());
            type.put("kind", entry.kind());
            type.put("package", entry.packageName());
            if (entry.enclosing() != null) {
                type.put("enclosing", entry.enclosing());
            }
            type.put("layer", Slices.layerOfPackage(entry.packageName()));
            type.put("slice", Slices.ofPackage(entry.packageName()));
            type.put("status", entry.status());
            type.put("since", entry.since());
            types.add(type);
        }
        index.put("types", types);
        return index;
    }

    public static List<TypeEntry> collect() {
        return collect(SourceRules.repository().scan());
    }

    /** Collects the index from an already scanned source tree; used by the self-test. */
    public static List<TypeEntry> collect(SourceRules.Scan scan) {
        Map<String, String> packageStatuses = packageStatuses(scan);
        List<Path> paths = scan.files().stream().map(SourceFile::path).toList();
        Map<Path, JavaAst.Unit> units = JavaAst.parse(paths);
        List<TypeEntry> entries = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        int[] counters = new int[2];

        for (SourceFile file : scan.files()) {
            if (file.module().equals(RepoLayout.BENCHMARKS_DIR)) {
                continue;
            }
            String packageName = file.packageName();
            if (packageName.isEmpty()
                    || !(packageName.equals(ROOT) || packageName.startsWith(ROOT + "."))) {
                continue;
            }
            if (hasInternalSegment(packageName)) {
                // Public members of .internal exist so the composition root can construct them;
                // they are deliberately outside the API index (ADR-0006).
                continue;
            }
            JavaAst.Unit unit = units.get(file.path());
            if (unit == null) {
                throw new IllegalStateException("No parse tree for " + file.relativePath());
            }
            List<Declaration> declarations = declarations(unit);
            if (declarations.isEmpty()) {
                continue;
            }

            String layer = Slices.layerOfPackage(packageName);
            String slice = Slices.ofPackage(packageName);
            boolean platformEntry =
                    layer.equals("platform") && PLATFORM_ENTRY_PACKAGES.contains(packageName);
            boolean publicExtension =
                    layer.equals("platform") && PUBLIC_EXTENSION_PACKAGES.contains(packageName);
            if (layer.equals("platform") && !platformEntry && !publicExtension) {
                throw new IllegalStateException(
                        file.relativePath()
                                + " declares a public type in the platform layer outside an entry"
                                + " package; adapters must stay package-private or move into"
                                + " .internal");
            }
            if (!platformEntry && !publicExtension && !INDEXED_LAYERS.contains(layer)) {
                throw new IllegalStateException(
                        file.relativePath()
                                + " declares a public type in an unassigned layer: "
                                + layer
                                + " (package "
                                + packageName
                                + ")");
            }
            if (Slices.UNASSIGNED.equals(slice)) {
                throw new IllegalStateException(
                        file.relativePath()
                                + " declares a public type in an unassigned slice: "
                                + packageName);
            }

            String source = unit.source();
            for (Declaration declaration : declarations) {
                if (declaration.nested() && !layer.equals("api") && !layer.equals("kernel")) {
                    throw new IllegalStateException(
                            file.relativePath()
                                    + " declares a public nested type outside the api/kernel"
                                    + " layers: "
                                    + declaration.displayName()
                                    + " in "
                                    + layer);
                }
                addEntry(
                        file,
                        source,
                        declaration,
                        packageName,
                        packageStatuses,
                        entries,
                        seen,
                        counters);
            }
        }

        if (counters[0] > MAX_TOP_LEVEL_TYPES) {
            throw new IllegalStateException(
                    "public API has "
                            + counters[0]
                            + " top-level types; the budget is "
                            + MAX_TOP_LEVEL_TYPES);
        }
        if (counters[1] > MAX_NESTED_TYPES) {
            throw new IllegalStateException(
                    "public API has "
                            + counters[1]
                            + " nested types; the budget is "
                            + MAX_NESTED_TYPES);
        }
        return entries;
    }

    private static List<Declaration> declarations(JavaAst.Unit unit) {
        List<Declaration> declarations = new ArrayList<>();
        CompilationUnitTree tree = unit.tree();
        new TreePathScanner<Void, Void>() {
            private final Deque<String> names = new ArrayDeque<>();
            private final Deque<Boolean> publics = new ArrayDeque<>();
            private final Deque<Tree.Kind> kinds = new ArrayDeque<>();

            @Override
            public Void visitClass(ClassTree node, Void ignored) {
                boolean parentIsInterface =
                        !kinds.isEmpty()
                                && (kinds.peek() == Tree.Kind.INTERFACE
                                        || kinds.peek() == Tree.Kind.ANNOTATION_TYPE);
                boolean isPublic =
                        node.getModifiers().getFlags().contains(Modifier.PUBLIC)
                                || parentIsInterface;
                boolean publicChain = publics.stream().allMatch(Boolean::booleanValue);
                boolean nested = !names.isEmpty();
                String simple = node.getSimpleName().toString();
                String enclosingPath = String.join(".", names);
                if (isPublic && publicChain && !simple.isEmpty()) {
                    String display = nested ? enclosingPath + "." + simple : simple;
                    String enclosing = nested ? packageName(unit) + "." + enclosingPath : null;
                    declarations.add(
                            new Declaration(
                                    unit.start(node),
                                    kindOf(node.getKind()),
                                    display,
                                    nested,
                                    enclosing));
                }
                names.addLast(simple);
                publics.addLast(isPublic);
                kinds.addLast(node.getKind());
                super.visitClass(node, ignored);
                names.removeLast();
                publics.removeLast();
                kinds.removeLast();
                return null;
            }
        }.scan(tree, null);
        return declarations;
    }

    private static String packageName(JavaAst.Unit unit) {
        return unit.tree().getPackageName() == null ? "" : unit.tree().getPackageName().toString();
    }

    private static String kindOf(Tree.Kind kind) {
        return switch (kind) {
            case CLASS -> "class";
            case INTERFACE -> "interface";
            case ENUM -> "enum";
            case RECORD -> "record";
            case ANNOTATION_TYPE -> "annotation";
            default -> kind.name().toLowerCase(Locale.ROOT);
        };
    }

    private static void addEntry(
            SourceFile file,
            String source,
            Declaration declaration,
            String packageName,
            Map<String, String> packageStatuses,
            List<TypeEntry> entries,
            Set<String> seen,
            int[] counters) {
        String fqn = packageName + "." + declaration.displayName();
        if (!seen.add(fqn)) {
            throw new IllegalStateException("duplicate public type in the index: " + fqn);
        }
        String javadoc = precedingJavadoc(source, declaration.start());
        if (javadoc == null) {
            throw new IllegalStateException(fqn + " has no Javadoc block");
        }
        Matcher since = SINCE.matcher(javadoc);
        if (!since.find()) {
            throw new IllegalStateException(fqn + " has no @since tag in its Javadoc");
        }
        counters[declaration.nested() ? 1 : 0]++;
        entries.add(
                new TypeEntry(
                        fqn,
                        declaration.displayName(),
                        declaration.kind(),
                        packageName,
                        declaration.enclosing(),
                        declaration.nested(),
                        packageStatuses
                                .getOrDefault(packageName, "experimental")
                                .toLowerCase(Locale.ROOT),
                        since.group(1)));
    }

    private static String precedingJavadoc(String source, long declarationStartLong) {
        if (declarationStartLong < 0 || declarationStartLong > source.length()) {
            return null;
        }
        int declarationStart = (int) declarationStartLong;
        int start = source.lastIndexOf("/**", declarationStart);
        if (start < 0) {
            return null;
        }
        int end = source.indexOf("*/", start);
        if (end < 0 || end > declarationStart) {
            return null;
        }
        // Between the Javadoc and the declaration only whitespace is allowed: annotations and
        // modifiers are part of the declaration's start position.
        if (!source.substring(end + 2, declarationStart).isBlank()) {
            return null;
        }
        return source.substring(start, end + 2);
    }

    private static Map<String, String> packageStatuses(SourceRules.Scan scan) {
        Map<String, String> statuses = new LinkedHashMap<>();
        for (SourceFile file : scan.files()) {
            if (!file.relativePath().endsWith("package-info.java")) {
                continue;
            }
            Matcher matcher = API_STATUS.matcher(file.source());
            if (matcher.find()) {
                statuses.put(file.packageName(), matcher.group(1));
            } else if (file.packageName().equals(ROOT)) {
                statuses.put(file.packageName(), "experimental");
            }
        }
        return statuses;
    }

    private static boolean hasInternalSegment(String packageName) {
        for (String segment : packageName.split("\\.")) {
            if (segment.equals("internal")) {
                return true;
            }
        }
        return false;
    }

    private record Declaration(
            long start, String kind, String displayName, boolean nested, String enclosing) {}

    public record TypeEntry(
            String fullyQualifiedName,
            String simpleName,
            String kind,
            String packageName,
            String enclosing,
            boolean nested,
            String status,
            String since) {}
}
