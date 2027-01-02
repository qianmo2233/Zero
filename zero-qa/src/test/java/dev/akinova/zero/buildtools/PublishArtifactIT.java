package dev.akinova.zero.buildtools;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;

/**
 * Verifies the published shape after {@code package}: the flattened POM must be self-contained and
 * the shaded JAR must contain only project classes and packaging metadata. Runs in Failsafe because
 * both products exist only after the package phase.
 */
class PublishArtifactIT {

    private static final long MAX_JAR_BYTES = 1024L * 1024L;

    private static final List<String> THIRD_PARTY_PREFIXES =
            List.of(
                    "org/bukkit/",
                    "io/papermc/",
                    "net/kyori/",
                    "com/google/",
                    "org/jetbrains/",
                    "org/apache/",
                    "org/junit/",
                    "org/opentest4j/",
                    "org/apiguardian/",
                    "com/tngtech/",
                    "org/assertj/",
                    "net/bytebuddy/",
                    "org/yaml/",
                    "org/slf4j/",
                    "org/jspecify/",
                    "org/codehaus/plexus/",
                    "org/objectweb/",
                    "com/fasterxml/");

    @Test
    void releasePomsPointToTheSharedRepository() {
        String url = "https://github.com/qianmo2233/Zero";
        String connection = "scm:git:" + url + ".git";
        for (Path pom :
                List.of(
                        RepoLayout.flattenedPom(),
                        RepoLayout.moduleDir("zero-database").resolve(".flattened-pom.xml"),
                        RepoLayout.moduleDir("zero-particle").resolve(".flattened-pom.xml"),
                        RepoLayout.moduleDir("zero-ultraft").resolve(".flattened-pom.xml"))) {
            var project = Poms.project(Poms.parse(pom));
            var scm = Poms.firstChild(project, "scm");
            assertThat(Poms.text(project, "url")).isEqualTo(url);
            assertThat(Poms.text(scm, "url")).isEqualTo(url);
            assertThat(Poms.text(scm, "connection")).isEqualTo(connection);
            assertThat(Poms.text(scm, "developerConnection")).isEqualTo(connection);
        }
    }

    @Test
    void publishedPomIsSelfContained() {
        Path flattened = RepoLayout.flattenedPom();
        assertThat(flattened).as("flatten must generate .flattened-pom.xml").isRegularFile();

        Document document = Poms.parse(flattened);
        var project = Poms.project(document);
        assertThat(Poms.text(project, "groupId")).isEqualTo("dev.akinova");
        assertThat(Poms.text(project, "artifactId")).isEqualTo("zero-paper");
        assertThat(Poms.text(project, "name")).isEqualTo("Zero Paper");
        assertThat(Poms.text(project, "description")).isNotBlank();
        assertThat(Poms.text(project, "version")).isEqualTo(RepoLayout.projectVersion());
        assertThat(Poms.text(project, "url")).isEqualTo("https://github.com/qianmo2233/Zero");
        assertThat(project.getElementsByTagName("parent").getLength())
                .as("published POM must not inherit an unpublished parent")
                .isZero();
        assertThat(project.getElementsByTagName("dependencies").getLength())
                .as("published POM must not declare dependencies")
                .isZero();
        assertThat(project.getElementsByTagName("dependency").getLength())
                .as("published POM must not contain dependency elements")
                .isZero();
        assertThat(project.getElementsByTagName("dependencyManagement").getLength())
                .as("published POM must not contain dependency management")
                .isZero();
        assertThat(project.getElementsByTagName("repositories").getLength())
                .as("published POM must not force repositories on consumers")
                .isZero();
        assertThat(project.getElementsByTagName("profiles").getLength())
                .as("published POM must not expose build profiles")
                .isZero();
        assertThat(project.getElementsByTagName("build").getLength())
                .as("published POM must not expose the internal build")
                .isZero();
        assertThat(project.getElementsByTagName("licenses").getLength())
                .as("published POM keeps license metadata")
                .isPositive();
        assertThat(project.getElementsByTagName("developers").getLength())
                .as("published POM keeps developer metadata")
                .isPositive();
        assertThat(project.getElementsByTagName("scm").getLength())
                .as("published POM keeps source-control metadata")
                .isPositive();
        assertThat(project.getElementsByTagName("url").getLength()).isPositive();
    }

