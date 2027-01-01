package dev.akinova.zero.buildtools;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Verifies the published and relocated JARs.
 *
 * <p>The default run checks the published JAR for third-party classes, services, Maven metadata and
 * package-name string literals that shade relocation could not rewrite. CI and release builds run
 * with {@code -P relocation}, which also produces the relocated smoke JAR exercised here: every
 * relocated class must load, and representative relocated API calls must still work. The CI verify
 * and release jobs assert that the relocated JAR exists so the deep test cannot silently skip.
 */
class RelocationIT {

    private static final List<String> FORBIDDEN_PREFIXES =
            List.of(
                    "org/yaml/",
                    "net/kyori/",
                    "org/bukkit/",
                    "io/papermc/",
                    "com/google/",
                    "org/slf4j/",
                    "org/junit/",
                    "org/assertj/",
                    "org/mockbukkit/",
                    "net/bytebuddy/",
                    "org/jetbrains/",
                    "org/apache/",
                    "org/opentest4j/",
                    "org/apiguardian/",
                    "com/tngtech/",
                    "org/objectweb/",
                    "com/fasterxml/",
                    "org/jspecify/",
                    "org/codehaus/plexus/");

    private static final String ZERO_PREFIX = "dev/akinova/zero/";
    private static final String RELOCATED_PREFIX = "dev/akinova/zero/relocated/";

    @Test
    void shadedJarHasNoThirdPartyClasses() throws IOException {
        Path jar = RepoLayout.distributionJar();
        assertThat(jar).isRegularFile();
        try (JarFile archive = new JarFile(jar.toFile())) {
            List<String> entries = archive.stream().map(ZipEntry::getName).toList();
            List<String> classes =
                    entries.stream().filter(name -> name.endsWith(".class")).toList();
            assertThat(classes).isNotEmpty();
            for (String entry : classes) {
                assertThat(entry)
                        .as("third-party class leaked into the shaded JAR")
                        .startsWith(ZERO_PREFIX);
                assertThat(entry)
                        .as("the published JAR must not contain the relocation smoke profile")
                        .doesNotStartWith(RELOCATED_PREFIX);
                for (String prefix : FORBIDDEN_PREFIXES) {
                    assertThat(entry).doesNotStartWith(prefix);
                }
            }
            assertThat(entries).contains("META-INF/MANIFEST.MF");
            assertThat(entries)
                    .as("the artifact carries the composition root and both platform backends")
                    .contains(
                            "dev/akinova/zero/Zero.class",
                            "dev/akinova/zero/kernel/runtime/ErrorCode.class",
                            "dev/akinova/zero/platform/paper/PaperPlatform.class",
                            "dev/akinova/zero/platform/paper/ZeroPlugin.class",
                            "dev/akinova/zero/platform/folia/FoliaPlatform.class");
            assertNoPackagingArtifacts(entries);
            assertNoPackageLiteralsInStrings(archive, classes, false);
            for (String entry : entries) {
                if (!entry.endsWith(".class")
                        && !entry.endsWith("/")
                        && !entry.equals("META-INF/MANIFEST.MF")) {
                    assertThat(entry)
                            .as("unexpected resource in the published JAR")
                            .isIn("LICENSE");
                }
            }
        }
    }

