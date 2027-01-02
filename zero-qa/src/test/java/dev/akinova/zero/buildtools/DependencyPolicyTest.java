package dev.akinova.zero.buildtools;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

/** POM-level policy: scopes, allowlists, back-edge bans and the deployable modules. */
class DependencyPolicyTest {

    private static final String KERNEL = "zero-kernel";
    private static final String API = "zero-api";
    private static final String DATA = "zero-data";
    private static final String PARTICLE = "zero-particle";
    private static final String ULTRAFT = "zero-ultraft";
    private static final String DATABASE = "zero-database";
    private static final String BUKKIT = "zero-bukkit";
    private static final String BOOTSTRAP = "zero-bootstrap";
    private static final String PAPER = "zero-paper-platform";
    private static final String QA = "zero-qa";
    private static final String PAPER_DISTRIBUTION = "zero-distribution/zero-paper";

    private static final List<String> LEAF_MODULES =
            List.of(
                    KERNEL,
                    API,
                    DATA,
                    DATABASE,
                    ULTRAFT,
                    PARTICLE,
                    BUKKIT,
                    BOOTSTRAP,
                    PAPER,
                    QA,
                    PAPER_DISTRIBUTION);

    private static final Set<String> KERNEL_DEPENDENCIES =
            Set.of(
                    "net.kyori:adventure-api:provided",
                    "net.kyori:adventure-key:provided",
                    "org.jetbrains:annotations:provided",
                    "org.junit.jupiter:junit-jupiter:test",
                    "org.assertj:assertj-core:test");

    private static final Set<String> API_DEPENDENCIES =
            Set.of(
                    "dev.akinova:zero-kernel:compile",
                    "io.papermc.paper:paper-api:provided",
                    "org.jetbrains:annotations:provided",
                    "org.junit.jupiter:junit-jupiter:test",
                    "org.assertj:assertj-core:test",
                    "org.mockbukkit.mockbukkit:mockbukkit-v26.3:test");

    private static final Set<String> DATA_DEPENDENCIES =
            Set.of(
                    "dev.akinova:zero-kernel:compile",
                    "dev.akinova:zero-api:compile",
                    "org.jetbrains:annotations:provided",
                    "org.junit.jupiter:junit-jupiter:test",
                    "org.assertj:assertj-core:test");

    private static final Set<String> DATABASE_DEPENDENCIES =
            Set.of(
                    "dev.akinova:zero-kernel:compile",
                    "org.jetbrains:annotations:provided",
                    "org.mongodb:mongodb-driver-sync:provided",
                    "org.junit.jupiter:junit-jupiter:test",
                    "org.assertj:assertj-core:test",
                    "org.xerial:sqlite-jdbc:test",
                    "com.mysql:mysql-connector-j:test");

    private static final Set<String> BUKKIT_DEPENDENCIES =
            Set.of(
                    "dev.akinova:zero-kernel:compile",
                    "dev.akinova:zero-api:compile",
                    "dev.akinova:zero-data:compile",
                    "io.papermc.paper:paper-api:provided",
                    "org.jetbrains:annotations:provided",
                    "org.junit.jupiter:junit-jupiter:test",
                    "org.assertj:assertj-core:test",
                    "org.mockbukkit.mockbukkit:mockbukkit-v26.3:test");

    private static final Set<String> BOOTSTRAP_DEPENDENCIES =
            Set.of(
                    "dev.akinova:zero-kernel:compile",
                    "dev.akinova:zero-api:compile",
                    "io.papermc.paper:paper-api:provided",
                    "org.jetbrains:annotations:provided",
                    "org.junit.jupiter:junit-jupiter:test",
                    "org.assertj:assertj-core:test",
                    "org.mockbukkit.mockbukkit:mockbukkit-v26.3:test");

    private static final Set<String> PAPER_DEPENDENCIES =
            Set.of(
                    "dev.akinova:zero-bootstrap:compile",
                    "dev.akinova:zero-kernel:compile",
                    "dev.akinova:zero-api:compile",
                    "dev.akinova:zero-data:compile",
                    "dev.akinova:zero-bukkit:compile",
                    "io.papermc.paper:paper-api:provided",
                    "org.jetbrains:annotations:provided",
                    "org.junit.jupiter:junit-jupiter:test",
                    "org.assertj:assertj-core:test",
                    "org.mockbukkit.mockbukkit:mockbukkit-v26.3:test");

