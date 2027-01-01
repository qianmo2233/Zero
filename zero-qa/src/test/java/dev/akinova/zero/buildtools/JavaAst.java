package dev.akinova.zero.buildtools;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.SourcePositions;
import com.sun.source.util.Trees;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

/**
 * Parses Java sources with the JDK compiler API so the repository gates can inspect real syntax
 * trees instead of regular expressions. Only parsing runs: no classpath or attribution is needed.
 */
public final class JavaAst {

    private JavaAst() {}

    /** One parsed source file plus the services needed to locate and measure its nodes. */
    public record Unit(CompilationUnitTree tree, Trees trees, SourcePositions positions) {

        public long start(Tree node) {
            return positions.getStartPosition(tree, node);
        }

        public int line(Tree node) {
            long position = start(node);
            return position < 0 ? 1 : (int) tree.getLineMap().getLineNumber(position);
        }

        public String source() {
            try {
                return Files.readString(
                        Path.of(tree.getSourceFile().toUri()), StandardCharsets.UTF_8);
            } catch (IOException exception) {
                throw new IllegalStateException(
                        "Cannot read parsed source " + tree.getSourceFile().getName(), exception);
            }
        }
    }

    public static Map<Path, Unit> parse(List<Path> files) {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new IllegalStateException(
                    "A JDK compiler is required to parse repository sources");
        }
        List<Path> normalized =
                files.stream().map(path -> path.toAbsolutePath().normalize()).toList();
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        Map<Path, Unit> units = new LinkedHashMap<>();
        try (StandardJavaFileManager manager =
                compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
            JavacTask task =
                    (JavacTask)
                            compiler.getTask(
                                    null,
                                    manager,
                                    diagnostics,
                                    List.of("-proc:none"),
                                    null,
                                    manager.getJavaFileObjectsFromPaths(normalized));
            Trees trees = Trees.instance(task);
            SourcePositions positions = trees.getSourcePositions();
            for (CompilationUnitTree unit : task.parse()) {
                Path path = Path.of(unit.getSourceFile().toUri()).toAbsolutePath().normalize();
                units.put(path, new Unit(unit, trees, positions));
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot parse repository sources", exception);
        }
        List<String> errors = new ArrayList<>();
        for (Diagnostic<? extends JavaFileObject> diagnostic : diagnostics.getDiagnostics()) {
            if (diagnostic.getKind() == Diagnostic.Kind.ERROR) {
                errors.add(
                        (diagnostic.getSource() == null
                                        ? "<unknown>"
                                        : diagnostic.getSource().getName())
                                + ":"
                                + diagnostic.getLineNumber()
                                + ": "
                                + diagnostic.getMessage(null));
            }
        }
        if (!errors.isEmpty()) {
            throw new IllegalStateException(
                    "Java sources do not parse:%n" + String.join(System.lineSeparator(), errors));
        }
        if (units.size() != normalized.size()) {
            throw new IllegalStateException(
                    "Parsed " + units.size() + " of " + normalized.size() + " Java sources");
        }
        return units;
    }
}
