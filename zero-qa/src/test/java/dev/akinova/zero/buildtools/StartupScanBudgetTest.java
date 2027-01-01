package dev.akinova.zero.buildtools;

import static org.assertj.core.api.Assertions.assertThat;

import dev.akinova.zero.kernel.command.annotation.Command;
import dev.akinova.zero.kernel.runtime.Diagnostics;
import dev.akinova.zero.kernel.runtime.internal.ComponentScanner;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Startup-scan budget for the seed design's 100 components + 20 commands target.
 *
 * <p>The test compiles a synthetic plugin with 100 {@code @Component} classes, 20 {@code @Command}
 * classes and one plugin entry class, then measures directory discovery, class loading, annotation
 * matching and declaration validation through {@link ComponentScanner}. It excludes JAR I/O and
 * server startup, which are environment-dependent. The enforced threshold is deliberately generous
 * for shared CI runners; the documented target remains 100 ms on a warm server, and manual
 * real-server measurements are recorded in {@code docs/benchmarks.md}.
 */
class StartupScanBudgetTest {

    static final int COMPONENTS = 100;
    static final int COMMANDS = 20;
    static final long TARGET_MILLIS = 100;
    static final long MAX_SCAN_MILLIS = 1500;
    private static final String PACKAGE = "dev.akinova.zero.benchscan";

    @TempDir Path temp;

    @Test
    void scansOneHundredComponentsAndTwentyCommandsWithinBudget() throws Exception {
        Path classes = temp.resolve("classes");
        compileFixtures(classes);
        List<String> prefixes = List.of(PACKAGE);
        ComponentScanner scanner = new ComponentScanner();

        try (URLClassLoader loader =
                new URLClassLoader(
                        new URL[] {classes.toUri().toURL()},
                        StartupScanBudgetTest.class.getClassLoader())) {
            // Warm up class loading, annotation metadata and JIT before the measured pass.
            Diagnostics warmup = new Diagnostics();
            List<String> warmupNames = scanner.classNames(classes, prefixes);
            scanner.loadComponents(warmupNames, loader, warmup);
            scanner.loadCommands(warmupNames, loader, warmup, Command.class);
            assertThat(warmup.all()).as("warm-up diagnostics").isEmpty();

            Diagnostics diagnostics = new Diagnostics();
            long started = System.nanoTime();
            List<String> names = scanner.classNames(classes, prefixes);
            List<Class<?>> components = scanner.loadComponents(names, loader, diagnostics);
            List<Class<?>> commands =
                    scanner.loadCommands(names, loader, diagnostics, Command.class);
            long elapsedMillis = (System.nanoTime() - started) / 1_000_000L;

            assertThat(diagnostics.all()).as("declaration diagnostics").isEmpty();
            assertThat(names).as("scanned top-level classes").hasSize(COMPONENTS + COMMANDS + 1);
            assertThat(components).as("discovered components").hasSize(COMPONENTS);
            assertThat(commands).as("discovered commands").hasSize(COMMANDS);
            System.out.printf(
                    "[startup] scanned %d classes (%d components, %d commands) in %d ms"
                            + " (target %d ms, CI threshold %d ms)%n",
                    names.size(),
                    components.size(),
                    commands.size(),
                    elapsedMillis,
                    TARGET_MILLIS,
                    MAX_SCAN_MILLIS);
            assertThat(elapsedMillis)
                    .as(
                            "startup scan of %d classes took %d ms; CI threshold is %d ms",
                            names.size(), elapsedMillis, MAX_SCAN_MILLIS)
                    .isLessThanOrEqualTo(MAX_SCAN_MILLIS);
        }
    }

    private static void compileFixtures(Path classes) throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertThat(compiler).as("JDK compiler for the synthetic plugin").isNotNull();
        String classpath = System.getProperty("surefire.test.class.path");
        if (classpath == null || classpath.isBlank()) {
            classpath = System.getProperty("java.class.path");
        }
        assertThat(classpath).as("test classpath for compiling the synthetic plugin").isNotBlank();

        StringBuilder source = new StringBuilder();
        source.append("package ").append(PACKAGE).append(";\n\n");
        for (int index = 0; index < COMPONENTS; index++) {
            source.append("@dev.akinova.zero.kernel.runtime.Component\n")
                    .append("final class Component")
                    .append(String.format("%03d", index))
                    .append(" {}\n");
        }
        for (int index = 0; index < COMMANDS; index++) {
            source.append("@dev.akinova.zero.kernel.command.annotation.Command(name = \"cmd")
                    .append(String.format("%02d", index))
                    .append("\")\n")
                    .append("final class Command")
                    .append(String.format("%03d", index))
                    .append(" {}\n");
        }
        source.append("final class BenchPlugin {}\n");

        Path sourceRoot = classes.getParent().resolve("sources");
        Path sourceFile = sourceRoot.resolve(PACKAGE.replace('.', '/')).resolve("Fixtures.java");
        Files.createDirectories(sourceFile.getParent());
        Files.createDirectories(classes);
        Files.writeString(sourceFile, source.toString(), StandardCharsets.UTF_8);

        int exitCode =
                compiler.run(
                        null,
                        null,
                        null,
                        "-proc:none",
                        "-classpath",
                        classpath,
                        "-d",
                        classes.toString(),
                        sourceFile.toString());
        assertThat(exitCode).as("synthetic plugin compilation").isZero();
    }
}