    @Test
    void shadedJarContainsOnlyProjectClasses() throws IOException {
        Path jar = RepoLayout.distributionJar();
        assertThat(jar).as("shaded JAR").isRegularFile();
        assertThat(Files.size(jar))
                .as("JAR size budget is 1 MiB")
                .isLessThanOrEqualTo(MAX_JAR_BYTES);

        try (JarFile archive = new JarFile(jar.toFile())) {
            List<String> entries = archive.stream().map(ZipEntry::getName).toList();
            assertThat(entries).contains("META-INF/MANIFEST.MF");

            for (String entry : entries) {
                assertThat(entry)
                        .as("service descriptors are forbidden")
                        .doesNotStartWith("META-INF/services/");
                assertThat(entry)
                        .as("shade must strip embedded Maven metadata")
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
                for (String prefix : THIRD_PARTY_PREFIXES) {
                    assertThat(entry)
                            .as("third-party class %s leaked into the JAR", entry)
                            .doesNotStartWith(prefix);
                }
                if (entry.endsWith(".class")) {
                    assertThat(entry)
                            .as("class %s is outside the project namespace", entry)
                            .startsWith("dev/akinova/zero/");
                } else if (!entry.endsWith("/")) {
                    assertThat(entry)
                            .as("unexpected resource in the published JAR")
                            .isIn("META-INF/MANIFEST.MF", "LICENSE");
                }
            }
            List<String> classes =
                    entries.stream().filter(entry -> entry.endsWith(".class")).toList();
            assertThat(classes)
                    .as("the published artifact carries the full shaded surface")
                    .hasSizeGreaterThan(250);
            assertThat(classes.stream().anyMatch(entry -> entry.endsWith("package-info.class")))
                    .as("the reactor modules must contribute their package declarations")
                    .isTrue();
            assertThat(entries)
                    .as("the Paper-family artifact must shade both runtimes and the entry base")
                    .contains(
                            "dev/akinova/zero/Zero.class",
                            "dev/akinova/zero/ZeroBuilder.class",
                            "dev/akinova/zero/kernel/runtime/ErrorCode.class",
                            "dev/akinova/zero/platform/paper/PaperPlatform.class",
                            "dev/akinova/zero/platform/paper/ZeroPlugin.class",
                            "dev/akinova/zero/platform/folia/FoliaPlatform.class");
            assertThat(entries)
                    .as("the optional database module must not leak into the core artifact")
                    .noneMatch(entry -> entry.startsWith("dev/akinova/zero/data/database/"));

            assertThat(entries).noneMatch(entry -> entry.startsWith("dev/akinova/zero/ultraft/"));
            assertThat(entries).noneMatch(entry -> entry.startsWith("dev/akinova/zero/particle/"));
            Manifest manifest = archive.getManifest();
            assertThat(manifest).isNotNull();
            assertThat(manifest.getMainAttributes().getValue("Implementation-Title"))
                    .isEqualTo("zero-paper");
            assertThat(manifest.getMainAttributes().getValue("Implementation-Version"))
                    .isEqualTo(RepoLayout.projectVersion());
            assertThat(manifest.getMainAttributes().getValue("Multi-Release"))
                    .as("the artifact is not a multi-release JAR")
                    .isNull();
        }
    }

    @Test
    void releaseArchivesAttachSourcesAndJavadocs() throws IOException {
        String version = RepoLayout.projectVersion();
        Path target = RepoLayout.distributionTarget();
        Path sources = target.resolve("zero-paper-" + version + "-sources.jar");
        Path javadocs = target.resolve("zero-paper-" + version + "-javadoc.jar");
        assertThat(sources).as("source archive").isRegularFile();
        assertThat(javadocs).as("Javadoc archive").isRegularFile();

        long expectedSources = 0;
        for (String module : RepoLayout.SOURCE_MODULES) {
            if (module.equals(RepoLayout.BENCHMARKS_DIR)
                    || module.equals("zero-database")
                    || module.equals("zero-particle")
                    || module.equals("zero-ultraft")) {
                continue;
            }
            Path root = RepoLayout.mainJavaDir(module);
            try (var walk = Files.walk(root)) {
                expectedSources += walk.filter(path -> path.toString().endsWith(".java")).count();
            }
        }
        try (JarFile archive = new JarFile(sources.toFile())) {
            List<String> javaFiles =
                    archive.stream()
                            .map(ZipEntry::getName)
                            .filter(name -> name.endsWith(".java"))
                            .toList();
            assertThat(javaFiles)
                    .as("the source archive must carry every library module source file")
                    .hasSize((int) expectedSources);
            assertThat(archive.stream().map(ZipEntry::getName))
                    .as("the source archive carries the shaded public entry and key types")
                    .contains(
                            "dev/akinova/zero/Zero.java",
                            "dev/akinova/zero/ZeroBuilder.java",
                            "dev/akinova/zero/api/entry/Platform.java",
                            "dev/akinova/zero/api/item/ItemSpec.java",
                            "dev/akinova/zero/kernel/runtime/ErrorCode.java");
            assertThat(javaFiles)
                    .as("test sources must not be shipped")
                    .noneMatch(name -> name.contains("/src/test/") || name.contains("Test.java"));
        }
        try (JarFile archive = new JarFile(javadocs.toFile())) {
            assertThat(archive.stream().map(ZipEntry::getName))
                    .as(
                            "the Javadoc archive must document the public entry, nested types and scopes")
                    .contains(
                            "dev/akinova/zero/Zero.html",
                            "dev/akinova/zero/platform/paper/ZeroPlugin.html",
                            "dev/akinova/zero/api/runtime/scope/ZeroScope.html",
                            "dev/akinova/zero/api/item/ItemSpec.Builder.html",
                            "dev/akinova/zero/api/ui/Form.TextField.html");
        }
    }