    private static final Set<String> QA_DEPENDENCIES =
            Set.of(
                    // Runtime scope keeps the modules on zero-qa's test classpath while making
                    // their classes part of the report-aggregate coverage report.
                    "dev.akinova:zero-kernel:runtime",
                    "dev.akinova:zero-api:runtime",
                    "dev.akinova:zero-data:runtime",
                    "dev.akinova:zero-database:runtime",
                    "dev.akinova:zero-ultraft:runtime",
                    "dev.akinova:zero-particle:runtime",
                    "dev.akinova:zero-bukkit:runtime",
                    "dev.akinova:zero-bootstrap:runtime",
                    "dev.akinova:zero-paper-platform:runtime",
                    "io.papermc.paper:paper-api:provided",
                    "org.junit.jupiter:junit-jupiter:test",
                    "org.assertj:assertj-core:test",
                    "com.tngtech.archunit:archunit:test",
                    "org.mongodb:mongodb-driver-sync:test");

    private static final Set<String> PAPER_DISTRIBUTION_DEPENDENCIES =
            Set.of(
                    "dev.akinova:zero-bootstrap:compile",
                    "dev.akinova:zero-paper-platform:compile",
                    "dev.akinova:zero-data:compile",
                    "io.papermc.paper:paper-api:provided",
                    "org.jetbrains:annotations:provided",
                    "org.junit.jupiter:junit-jupiter:test",
                    "org.assertj:assertj-core:test");

    /** Every managed dependency in the root POM, including its scope and type. */
    private static final Set<String> MANAGED_DEPENDENCIES =
            Set.of(
                    "io.papermc.paper:paper-api:provided:jar",
                    "net.kyori:adventure-api:provided:jar",
                    "net.kyori:adventure-key:provided:jar",
                    "org.jetbrains:annotations:provided:jar",
                    "org.junit:junit-bom:import:pom",
                    "org.assertj:assertj-core:test:jar",
                    "com.tngtech.archunit:archunit:test:jar",
                    "org.mockbukkit.mockbukkit:mockbukkit-v26.3:test:jar");

    @Test
    void moduleCoordinatesAreStable() {
        Document root = rootPom();
        assertThat(Poms.text(Poms.project(root), "artifactId")).isEqualTo("zero-parent");
        assertThat(Poms.text(Poms.project(root), "packaging")).isEqualTo("pom");
        assertThat(Poms.modules(root))
                .containsExactly(
                        KERNEL,
                        API,
                        DATA,
                        DATABASE,
                        ULTRAFT,
                        PARTICLE,
                        BUKKIT,
                        BOOTSTRAP,
                        PAPER,
                        "zero-distribution",
                        QA);

        assertThat(Poms.modules(Poms.parse(RepoLayout.distributionPom())))
                .containsExactly("zero-paper");
        assertThat(Poms.text(Poms.project(Poms.parse(RepoLayout.distributionPom())), "artifactId"))
                .isEqualTo("zero-distribution");

        assertThat(artifactId(KERNEL)).isEqualTo("zero-kernel");
        assertThat(artifactId(API)).isEqualTo("zero-api");
        assertThat(artifactId(DATA)).isEqualTo("zero-data");
        assertThat(artifactId(DATABASE)).isEqualTo("zero-database");
        assertThat(artifactId(ULTRAFT)).isEqualTo(ULTRAFT);
        assertThat(artifactId(PARTICLE)).isEqualTo(PARTICLE);
        assertThat(artifactId(BUKKIT)).isEqualTo("zero-bukkit");
        assertThat(artifactId(BOOTSTRAP)).isEqualTo("zero-bootstrap");
        assertThat(artifactId(PAPER)).isEqualTo("zero-paper-platform");
        assertThat(artifactId(QA)).isEqualTo("zero-qa");
        assertThat(artifactId(PAPER_DISTRIBUTION)).isEqualTo("zero-paper");
    }

