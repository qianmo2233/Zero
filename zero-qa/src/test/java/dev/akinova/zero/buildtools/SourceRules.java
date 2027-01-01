package dev.akinova.zero.buildtools;

import com.sun.source.tree.AnnotatedTypeTree;
import com.sun.source.tree.ArrayTypeTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.ImportTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ParameterizedTypeTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePathScanner;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import javax.lang.model.element.Modifier;

/**
 * Syntax-level rules that ArchUnit cannot express (string literals, resource paths, forbidden APIs,
 * static state and declaration-level restrictions). The rules inspect the javac syntax tree rather
 * than text, so formatting, implicit interface fields, text blocks and method references cannot
 * bypass them. The same engine scans production sources and the fixture tree that proves every rule
 * fires.
 */
public final class SourceRules {

    public static final int DEFAULT_MAX_FILE_LINES = 600;

    public static final String MISSING_PACKAGE = "MISSING_PACKAGE";
    public static final String PACKAGE_OUTSIDE_NAMESPACE = "PACKAGE_OUTSIDE_NAMESPACE";
    public static final String BANNED_PACKAGE = "BANNED_PACKAGE";
    public static final String UNASSIGNED_PACKAGE = "UNASSIGNED_PACKAGE";
    public static final String FILE_TOO_LONG = "FILE_TOO_LONG";
    public static final String STATIC_MUTABLE_FIELD = "STATIC_MUTABLE_FIELD";
    public static final String PACKAGE_NAME_LITERAL = "PACKAGE_NAME_LITERAL";
    public static final String RELATIVE_RESOURCE = "RELATIVE_RESOURCE";
    public static final String SERVICE_LOADER = "SERVICE_LOADER";
    public static final String SERVICES_RESOURCE = "SERVICES_RESOURCE";
    public static final String THREAD_LOCAL = "THREAD_LOCAL";
    public static final String SYSTEM_OUT_ERR = "SYSTEM_OUT_ERR";
    public static final String PRINT_STACK_TRACE = "PRINT_STACK_TRACE";
    public static final String THREAD_CREATION = "THREAD_CREATION";
    public static final String SET_ACCESSIBLE = "SET_ACCESSIBLE";
    public static final String PROCESS_OR_NETWORK = "PROCESS_OR_NETWORK";
    public static final String BUKKIT_STATIC_OUTSIDE_PLATFORM = "BUKKIT_STATIC_OUTSIDE_PLATFORM";
    public static final String PLATFORM_CLASS_LOOKUP = "PLATFORM_CLASS_LOOKUP";

    public static final List<String> BANNED_PACKAGE_SEGMENTS =
            List.of(
                    "utils",
                    "util",
                    "impl",
                    "common",
                    "shared",
                    "manager",
                    "abstracts",
                    "interfaces",
                    "helper");

    private static final String ZERO = "dev.akinova.zero";
    private static final String PROJECT_GROUP = "dev.akinova";

    private static final Set<String> MUTABLE_CONTAINER_TYPES =
            Set.of(
                    "List",
                    "ArrayList",
                    "LinkedList",
                    "Map",
                    "HashMap",
                    "LinkedHashMap",
                    "TreeMap",
                    "Set",
                    "HashSet",
                    "LinkedHashSet",
                    "TreeSet",
                    "Collection",
                    "Queue",
                    "Deque",
                    "ArrayDeque",
                    "Vector",
                    "Stack",
                    "Hashtable",
                    "Properties",
                    "ConcurrentHashMap",
                    "ConcurrentMap",
                    "ConcurrentSkipListMap",
                    "ConcurrentSkipListSet",
                    "CopyOnWriteArrayList",
                    "CopyOnWriteArraySet",
                    "EnumMap",
                    "EnumSet",
                    "IdentityHashMap",
                    "WeakHashMap",
                    "SortedMap",
                    "SortedSet",
                    "NavigableMap",
                    "NavigableSet",
                    "AtomicInteger",
                    "AtomicLong",
                    "AtomicBoolean",
                    "AtomicReference",
                    "StringBuilder",
                    "StringBuffer",
                    "BitSet");

