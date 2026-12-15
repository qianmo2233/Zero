package dev.akinova.zero.buildtools;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;

/** POM-level policy: scopes, allowlists, back-edge bans and the deployable modules. */
class DependencyPolicyTest {

    private static final String KERNEL = "zero-kernel";
    private static final String API = "zero-api";
    private static final String DATA = "zero-data";
    private static final String BUKKIT = "zero-bukkit";
    private static final String BOOTSTRAP = "zero-bootstrap";
    private static final String PAPER = "zero-paper-platform";
    private static final String QA = "zero-qa";
    private static final String PAPER_DISTRIBUTION = "zero-distribution/zero-paper";

    private static final List<String> LEAF_MODULES =
            List.of(KERNEL, API, DATA, BUKKIT, BOOTSTRAP, PAPER, QA, PAPER_DISTRIBUTION);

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
                    "dev.akinova:zero-kernel:test",
                    "dev.akinova:zero-api:test",
                    "dev.akinova:zero-data:test",
                    "dev.akinova:zero-bukkit:test",
                    "dev.akinova:zero-bootstrap:test",
                    "dev.akinova:zero-paper-platform:test",
                    "io.papermc.paper:paper-api:provided",
                    "org.junit.jupiter:junit-jupiter:test",
                    "org.assertj:assertj-core:test",
                    "com.tngtech.archunit:archunit:test");

    private static final Set<String> PAPER_DISTRIBUTION_DEPENDENCIES =
            Set.of(
                    "dev.akinova:zero-bootstrap:compile",
                    "dev.akinova:zero-paper-platform:compile",
                    "dev.akinova:zero-data:compile",
                    "io.papermc.paper:paper-api:provided",
                    "org.jetbrains:annotations:provided",
                    "org.junit.jupiter:junit-jupiter:test",
                    "org.assertj:assertj-core:test");

    @Test
    void moduleCoordinatesAreStable() {
        Document root = rootPom();
        assertThat(Poms.text(Poms.project(root), "artifactId")).isEqualTo("zero-parent");
        assertThat(Poms.text(Poms.project(root), "packaging")).isEqualTo("pom");
        assertThat(Poms.modules(root))
                .containsExactly(
                        KERNEL, API, DATA, BUKKIT, BOOTSTRAP, PAPER, "zero-distribution", QA);

        assertThat(Poms.modules(Poms.parse(RepoLayout.distributionPom())))
                .containsExactly("zero-paper");
        assertThat(Poms.text(Poms.project(Poms.parse(RepoLayout.distributionPom())), "artifactId"))
                .isEqualTo("zero-distribution");

        assertThat(artifactId(KERNEL)).isEqualTo("zero-kernel");
        assertThat(artifactId(API)).isEqualTo("zero-api");
        assertThat(artifactId(DATA)).isEqualTo("zero-data");
        assertThat(artifactId(BUKKIT)).isEqualTo("zero-bukkit");
        assertThat(artifactId(BOOTSTRAP)).isEqualTo("zero-bootstrap");
        assertThat(artifactId(PAPER)).isEqualTo("zero-paper-platform");
        assertThat(artifactId(QA)).isEqualTo("zero-qa");
        assertThat(artifactId(PAPER_DISTRIBUTION)).isEqualTo("zero-paper");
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
        for (String module : List.of(API, BUKKIT, BOOTSTRAP, PAPER, QA, PAPER_DISTRIBUTION)) {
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
            for (Poms.Dependency dependency : dependencies(module)) {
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
    }

    @Test
    void deploySkipIsOnlyOverriddenByTheDistribution() {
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
}