    @Test
    void reactorPomsShareTheProjectVersion() {
        String version = RepoLayout.projectVersion();
        Document root = rootPom();
        assertThat(Poms.text(Poms.project(root), "version")).isEqualTo(version);
        for (String module : RepoLayout.MODULE_DIRS) {
            Document pom = Poms.parse(modulePom(module));
            Element parent = Poms.firstChild(Poms.project(pom), "parent");
            assertThat(parent).as("parent of %s", module).isNotNull();
            assertThat(Poms.text(parent, "version"))
                    .as("parent version of %s", module)
                    .isEqualTo(version);
            assertThat(Poms.text(Poms.project(pom), "version"))
                    .as("module %s inherits its version", module)
                    .isEmpty();
        }
        Document distribution = Poms.parse(RepoLayout.distributionPom());
        assertThat(Poms.text(Poms.firstChild(Poms.project(distribution), "parent"), "version"))
                .isEqualTo(version);
        assertThat(Poms.text(Poms.project(distribution), "version"))
                .as("distribution aggregator inherits its version")
                .isEmpty();
    }

    @Test
    void rootHasNoDeclaredDependencies() {
        assertThat(Poms.directDependencies(rootPom())).isEmpty();
        assertThat(Poms.directDependencies(Poms.parse(RepoLayout.distributionPom()))).isEmpty();
    }

    @Test
    void kernelHasNoPaperDependency() {
        assertThat(dependencySet(KERNEL)).noneMatch(entry -> entry.startsWith("io.papermc.paper:"));
        assertThat(dependencySet(KERNEL)).noneMatch(entry -> entry.startsWith("org.bukkit:"));
    }

    @Test
    void dataHasNoPaperDependency() {
        assertThat(dependencySet(DATA)).noneMatch(entry -> entry.startsWith("io.papermc.paper:"));
        assertThat(dependencySet(DATA)).noneMatch(entry -> entry.startsWith("org.bukkit:"));
    }

    @Test
    void bootstrapCompilesAgainstAbstractionsOnly() {
        assertThat(
                        dependencies(BOOTSTRAP).stream()
                                .filter(dependency -> dependency.scope().equals("compile"))
                                .map(Poms.Dependency::coordinate)
                                .toList())
                .containsExactlyInAnyOrder("dev.akinova:zero-kernel", "dev.akinova:zero-api");
        assertThat(dependencies(BOOTSTRAP))
                .noneMatch(
                        dependency ->
                                dependency.groupId().equals("dev.akinova")
                                        && dependency.scope().equals("test"));
    }

    @Test
    void paperIsProvidedWhereverItAppears() {
        for (String module :
                List.of(API, ULTRAFT, PARTICLE, BUKKIT, BOOTSTRAP, PAPER, QA, PAPER_DISTRIBUTION)) {
            assertThat(dependencySet(module))
                    .as("%s must declare paper-api as provided", module)
                    .contains("io.papermc.paper:paper-api:provided");
        }
    }

    @Test
    void adventureIsProvidedInKernel() {
        assertThat(dependencySet(KERNEL))
                .contains("net.kyori:adventure-api:provided", "net.kyori:adventure-key:provided");
    }

    @Test
    void layerBackEdgesAreAbsent() {
        assertThat(internalCompileDependencies(KERNEL)).isEmpty();
        assertThat(internalCompileDependencies(API)).containsExactly("dev.akinova:zero-kernel");
        assertThat(internalCompileDependencies(DATA))
                .containsExactlyInAnyOrder("dev.akinova:zero-kernel", "dev.akinova:zero-api");
        assertThat(internalCompileDependencies(DATABASE))
                .containsExactly("dev.akinova:zero-kernel");
        assertThat(internalCompileDependencies(ULTRAFT))
                .containsExactlyInAnyOrder("dev.akinova:zero-api", "dev.akinova:zero-kernel");
        assertThat(internalCompileDependencies(PARTICLE))
                .containsExactlyInAnyOrder("dev.akinova:zero-api", "dev.akinova:zero-kernel");
        assertThat(internalCompileDependencies(BUKKIT))
                .containsExactlyInAnyOrder(
                        "dev.akinova:zero-kernel", "dev.akinova:zero-api", "dev.akinova:zero-data");
        assertThat(internalCompileDependencies(BOOTSTRAP))
                .containsExactlyInAnyOrder("dev.akinova:zero-kernel", "dev.akinova:zero-api");
        assertThat(internalCompileDependencies(PAPER))
                .containsExactlyInAnyOrder(
                        "dev.akinova:zero-bootstrap",
                        "dev.akinova:zero-kernel",
                        "dev.akinova:zero-api",
                        "dev.akinova:zero-data",
                        "dev.akinova:zero-bukkit");
        assertThat(internalCompileDependencies(PAPER_DISTRIBUTION))
                .containsExactlyInAnyOrder(
                        "dev.akinova:zero-bootstrap",
                        "dev.akinova:zero-paper-platform",
                        "dev.akinova:zero-data");
    }