    private static final Set<String> THREAD_CLASSES =
            Set.of(
                    "Thread",
                    "Timer",
                    "ThreadPoolExecutor",
                    "ScheduledThreadPoolExecutor",
                    "ForkJoinPool");

    private static final Set<String> PROCESS_OR_NETWORK_CLASSES =
            Set.of("ProcessBuilder", "Socket", "ServerSocket", "DatagramSocket");

    private static final Set<String> PROCESS_OR_NETWORK_TYPES =
            Set.of(
                    "ProcessBuilder",
                    "ProcessHandle",
                    "HttpClient",
                    "HttpRequest",
                    "HttpResponse",
                    "URLConnection",
                    "ServerSocket",
                    "DatagramSocket");

    private static final Set<String> REFLECTION_METHODS =
            Set.of(
                    "setAccessible",
                    "trySetAccessible",
                    "canAccess",
                    "getDeclaredMethod",
                    "getDeclaredField",
                    "getDeclaredConstructor",
                    "getDeclaredMethods",
                    "getDeclaredFields",
                    "getDeclaredConstructors",
                    "privateLookupIn");

    private static final Set<String> REFLECTION_TYPES =
            Set.of("MethodHandles", "VarHandle", "Unsafe");

    private final Path reportRoot;
    private final List<Path> sourceRoots;
    private final List<Path> serviceRoots;
    private final boolean recursiveServices;
    private final int maxFileLines;

    private SourceRules(
            Path reportRoot,
            List<Path> sourceRoots,
            List<Path> serviceRoots,
            boolean recursiveServices,
            int maxFileLines) {
        this.reportRoot = reportRoot;
        this.sourceRoots = List.copyOf(sourceRoots);
        this.serviceRoots = List.copyOf(serviceRoots);
        this.recursiveServices = recursiveServices;
        this.maxFileLines = maxFileLines;
    }

    public static SourceRules repository() {
        return new SourceRules(
                RepoLayout.root(),
                RepoLayout.sourceJavaDirs(),
                RepoLayout.sourceServiceDirectories(),
                false,
                DEFAULT_MAX_FILE_LINES);
    }

    public static SourceRules fixtureTree(Path fixturesRoot, int maxFileLines) {
        return new SourceRules(
                fixturesRoot, List.of(fixturesRoot), List.of(fixturesRoot), true, maxFileLines);
    }

    public Scan scan() {
        List<Path> javaFiles = new ArrayList<>();
        for (Path sourceRoot : sourceRoots) {
            if (!Files.isDirectory(sourceRoot)) {
                throw new IllegalStateException("Source root does not exist: " + sourceRoot);
            }
            try (Stream<Path> walk = Files.walk(sourceRoot)) {
                walk.filter(path -> path.toString().endsWith(".java")).forEach(javaFiles::add);
            } catch (IOException exception) {
                throw new UncheckedIOException("Cannot walk " + sourceRoot, exception);
            }
        }
        javaFiles.sort(Comparator.comparing(Path::toString));
        java.util.Map<Path, JavaAst.Unit> units = JavaAst.parse(javaFiles);

        List<SourceFile> files = new ArrayList<>();
        List<Violation> violations = new ArrayList<>();
        for (Path javaFile : javaFiles) {
            SourceFile file = read(javaFile);
            JavaAst.Unit unit = units.get(javaFile.toAbsolutePath().normalize());
            if (unit == null) {
                throw new IllegalStateException("No parse tree for " + javaFile);
            }
            files.add(file);
            check(file, unit, violations);
        }
        checkServiceDescriptors(violations);
        return new Scan(List.copyOf(files), List.copyOf(new LinkedHashSet<>(violations)));
    }