    @Test
    void relocatedJarLoadsAndKeepsBehaviour() throws Exception {
        Path relocated =
                RepoLayout.distributionJar()
                        .resolveSibling(
                                "zero-paper-" + RepoLayout.projectVersion() + "-relocated.jar");
        Assumptions.assumeTrue(
                Files.isRegularFile(relocated),
                "run with -P relocation to build the relocated smoke JAR"
                        + " (CI verify and release lanes do)");
        try (JarFile archive = new JarFile(relocated.toFile())) {
            List<String> entries = archive.stream().map(ZipEntry::getName).toList();
            List<String> classes =
                    entries.stream().filter(name -> name.endsWith(".class")).toList();
            assertThat(classes).isNotEmpty().allMatch(name -> name.startsWith(RELOCATED_PREFIX));
            assertThat(classes)
                    .noneMatch(
                            name ->
                                    name.startsWith(ZERO_PREFIX)
                                            && !name.startsWith(RELOCATED_PREFIX));
            assertThat(classes)
                    .as("the relocated JAR keeps the full API surface")
                    .hasSizeGreaterThan(250);
            for (String entry : classes) {
                for (String prefix : FORBIDDEN_PREFIXES) {
                    assertThat(entry).doesNotStartWith(prefix);
                }
            }
            assertNoPackagingArtifacts(entries);
            assertThat(entries)
                    .contains(
                            RELOCATED_PREFIX + "Zero.class",
                            RELOCATED_PREFIX + "kernel/runtime/ErrorCode.class",
                            RELOCATED_PREFIX + "platform/paper/ZeroPlugin.class",
                            RELOCATED_PREFIX + "platform/folia/FoliaPlatform.class",
                            RELOCATED_PREFIX + "api/item/ItemSpec$Builder.class");
            assertNoPackageLiteralsInStrings(archive, classes, true);

            try (URLClassLoader loader =
                    new URLClassLoader(
                            new URL[] {relocated.toUri().toURL()},
                            RelocationIT.class.getClassLoader())) {
                for (String entry : classes) {
                    String name =
                            entry.substring(0, entry.length() - ".class".length())
                                    .replace('/', '.');
                    assertThat(Class.forName(name, false, loader))
                            .as("relocated class %s must load", name)
                            .isNotNull();
                }

                Class<?> errorCodeClass =
                        Class.forName(
                                "dev.akinova.zero.relocated.kernel.runtime.ErrorCode",
                                true,
                                loader);
                Object declaration = errorCodeClass.getField("DECLARATION_FAILED").get(null);
                assertThat(declaration.getClass().getName())
                        .startsWith("dev.akinova.zero.relocated.");
                assertThat(errorCodeClass.getMethod("code").invoke(declaration))
                        .isEqualTo("ZERO-1100");

                Class<?> materialClass = Class.forName("org.bukkit.Material", true, loader);
                Object stone = materialClass.getField("STONE").get(null);
                Class<?> itemSpecClass =
                        Class.forName("dev.akinova.zero.relocated.api.item.ItemSpec", true, loader);
                Method builder = itemSpecClass.getMethod("builder", materialClass);
                Object specBuilder = builder.invoke(null, stone);
                assertThat(specBuilder.getClass().getName())
                        .isEqualTo("dev.akinova.zero.relocated.api.item.ItemSpec$Builder");
                Object updated =
                        specBuilder
                                .getClass()
                                .getMethod("amount", int.class)
                                .invoke(specBuilder, 5);
                assertThat(updated.getClass().getName())
                        .isEqualTo("dev.akinova.zero.relocated.api.item.ItemSpec$Builder");

                Class<?> textClass =
                        Class.forName("dev.akinova.zero.relocated.kernel.text.Text", true, loader);
                Method plain = textClass.getMethod("plain", String.class);
                Object text = plain.invoke(null, "smoke");
                Object same = plain.invoke(null, "smoke");
                Object other = plain.invoke(null, "other");
                assertThat(textClass.getMethod("value").invoke(text)).isEqualTo("smoke");
                assertThat(text).isEqualTo(same).isNotEqualTo(other);
            }
        }
    }

    private static void assertNoPackagingArtifacts(List<String> entries) {
        for (String entry : entries) {
            assertThat(entry)
                    .as("service descriptors must not leak into the artifact")
                    .doesNotStartWith("META-INF/services/");
            assertThat(entry)
                    .as("embedded Maven metadata must be stripped")
                    .doesNotStartWith("META-INF/maven/");
            assertThat(entry)
                    .as("multi-release metadata is not expected")
                    .doesNotStartWith("META-INF/versions/");
            assertThat(entry)
                    .as("signed-jar metadata must be stripped")
                    .doesNotMatch("META-INF/.*\\.(SF|DSA|RSA)");
            assertThat(entry)
                    .as("module descriptors are stripped")
                    .doesNotEndWith("module-info.class");
        }
    }