    @Test
    void dependencyAllowlistsAreExact() {
        assertThat(dependencySet(KERNEL)).containsExactlyInAnyOrderElementsOf(KERNEL_DEPENDENCIES);
        assertThat(dependencySet(API)).containsExactlyInAnyOrderElementsOf(API_DEPENDENCIES);
        assertThat(dependencySet(DATA)).containsExactlyInAnyOrderElementsOf(DATA_DEPENDENCIES);
        assertThat(dependencySet(DATABASE))
                .containsExactlyInAnyOrderElementsOf(DATABASE_DEPENDENCIES);
        assertThat(dependencySet(ULTRAFT))
                .containsExactlyInAnyOrderElementsOf(
                        BUKKIT_DEPENDENCIES.stream()
                                .filter(dep -> !dep.equals("dev.akinova:zero-data:compile"))
                                .toList());
        assertThat(dependencySet(PARTICLE))
                .containsExactlyInAnyOrderElementsOf(
                        BUKKIT_DEPENDENCIES.stream()
                                .filter(dep -> !dep.equals("dev.akinova:zero-data:compile"))
                                .toList());
        assertThat(dependencySet(BUKKIT)).containsExactlyInAnyOrderElementsOf(BUKKIT_DEPENDENCIES);
        assertThat(dependencySet(BOOTSTRAP))
                .containsExactlyInAnyOrderElementsOf(BOOTSTRAP_DEPENDENCIES);
        assertThat(dependencySet(PAPER)).containsExactlyInAnyOrderElementsOf(PAPER_DEPENDENCIES);
        assertThat(dependencySet(QA)).containsExactlyInAnyOrderElementsOf(QA_DEPENDENCIES);
        assertThat(dependencySet(PAPER_DISTRIBUTION))
                .containsExactlyInAnyOrderElementsOf(PAPER_DISTRIBUTION_DEPENDENCIES);
    }

    @Test
    void dependencyVersionsArePinnedOrManaged() {
        for (String module : LEAF_MODULES) {
            for (Poms.Dependency dependency : allDeclaredDependencies(module)) {
                assertThat(dependency.version())
                        .as(
                                "%s declares an unstable version for %s",
                                module, dependency.coordinate())
                        .doesNotContain("[", "(", ")", "LATEST", "RELEASE", "+");
                if (dependency.groupId().equals("dev.akinova")) {
                    assertThat(dependency.version())
                            .as(
                                    "internal dependency %s must follow the reactor version",
                                    dependency.coordinate())
                            .isEqualTo("${project.version}");
                }
            }
        }
        for (Poms.Dependency dependency : Poms.managedDependencies(rootPom())) {
            assertThat(dependency.version())
                    .as("managed dependency %s must be pinned", dependency.coordinate())
                    .isNotBlank()
                    .doesNotContain("[", "(", ")", "LATEST", "RELEASE", "+");
        }
        Document root = rootPom();
        Element properties = Poms.firstChild(Poms.project(root), "properties");
        assertThat(properties).isNotNull();
        for (String property : Poms.childElementNames(properties)) {
            if (!property.endsWith(".version")) {
                continue;
            }
            assertThat(Poms.property(root, property))
                    .as("version property %s", property)
                    .isNotBlank()
                    .doesNotContain("[", "(", ")", "LATEST", "RELEASE", "+");
        }
    }