    private SourceFile read(Path javaFile) {
        final String text;
        try {
            text = Files.readString(javaFile, StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot read " + javaFile, exception);
        }
        return new SourceFile(
                moduleOf(javaFile),
                relative(javaFile),
                javaFile.toAbsolutePath().normalize(),
                packageOf(text),
                text.lines().toList(),
                CommentStripper.strip(text));
    }

    private void check(SourceFile file, JavaAst.Unit unit, List<Violation> violations) {
        checkPackage(file, violations);
        if (file.lineCount() > maxFileLines) {
            violations.add(
                    new Violation(
                            FILE_TOO_LONG,
                            file.relativePath(),
                            maxFileLines + 1,
                            "file has " + file.lineCount() + " lines; budget is " + maxFileLines));
        }
        new RuleScanner(file, unit, violations).scan(unit.tree(), null);
    }

    private void checkPackage(SourceFile file, List<Violation> violations) {
        String packageName = file.packageName();
        if (packageName.isEmpty()) {
            violations.add(
                    new Violation(
                            MISSING_PACKAGE, file.relativePath(), 1, "no package declaration"));
            return;
        }
        boolean insideNamespace = packageName.equals(ZERO) || packageName.startsWith(ZERO + ".");
        if (!insideNamespace) {
            violations.add(
                    new Violation(
                            PACKAGE_OUTSIDE_NAMESPACE,
                            file.relativePath(),
                            1,
                            "package is outside " + ZERO + ": " + packageName));
        }
        for (String segment : packageName.split("\\.")) {
            if (BANNED_PACKAGE_SEGMENTS.contains(segment)) {
                violations.add(
                        new Violation(
                                BANNED_PACKAGE,
                                file.relativePath(),
                                1,
                                "banned package segment '" + segment + "' in " + packageName));
            }
        }
        if (insideNamespace
                && !file.module().equals(RepoLayout.BENCHMARKS_DIR)
                && !file.relativePath().endsWith("package-info.java")
                && (Slices.UNASSIGNED.equals(Slices.layerOfPackage(packageName))
                        || Slices.UNASSIGNED.equals(Slices.ofPackage(packageName)))) {
            violations.add(
                    new Violation(
                            UNASSIGNED_PACKAGE,
                            file.relativePath(),
                            1,
                            "package is not assigned to a layer and slice: " + packageName));
        }
    }

    private void checkServiceDescriptors(List<Violation> violations) {
        if (recursiveServices) {
            for (Path root : serviceRoots) {
                if (!Files.isDirectory(root)) {
                    continue;
                }
                try (Stream<Path> walk = Files.walk(root)) {
                    walk.filter(Files::isDirectory)
                            .filter(
                                    path ->
                                            path.getFileName().toString().equals("services")
                                                    && path.getParent() != null
                                                    && path.getParent()
                                                            .getFileName()
                                                            .toString()
                                                            .equals("META-INF"))
                            .sorted()
                            .forEach(directory -> reportServiceEntries(directory, violations));
                } catch (IOException exception) {
                    throw new UncheckedIOException("Cannot walk " + root, exception);
                }
            }
            return;
        }
        for (Path services : serviceRoots) {
            if (Files.isDirectory(services)) {
                reportServiceEntries(services, violations);
            }
        }
    }

    private void reportServiceEntries(Path services, List<Violation> violations) {
        try (Stream<Path> entries = Files.list(services)) {
            entries.filter(Files::isRegularFile)
                    .sorted()
                    .forEach(
                            path ->
                                    violations.add(
                                            new Violation(
                                                    SERVICES_RESOURCE,
                                                    RepoLayout.relative(path),
                                                    1,
                                                    "META-INF/services is not allowed")));
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot list " + services, exception);
        }
    }

    private String moduleOf(Path javaFile) {
        String relative = relative(javaFile);
        String matched = "fixtures";
        int matchedLength = -1;
        for (String module : RepoLayout.SOURCE_MODULES) {
            if ((relative.equals(module) || relative.startsWith(module + "/"))
                    && module.length() > matchedLength) {
                matched = module;
                matchedLength = module.length();
            }
        }
        return matched;
    }

    private String relative(Path javaFile) {
        Path absolute = javaFile.toAbsolutePath().normalize();
        Path root = reportRoot.toAbsolutePath().normalize();
        return absolute.startsWith(root)
                ? root.relativize(absolute).toString().replace('\\', '/')
                : absolute.getFileName().toString();
    }

    private static String packageOf(String source) {
        String stripped = CommentStripper.strip(source);
        int start = 0;
        while (start < stripped.length()) {
            int end = stripped.indexOf('\n', start);
            String line = end < 0 ? stripped.substring(start) : stripped.substring(start, end);
            String trimmed = line.strip();
            if (trimmed.startsWith("package ")) {
                int semicolon = trimmed.indexOf(';');
                if (semicolon > 0) {
                    return trimmed.substring("package ".length(), semicolon).strip();
                }
            }
            if (end < 0) {
                break;
            }
            start = end + 1;
        }
        return "";
    }

    private static String lastSegment(String text) {
        int dot = text.lastIndexOf('.');
        return dot >= 0 ? text.substring(dot + 1) : text;
    }

    private static String simpleTypeName(Tree tree) {
        if (tree instanceof ParameterizedTypeTree parameterized) {
            return simpleTypeName(parameterized.getType());
        }
        if (tree instanceof AnnotatedTypeTree annotated) {
            return simpleTypeName(annotated.getUnderlyingType());
        }
        if (tree instanceof IdentifierTree identifier) {
            return identifier.getName().toString();
        }
        if (tree instanceof MemberSelectTree select) {
            return select.getIdentifier().toString();
        }
        if (tree instanceof ArrayTypeTree array) {
            return simpleTypeName(array.getType());
        }
        return null;
    }

    private static boolean isMutableContainer(Tree type) {
        if (type == null) {
            return false;
        }
        if (type instanceof ArrayTypeTree) {
            return true;
        }
        String name = simpleTypeName(type);
        return name != null && MUTABLE_CONTAINER_TYPES.contains(name);
    }

    private static boolean isImmutableFactory(ExpressionTree initializer) {
        if (initializer == null) {
            return false;
        }
        if (initializer instanceof ParenthesizedTree parenthesized) {
            return isImmutableFactory(parenthesized.getExpression());
        }
        if (!(initializer instanceof MethodInvocationTree call)
                || !(call.getMethodSelect() instanceof MemberSelectTree select)) {
            return false;
        }
        String owner = simpleTypeName(select.getExpression());
        String method = select.getIdentifier().toString();
        if (owner == null) {
            return false;
        }
        return switch (owner) {
            case "List", "Set" -> method.equals("of") || method.equals("copyOf");
            case "Map" ->
                    method.equals("of") || method.equals("ofEntries") || method.equals("copyOf");
            case "Collections" ->
                    method.startsWith("unmodifiable")
                            || method.startsWith("empty")
                            || method.startsWith("singleton")
                            || method.equals("nCopies");
            default -> false;
        };
    }

    private static String constantString(ExpressionTree expression) {
        if (expression == null) {
            return null;
        }
        if (expression instanceof ParenthesizedTree parenthesized) {
            return constantString(parenthesized.getExpression());
        }
        if (expression instanceof LiteralTree literal
                && literal.getValue() instanceof String value) {
            return value;
        }
        if (expression instanceof BinaryTree binary && binary.getKind() == Tree.Kind.PLUS) {
            String left = constantString(binary.getLeftOperand());
            String right = constantString(binary.getRightOperand());
            if (left != null && right != null) {
                return left + right;
            }
        }
        return null;
    }

    private static boolean isPlatformClassName(String name) {
        if (name == null) {
            return false;
        }
        return name.startsWith("org.bukkit.")
                || name.startsWith("io.papermc.")
                || name.startsWith("com.mojang.")
                || name.startsWith("net.minecraft.");
    }

    private static boolean isReflectionAllowed(String packageName) {
        return packageName.equals(ZERO + ".kernel.runtime.internal")
                || packageName.startsWith(ZERO + ".kernel.runtime.internal.")
                || packageName.equals(ZERO + ".data")
                || packageName.startsWith(ZERO + ".data.")
                || packageName.equals(ZERO + ".platform")
                || packageName.startsWith(ZERO + ".platform.")
                || packageName.equals(ZERO + ".bukkit")
                || packageName.startsWith(ZERO + ".bukkit.");
    }

    private static boolean isPlatformOrBootstrap(String packageName) {
        return packageName.equals(ZERO + ".platform")
                || packageName.startsWith(ZERO + ".platform.")
                || packageName.equals(ZERO + ".bukkit")
                || packageName.startsWith(ZERO + ".bukkit.")
                || packageName.equals(ZERO + ".bootstrap")
                || packageName.startsWith(ZERO + ".bootstrap.");
    }

    private static boolean isPlatformLookupAllowed(String packageName) {
        return packageName.equals(ZERO + ".platform")
                || packageName.startsWith(ZERO + ".platform.");
    }

    /** Syntax-tree visitor for one source file. */
    private final class RuleScanner extends TreePathScanner<Void, Void> {

        private final SourceFile file;
        private final JavaAst.Unit unit;
        private final List<Violation> violations;
        private final String packageName;

        private RuleScanner(SourceFile file, JavaAst.Unit unit, List<Violation> violations) {
            this.file = file;
            this.unit = unit;
            this.violations = violations;
            this.packageName = file.packageName();
        }

        private void report(String rule, Tree node, String detail) {
            violations.add(new Violation(rule, file.relativePath(), unit.line(node), detail));
        }

        @Override
        public Void visitCompilationUnit(CompilationUnitTree node, Void ignored) {
            for (ImportTree imported : node.getImports()) {
                if (!imported.isStatic()) {
                    continue;
                }
                String name = imported.getQualifiedIdentifier().toString();
                if (name.startsWith("java.lang.System.out")
                        || name.startsWith("java.lang.System.err")
                        || name.equals("java.lang.System")) {
                    report(SYSTEM_OUT_ERR, imported, "System.out/err is not allowed");
                }
                if (name.equals("java.lang.System.exit")
                        || name.equals("java.lang.Runtime.getRuntime")
                        || name.startsWith("java.lang.ProcessBuilder")) {
                    report(PROCESS_OR_NETWORK, imported, "process access is not allowed");
                }
                if (name.equals("java.lang.Class.forName") && !isReflectionAllowed(packageName)) {
                    report(
                            SET_ACCESSIBLE,
                            imported,
                            "reflection is only allowed in the container and platform adapters");
                }
                if (name.startsWith("org.bukkit.Bukkit") && !isPlatformOrBootstrap(packageName)) {
                    report(
                            BUKKIT_STATIC_OUTSIDE_PLATFORM,
                            imported,
                            "Bukkit.* is only allowed in platform and bootstrap");
                }
                if (name.startsWith("java.util.ServiceLoader")) {
                    report(SERVICE_LOADER, imported, "ServiceLoader is not allowed");
                }
                if (name.startsWith("java.util.concurrent.Executors.")
                        || name.startsWith("java.util.concurrent.ForkJoinPool.")
                        || name.startsWith("java.util.concurrent.CompletableFuture.")
                        || name.startsWith("java.lang.Thread.")) {
                    report(THREAD_CREATION, imported, "bare threads or executors are not allowed");
                }
                if (name.startsWith("java.lang.ThreadLocal")
                        || name.startsWith("java.lang.InheritableThreadLocal")) {
                    report(THREAD_LOCAL, imported, "ThreadLocal is not allowed");
                }
                if ((name.startsWith("java.lang.invoke.MethodHandles.")
                                || name.startsWith("java.lang.invoke.VarHandle.")
                                || name.startsWith("sun.misc.Unsafe."))
                        && !isReflectionAllowed(packageName)) {
                    report(
                            SET_ACCESSIBLE,
                            imported,
                            "reflection is only allowed in the container and platform adapters");
                }
            }
            return super.visitCompilationUnit(node, ignored);
        }

        @Override
        public Void visitImport(ImportTree node, Void ignored) {
            // Static imports are checked in visitCompilationUnit; ordinary imports are not uses.
            return null;
        }

        @Override
        public Void visitIdentifier(IdentifierTree node, Void ignored) {
            String name = node.getName().toString();
            if (name.equals("ThreadLocal") || name.equals("InheritableThreadLocal")) {
                report(THREAD_LOCAL, node, "ThreadLocal is not allowed: " + name);
            } else if (name.equals("ServiceLoader")) {
                report(SERVICE_LOADER, node, "ServiceLoader is not allowed");
            } else if (PROCESS_OR_NETWORK_TYPES.contains(name)) {
                report(
                        PROCESS_OR_NETWORK,
                        node,
                        "process or network access is not allowed: " + name);
            } else if (REFLECTION_TYPES.contains(name) && !isReflectionAllowed(packageName)) {
                report(
                        SET_ACCESSIBLE,
                        node,
                        "reflection is only allowed in the container and platform adapters: "
                                + name);
            }
            return super.visitIdentifier(node, ignored);
        }

        @Override
        public Void visitMemberSelect(MemberSelectTree node, Void ignored) {
            String identifier = node.getIdentifier().toString();
            ExpressionTree expression = node.getExpression();
            String expressionText = expression.toString();
            if (identifier.equals("Bukkit")
                    && (expressionText.equals("org.bukkit")
                            || expressionText.equals("org.bukkit.Bukkit"))) {
                if (!isPlatformOrBootstrap(packageName)) {
                    report(
                            BUKKIT_STATIC_OUTSIDE_PLATFORM,
                            node,
                            "Bukkit.* is only allowed in platform and bootstrap");
                }
            }
            if (expression instanceof IdentifierTree identifierTree
                    && identifierTree.getName().contentEquals("Bukkit")
                    && !isPlatformOrBootstrap(packageName)) {
                report(
                        BUKKIT_STATIC_OUTSIDE_PLATFORM,
                        node,
                        "Bukkit.* is only allowed in platform and bootstrap");
            }
            if ((identifier.equals("out") || identifier.equals("err"))
                    && (expressionText.equals("System")
                            || expressionText.equals("java.lang.System"))) {
                report(SYSTEM_OUT_ERR, node, "System.out/err is not allowed");
            }
            if (identifier.equals("ThreadLocal") || identifier.equals("InheritableThreadLocal")) {
                report(THREAD_LOCAL, node, "ThreadLocal is not allowed: " + identifier);
            }
            if (identifier.equals("ServiceLoader")) {
                report(SERVICE_LOADER, node, "ServiceLoader is not allowed");
            }
            if (PROCESS_OR_NETWORK_TYPES.contains(identifier)) {
                report(
                        PROCESS_OR_NETWORK,
                        node,
                        "process or network access is not allowed: " + identifier);
            }
            if (REFLECTION_TYPES.contains(identifier) && !isReflectionAllowed(packageName)) {
                report(
                        SET_ACCESSIBLE,
                        node,
                        "reflection is only allowed in the container and platform adapters: "
                                + identifier);
            }
            return super.visitMemberSelect(node, ignored);
        }

        @Override
        public Void visitMethodInvocation(MethodInvocationTree node, Void ignored) {
            ExpressionTree select = node.getMethodSelect();
            String name;
            String receiver = "";
            if (select instanceof MemberSelectTree member) {
                name = member.getIdentifier().toString();
                receiver = member.getExpression().toString();
            } else if (select instanceof IdentifierTree identifier) {
                name = identifier.getName().toString();
            } else {
                return super.visitMethodInvocation(node, ignored);
            }
            String receiverName = lastSegment(receiver);

            if (name.equals("printStackTrace")) {
                report(PRINT_STACK_TRACE, node, "printStackTrace is not allowed");
            }
            if (name.equals("getResource") || name.equals("getResourceAsStream")) {
                String path =
                        node.getArguments().isEmpty()
                                ? null
                                : constantString(node.getArguments().get(0));
                if (path == null || !path.startsWith("/")) {
                    report(RELATIVE_RESOURCE, node, "relative resource path");
                }
            }
            if (REFLECTION_METHODS.contains(name) && !isReflectionAllowed(packageName)) {
                report(
                        SET_ACCESSIBLE,
                        node,
                        "reflection is only allowed in the container and platform adapters: "
                                + name);
            }
            if (name.equals("forName")
                    && (receiver.equals("Class") || receiver.equals("java.lang.Class"))) {
                if (!isReflectionAllowed(packageName)) {
                    report(
                            SET_ACCESSIBLE,
                            node,
                            "Class.forName is only allowed in the container and platform adapters");
                }
                String className =
                        node.getArguments().isEmpty()
                                ? null
                                : constantString(node.getArguments().get(0));
                if (isPlatformClassName(className) && !isPlatformLookupAllowed(packageName)) {
                    report(
                            PLATFORM_CLASS_LOOKUP,
                            node,
                            "platform class lookup is only allowed in platform adapters: "
                                    + className);
                }
            }
            if (name.equals("exit")
                    && (receiver.equals("System") || receiver.equals("java.lang.System"))) {
                report(PROCESS_OR_NETWORK, node, "System.exit is not allowed");
            }
            if (name.equals("exec")
                    && (receiver.contains("getRuntime")
                            || receiver.equals("Runtime")
                            || receiver.equals("java.lang.Runtime"))) {
                report(PROCESS_OR_NETWORK, node, "external process execution is not allowed");
            }
            if (name.equals("openStream") || name.equals("openConnection")) {
                report(PROCESS_OR_NETWORK, node, "network access is not allowed");
            }
            if (receiverName.equals("Executors") || receiverName.equals("ForkJoinPool")) {
                report(THREAD_CREATION, node, "bare threads or executors are not allowed");
            }
            if (receiverName.equals("Thread")
                    && (name.equals("ofVirtual")
                            || name.equals("ofPlatform")
                            || name.equals("startVirtualThread"))) {
                report(THREAD_CREATION, node, "bare threads or executors are not allowed");
            }
            if (receiverName.equals("CompletableFuture")
                    && (name.equals("supplyAsync") || name.equals("runAsync"))) {
                report(THREAD_CREATION, node, "bare threads or executors are not allowed");
            }
            return super.visitMethodInvocation(node, ignored);
        }

        @Override
        public Void visitMemberReference(MemberReferenceTree node, Void ignored) {
            String name = node.getName().toString();
            ExpressionTree qualifier = node.getQualifierExpression();
            String qualifierText = qualifier.toString();
            String qualifierName = lastSegment(qualifierText);
            if (name.equals("printStackTrace")) {
                report(PRINT_STACK_TRACE, node, "printStackTrace is not allowed");
            }
            if ((qualifierName.equals("Bukkit")
                            && (qualifierText.equals("Bukkit")
                                    || qualifierText.equals("org.bukkit.Bukkit")))
                    && !isPlatformOrBootstrap(packageName)) {
                report(
                        BUKKIT_STATIC_OUTSIDE_PLATFORM,
                        node,
                        "Bukkit.* is only allowed in platform and bootstrap");
            }
            if (qualifierName.equals("Executors") || qualifierName.equals("ForkJoinPool")) {
                report(THREAD_CREATION, node, "bare threads or executors are not allowed");
            }
            if (qualifierName.equals("Thread")
                    && (name.equals("ofVirtual")
                            || name.equals("ofPlatform")
                            || name.equals("startVirtualThread"))) {
                report(THREAD_CREATION, node, "bare threads or executors are not allowed");
            }
            if (qualifierName.equals("CompletableFuture")
                    && (name.equals("supplyAsync") || name.equals("runAsync"))) {
                report(THREAD_CREATION, node, "bare threads or executors are not allowed");
            }
            if (qualifierName.equals("MethodHandles") || qualifierName.equals("VarHandle")) {
                if (!isReflectionAllowed(packageName)) {
                    report(
                            SET_ACCESSIBLE,
                            node,
                            "reflection is only allowed in the container and platform adapters");
                }
            }
            if (qualifierName.equals("ServiceLoader")) {
                report(SERVICE_LOADER, node, "ServiceLoader is not allowed");
            }
            if (qualifierName.equals("ThreadLocal")
                    || qualifierName.equals("InheritableThreadLocal")) {
                report(THREAD_LOCAL, node, "ThreadLocal is not allowed: " + qualifierName);
            }
            if (qualifierName.equals("Class") && name.equals("forName")) {
                if (!isReflectionAllowed(packageName)) {
                    report(
                            SET_ACCESSIBLE,
                            node,
                            "Class.forName is only allowed in the container and platform adapters");
                }
            }
            return super.visitMemberReference(node, ignored);
        }

        @Override
        public Void visitNewClass(NewClassTree node, Void ignored) {
            String typeName = simpleTypeName(node.getIdentifier());
            if (typeName != null && THREAD_CLASSES.contains(typeName)) {
                report(
                        THREAD_CREATION,
                        node,
                        "bare threads or executors are not allowed: " + typeName);
            }
            if (typeName != null && PROCESS_OR_NETWORK_CLASSES.contains(typeName)) {
                report(
                        PROCESS_OR_NETWORK,
                        node,
                        "process or network access is not allowed: " + typeName);
            }
            return super.visitNewClass(node, ignored);
        }

        @Override
        public Void visitVariable(VariableTree node, Void ignored) {
            Tree parent =
                    getCurrentPath().getParentPath() == null
                            ? null
                            : getCurrentPath().getParentPath().getLeaf();
            if (parent instanceof ClassTree owner) {
                boolean implicit =
                        owner.getKind() == Tree.Kind.INTERFACE
                                || owner.getKind() == Tree.Kind.ANNOTATION_TYPE;
                Set<Modifier> modifiers = node.getModifiers().getFlags();
                boolean isStatic = implicit || modifiers.contains(Modifier.STATIC);
                boolean isFinal = implicit || modifiers.contains(Modifier.FINAL);
                if (isStatic && !isFinal) {
                    report(STATIC_MUTABLE_FIELD, node, "mutable static field: " + node.getName());
                } else if (isStatic
                        && isFinal
                        && isMutableContainer(node.getType())
                        && !isImmutableFactory(node.getInitializer())) {
                    report(
                            STATIC_MUTABLE_FIELD,
                            node,
                            "static final mutable container: " + node.getName());
                }
            }
            return super.visitVariable(node, ignored);
        }

        @Override
        public Void visitLiteral(LiteralTree node, Void ignored) {
            if (node.getKind() == Tree.Kind.STRING_LITERAL
                    && node.getValue() instanceof String value
                    && value.contains(PROJECT_GROUP)) {
                report(PACKAGE_NAME_LITERAL, node, "package name string literal");
            }
            return super.visitLiteral(node, ignored);
        }

        @Override
        public Void visitBinary(BinaryTree node, Void ignored) {
            if (node.getKind() == Tree.Kind.PLUS) {
                String combined = constantString(node);
                if (combined != null && combined.contains(PROJECT_GROUP)) {
                    String left = constantString(node.getLeftOperand());
                    String right = constantString(node.getRightOperand());
                    boolean reportedByOperand =
                            (left != null && left.contains(PROJECT_GROUP))
                                    || (right != null && right.contains(PROJECT_GROUP));
                    if (!reportedByOperand) {
                        report(PACKAGE_NAME_LITERAL, node, "package name string literal");
                    }
                }
            }
            return super.visitBinary(node, ignored);
        }
    }

    /** Result of one source scan. */
    public record Scan(List<SourceFile> files, List<Violation> violations) {

        public boolean isClean() {
            return violations.isEmpty();
        }

        public List<String> messages() {
            return violations.stream().map(Violation::toString).toList();
        }
    }
}