    @Test
    void optionalExtensionsDoNotBundlePlatform() throws IOException {
        verifyExtension("ultraft", "Ultraft");
        verifyExtension("particle", "ZeroParticle");
    }

    private void verifyExtension(String namePart, String entry) throws IOException {
        Path root = RepoLayout.moduleDir("zero-" + namePart);
        String base = "target/zero-" + namePart + "-" + RepoLayout.projectVersion();
        var project = Poms.project(Poms.parse(root.resolve(".flattened-pom.xml")));
        assertThat(Poms.text(project, "artifactId")).isEqualTo("zero-" + namePart);
        assertThat(project.getElementsByTagName("dependencies").getLength()).isZero();
        assertThat(root.resolve(base + "-sources.jar")).isRegularFile();
        assertThat(root.resolve(base + "-javadoc.jar")).isRegularFile();
        Path jar = root.resolve(base + ".jar");
        assertThat(Files.size(jar)).isLessThanOrEqualTo(MAX_JAR_BYTES);
        try (JarFile archive = new JarFile(jar.toFile())) {
            assertThat(
                            archive.stream()
                                    .map(ZipEntry::getName)
                                    .filter(name -> name.endsWith(".class"))
                                    .toList())
                    .contains("dev/akinova/zero/" + namePart + "/" + entry + ".class")
                    .allMatch(name -> name.startsWith("dev/akinova/zero/" + namePart + "/"));
        }
    }

    @Test
    void optionalDatabaseArtifactIsSelfContainedAndDriverFree() throws IOException {
        String version = RepoLayout.projectVersion();
        Path module = RepoLayout.moduleDir("zero-database");
        Path flattened = module.resolve(".flattened-pom.xml");
        Path jar = module.resolve("target/zero-database-" + version + ".jar");
        assertThat(flattened).as("flattened database POM").isRegularFile();
        assertThat(jar).as("optional database JAR").isRegularFile();

        Document document = Poms.parse(flattened);
        var project = Poms.project(document);
        assertThat(Poms.text(project, "groupId")).isEqualTo("dev.akinova");
        assertThat(Poms.text(project, "artifactId")).isEqualTo("zero-database");
        assertThat(Poms.text(project, "version")).isEqualTo(version);
        assertThat(project.getElementsByTagName("parent").getLength())
                .as("published POM must not inherit an unpublished parent")
                .isZero();
        assertThat(project.getElementsByTagName("dependencies").getLength()).isZero();
        assertThat(project.getElementsByTagName("dependency").getLength()).isZero();
        assertThat(project.getElementsByTagName("dependencyManagement").getLength()).isZero();
        assertThat(project.getElementsByTagName("repositories").getLength()).isZero();
        assertThat(project.getElementsByTagName("profiles").getLength()).isZero();
        assertThat(project.getElementsByTagName("build").getLength()).isZero();
        assertThat(project.getElementsByTagName("licenses").getLength()).isPositive();

        try (JarFile archive = new JarFile(jar.toFile())) {
            List<String> entries = archive.stream().map(ZipEntry::getName).toList();
            assertThat(entries)
                    .contains(
                            "dev/akinova/zero/data/database/ZeroDatabase.class",
                            "dev/akinova/zero/data/database/MongoZeroDatabase.class",
                            "dev/akinova/zero/data/database/MigrationManager.class");
            for (String entry : entries) {
                assertThat(entry)
                        .as("service descriptors are forbidden")
                        .doesNotStartWith("META-INF/services/");
                assertThat(entry)
                        .as("embedded Maven metadata must be stripped")
                        .doesNotStartWith("META-INF/maven/");
                assertThat(entry)
                        .as("database drivers stay with the plugin")
                        .doesNotStartWith("org/mongodb/");
                assertThat(entry).doesNotStartWith("com/mongodb/");
                assertThat(entry).doesNotStartWith("org/bson/");
                assertThat(entry).doesNotStartWith("org/sqlite/");
                assertThat(entry).doesNotStartWith("com/mysql/");
                if (entry.endsWith(".class")) {
                    assertThat(entry)
                            .as("class %s is outside the project namespace", entry)
                            .startsWith("dev/akinova/zero/");
                }
            }
        }
        Path sources = module.resolve("target/zero-database-" + version + "-sources.jar");
        Path javadocs = module.resolve("target/zero-database-" + version + "-javadoc.jar");
        assertThat(sources).as("database source archive").isRegularFile();
        assertThat(javadocs).as("database Javadoc archive").isRegularFile();
    }
}