    @Test
    void profilesDoNotHideDependencies() {
        for (String module : LEAF_MODULES) {
            Document pom = Poms.parse(modulePom(module));
            assertThat(Poms.profileDependencies(pom))
                    .as("profile dependencies in %s must be declared explicitly", module)
                    .isEmpty();
            assertThat(Poms.managedDependencies(pom))
                    .as("dependencyManagement in %s is owned by the root POM", module)
                    .isEmpty();
        }
        for (Path pom :
                List.of(
                        RepoLayout.distributionPom(),
                        RepoLayout.root().resolve("zero-benchmarks/pom.xml"),
                        RepoLayout.root().resolve("examples/zero-demo/pom.xml"),
                        RepoLayout.root().resolve("examples/zero-demo-libraries/pom.xml"),
                        RepoLayout.root().resolve("examples/zero-plain/pom.xml"))) {
            Document document = Poms.parse(pom);
            assertThat(Poms.profileDependencies(document))
                    .as("profile dependencies in %s", RepoLayout.relative(pom))
                    .isEmpty();
            assertThat(Poms.managedDependencies(document))
                    .as("dependencyManagement in %s", RepoLayout.relative(pom))
                    .isEmpty();
        }
        assertThat(Poms.profileIds(rootPom())).as("root POM profiles").isEmpty();
        assertThat(Poms.profileIds(Poms.parse(RepoLayout.distributionPom())))
                .containsExactly("release");
        assertThat(Poms.profileIds(Poms.parse(modulePom(PAPER_DISTRIBUTION))))
                .containsExactly("relocation");
    }

    @Test
    void managedDependenciesArePinnedAndAllowlisted() {
        List<Poms.Dependency> managed = Poms.managedDependencies(rootPom());
        assertThat(managed.stream().map(Poms.Dependency::key).collect(Collectors.toSet()))
                .containsExactlyInAnyOrderElementsOf(MANAGED_DEPENDENCIES);
        for (Poms.Dependency dependency : managed) {
            assertThat(dependency.version())
                    .as(
                            "managed dependency %s must use a version property",
                            dependency.coordinate())
                    .matches("\\$\\{[a-zA-Z0-9._-]+}");
            assertThat(dependency.groupId()).isNotEqualTo("dev.akinova");
            assertThat(dependency.coordinate())
                    .isNotIn("org.bukkit:bukkit", "org.spigotmc:spigot-api")
                    .doesNotStartWith("com.mojang:")
                    .doesNotStartWith("net.minecraft:");
        }
        // Every management entry must resolve to a declared property in the root POM.
        for (Poms.Dependency dependency : managed) {
            String property = dependency.version().substring(2, dependency.version().length() - 1);
            assertThat(Poms.property(rootPom(), property))
                    .as("version property %s for %s", property, dependency.coordinate())
                    .isNotBlank();
        }
    }