    /**
     * Scans class-string constants and text resources. A project package name that survives
     * relocation as a literal would point at the unrelocated classes at runtime.
     */
    private static void assertNoPackageLiteralsInStrings(
            JarFile archive, List<String> classes, boolean relocated) throws IOException {
        List<String> violations = new ArrayList<>();
        for (String entry : classes) {
            byte[] bytes;
            try (var stream = archive.getInputStream(archive.getEntry(entry))) {
                bytes = stream.readAllBytes();
            }
            for (String constant : stringConstants(bytes)) {
                if (hasUnrelocatedProjectReference(constant, relocated)) {
                    violations.add(entry + ": " + constant);
                }
            }
        }
        List<String> entries = archive.stream().map(ZipEntry::getName).toList();
        for (String entry : entries) {
            if (entry.endsWith(".class") || entry.endsWith("/")) {
                continue;
            }
            byte[] bytes;
            try (var stream = archive.getInputStream(archive.getEntry(entry))) {
                bytes = stream.readAllBytes();
            }
            String text = new String(bytes, StandardCharsets.UTF_8);
            if (hasUnrelocatedProjectReference(text, relocated)) {
                violations.add(entry + ": resource contains project package name");
            }
        }
        assertThat(violations)
                .as(
                        "relocation leaves project package names in string literals/resources;"
                                + " source rules require absolute resource paths and no package"
                                + " literals")
                .isEmpty();
    }

    private static boolean hasUnrelocatedProjectReference(String text, boolean allowRelocated) {
        for (String needle : List.of("dev/akinova/zero", "dev.akinova.zero")) {
            int index = text.indexOf(needle);
            while (index >= 0) {
                int end = index + needle.length();
                boolean packageBoundary =
                        end >= text.length() || text.charAt(end) == '/' || text.charAt(end) == '.';
                boolean relocatedReference =
                        text.startsWith("/relocated", end) || text.startsWith(".relocated", end);
                if (packageBoundary && !(allowRelocated && relocatedReference)) {
                    return true;
                }
                index = text.indexOf(needle, end);
            }
        }
        return false;
    }

    private static List<String> stringConstants(byte[] classBytes) throws IOException {
        DataInputStream input = new DataInputStream(new ByteArrayInputStream(classBytes));
        if (input.readInt() != 0xCAFEBABE) {
            throw new IOException("not a class file");
        }
        input.readUnsignedShort();
        input.readUnsignedShort();
        int count = input.readUnsignedShort();
        String[] utf8 = new String[count];
        List<Integer> stringIndices = new ArrayList<>();
        for (int index = 1; index < count; index++) {
            int tag = input.readUnsignedByte();
            switch (tag) {
                case 1 -> utf8[index] = input.readUTF();
                case 3, 4 -> input.readInt();
                case 5, 6 -> {
                    input.readLong();
                    index++;
                }
                case 8 -> stringIndices.add(input.readUnsignedShort());
                case 7, 16, 19, 20 -> input.readUnsignedShort();
                case 9, 10, 11, 12, 17, 18 -> {
                    input.readUnsignedShort();
                    input.readUnsignedShort();
                }
                case 15 -> {
                    input.readUnsignedByte();
                    input.readUnsignedShort();
                }
                default -> throw new IOException("unknown constant pool tag " + tag);
            }
        }
        List<String> strings = new ArrayList<>();
        for (int index : stringIndices) {
            if (index > 0 && index < count && utf8[index] != null) {
                strings.add(utf8[index]);
            }
        }
        return strings;
    }
}