    @Test
    void benchmarksFollowTheReactorVersionAndStayStandalone() throws IOException {
        Document benchmark = Poms.parse(RepoLayout.root().resolve("zero-benchmarks/pom.xml"));
        String version = RepoLayout.projectVersion();
        assertThat(Poms.text(Poms.project(benchmark), "version")).isEqualTo(version);
        List<Poms.Dependency> dependencies = Poms.directDependencies(benchmark);
        assertThat(dependencies)
                .filteredOn(dependency -> dependency.groupId().equals("dev.akinova"))
                .extracting(Poms.Dependency::coordinate, Poms.Dependency::version)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("dev.akinova:zero-paper", version),
                        org.assertj.core.groups.Tuple.tuple("dev.akinova:zero-particle", version));
        assertThat(Poms.modules(rootPom())).doesNotContain("zero-benchmarks");
        assertThat(Files.readString(RepoLayout.root().resolve("zero-benchmarks/README.md")))
                .doesNotContain("universal");
    }

    @Test
    void examplesArePinnedToTheReactorVersion() throws IOException {
        String version = RepoLayout.projectVersion();
        for (String example : List.of("zero-demo", "zero-demo-libraries", "zero-plain")) {
            Path directory = RepoLayout.root().resolve("examples").resolve(example);
            Document pom = Poms.parse(directory.resolve("pom.xml"));
            assertThat(Poms.text(Poms.project(pom), "version"))
                    .as("%s project version", example)
                    .isEqualTo(version);
            assertThat(Poms.property(pom, "zero.version"))
                    .as("%s zero.version", example)
                    .isEqualTo(version);
            assertThat(Poms.directDependencies(pom))
                    .filteredOn(
                            dependency -> dependency.coordinate().equals("dev.akinova:zero-paper"))
                    .extracting(Poms.Dependency::version)
                    .as("%s zero-paper dependency", example)
                    .containsExactly("${zero.version}");

            String plugin =
                    Files.readString(
                            directory.resolve("src/main/resources/plugin.yml"),
                            StandardCharsets.UTF_8);
            assertThat(plugin).as("%s plugin.yml version", example).contains("version: " + version);
            for (String line :
                    plugin.lines()
                            .filter(candidate -> candidate.contains("dev.akinova:zero-paper:"))
                            .toList()) {
                assertThat(line)
                        .as("%s libraries version", example)
                        .contains("dev.akinova:zero-paper:" + version);
            }
        }
    }

    @Test
    void deploySkipIsOnlyOverriddenByThePublishedArtifacts() {
        assertThat(Poms.property(rootPom(), "maven.deploy.skip")).isEqualTo("true");
        assertThat(Poms.property(Poms.parse(RepoLayout.distributionPom()), "maven.deploy.skip"))
                .isEmpty();
        for (String module : List.of(KERNEL, API, DATA, BUKKIT, BOOTSTRAP, PAPER, QA)) {
            assertThat(Poms.property(Poms.parse(modulePom(module)), "maven.deploy.skip"))
                    .as("%s must inherit deploy.skip=true", module)
                    .isEmpty();
        }
        assertThat(Poms.property(Poms.parse(modulePom(PAPER_DISTRIBUTION)), "maven.deploy.skip"))
                .isEqualTo("false");
        assertThat(Poms.property(Poms.parse(modulePom(ULTRAFT)), "maven.deploy.skip"))
                .isEqualTo("false");
        assertThat(Poms.property(Poms.parse(modulePom(PARTICLE)), "maven.deploy.skip"))
                .isEqualTo("false");
        assertThat(Poms.property(Poms.parse(modulePom(DATABASE)), "maven.deploy.skip"))
                .isEqualTo("false");
    }

    @Test
    void paperRepositoryIsDeclaredForTheBuild() {
        String repositories =
                Poms.firstChild(Poms.project(rootPom()), "repositories").getTextContent();
        assertThat(repositories).contains("https://repo.papermc.io/repository/maven-public/");
    }

    private static Document rootPom() {
        return Poms.parse(RepoLayout.root().resolve("pom.xml"));
    }

    private static String artifactId(String module) {
        return Poms.text(Poms.project(Poms.parse(modulePom(module))), "artifactId");
    }

    private static java.nio.file.Path modulePom(String module) {
        return RepoLayout.modulePom(module);
    }

    private static Set<String> dependencySet(String module) {
        return dependencies(module).stream()
                .map(dependency -> dependency.coordinate() + ":" + dependency.scope())
                .collect(java.util.stream.Collectors.toSet());
    }

    private static Set<String> internalCompileDependencies(String module) {
        return dependencies(module).stream()
                .filter(dependency -> dependency.groupId().equals("dev.akinova"))
                .filter(dependency -> dependency.scope().equals("compile"))
                .map(Poms.Dependency::coordinate)
                .collect(java.util.stream.Collectors.toSet());
    }

    private static List<Poms.Dependency> dependencies(String module) {
        return Poms.directDependencies(Poms.parse(modulePom(module)));
    }

    private static List<Poms.Dependency> allDeclaredDependencies(String module) {
        Document pom = Poms.parse(modulePom(module));
        List<Poms.Dependency> declared = new java.util.ArrayList<>(Poms.directDependencies(pom));
        declared.addAll(Poms.profileDependencies(pom));
        return List.copyOf(declared);
    }
}
