package dev.akinova.zero.buildtools;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Proves that every source rule fires on a fixture that violates it, that each routine bypass shape
 * has its own fixture, and that the rules accept a clean tree. The fixture map is exhaustive: a
 * fixture that no longer triggers any rule fails this test instead of silently disappearing.
 */
class SourceRulesSelfTest {

    private static final int MAX_LINES = 5;

    private static final Set<String> EXPECTED_RULES =
            Set.of(
                    SourceRules.MISSING_PACKAGE,
                    SourceRules.PACKAGE_OUTSIDE_NAMESPACE,
                    SourceRules.BANNED_PACKAGE,
                    SourceRules.UNASSIGNED_PACKAGE,
                    SourceRules.FILE_TOO_LONG,
                    SourceRules.STATIC_MUTABLE_FIELD,
                    SourceRules.PACKAGE_NAME_LITERAL,
                    SourceRules.RELATIVE_RESOURCE,
                    SourceRules.SERVICE_LOADER,
                    SourceRules.SERVICES_RESOURCE,
                    SourceRules.THREAD_LOCAL,
                    SourceRules.SYSTEM_OUT_ERR,
                    SourceRules.PRINT_STACK_TRACE,
                    SourceRules.THREAD_CREATION,
                    SourceRules.SET_ACCESSIBLE,
                    SourceRules.PROCESS_OR_NETWORK,
                    SourceRules.BUKKIT_STATIC_OUTSIDE_PLATFORM,
                    SourceRules.PLATFORM_CLASS_LOOKUP);

    private static final Map<String, Set<String>> FIXTURES = expectedFixtures();

    private static Map<String, Set<String>> expectedFixtures() {
        Map<String, Set<String>> expected = new LinkedHashMap<>();
        expected.put("NoPackageFixture.java", Set.of(SourceRules.MISSING_PACKAGE));
        expected.put("OutsideNamespaceFixture.java", Set.of(SourceRules.PACKAGE_OUTSIDE_NAMESPACE));
        expected.put("BannedPackageFixture.java", Set.of(SourceRules.BANNED_PACKAGE));
        expected.put("UnassignedPackageFixture.java", Set.of(SourceRules.UNASSIGNED_PACKAGE));
        expected.put("LongFileFixture.java", Set.of(SourceRules.FILE_TOO_LONG));
        expected.put("StaticStateFixture.java", Set.of(SourceRules.STATIC_MUTABLE_FIELD));
        expected.put("StaticFinalRegistryFixture.java", Set.of(SourceRules.STATIC_MUTABLE_FIELD));
        expected.put("InterfaceFieldFixture.java", Set.of(SourceRules.STATIC_MUTABLE_FIELD));
        expected.put("MultiLineStaticFixture.java", Set.of(SourceRules.STATIC_MUTABLE_FIELD));
        expected.put("StaticFinalArrayFixture.java", Set.of(SourceRules.STATIC_MUTABLE_FIELD));
        expected.put("PackageLiteralFixture.java", Set.of(SourceRules.PACKAGE_NAME_LITERAL));
        expected.put("TextBlockPackageFixture.java", Set.of(SourceRules.PACKAGE_NAME_LITERAL));
        expected.put("RelativeResourceFixture.java", Set.of(SourceRules.RELATIVE_RESOURCE));
        expected.put("VariableResourceFixture.java", Set.of(SourceRules.RELATIVE_RESOURCE));
        expected.put("ServiceLoaderFixture.java", Set.of(SourceRules.SERVICE_LOADER));
        expected.put("ThreadLocalFixture.java", Set.of(SourceRules.THREAD_LOCAL));
        expected.put("InheritableThreadLocalFixture.java", Set.of(SourceRules.THREAD_LOCAL));
        expected.put("StdoutFixture.java", Set.of(SourceRules.SYSTEM_OUT_ERR));
        expected.put("PrintStackTraceFixture.java", Set.of(SourceRules.PRINT_STACK_TRACE));
        expected.put("ThreadFixture.java", Set.of(SourceRules.THREAD_CREATION));
        expected.put("VirtualThreadFixture.java", Set.of(SourceRules.THREAD_CREATION));
        expected.put("ThreadPoolExecutorFixture.java", Set.of(SourceRules.THREAD_CREATION));
        expected.put("CompletableFutureAsyncFixture.java", Set.of(SourceRules.THREAD_CREATION));
        expected.put("SetAccessibleFixture.java", Set.of(SourceRules.SET_ACCESSIBLE));
        expected.put("TrySetAccessibleFixture.java", Set.of(SourceRules.SET_ACCESSIBLE));
        expected.put("MethodHandlesFixture.java", Set.of(SourceRules.SET_ACCESSIBLE));
        expected.put("ClassForNameFixture.java", Set.of(SourceRules.SET_ACCESSIBLE));
        expected.put("PlatformClassLookupFixture.java", Set.of(SourceRules.PLATFORM_CLASS_LOOKUP));
        expected.put("ExitFixture.java", Set.of(SourceRules.PROCESS_OR_NETWORK));
        expected.put("ProcessBuilderFixture.java", Set.of(SourceRules.PROCESS_OR_NETWORK));
        expected.put("StaticImportExitFixture.java", Set.of(SourceRules.PROCESS_OR_NETWORK));
        expected.put("BukkitFixture.java", Set.of(SourceRules.BUKKIT_STATIC_OUTSIDE_PLATFORM));
        expected.put(
                "BukkitMethodReferenceFixture.java",
                Set.of(SourceRules.BUKKIT_STATIC_OUTSIDE_PLATFORM));
        expected.put(
                "StaticImportBukkitFixture.java",
                Set.of(SourceRules.BUKKIT_STATIC_OUTSIDE_PLATFORM));
        return expected;
    }

    @Test
    void everyRuleFiresOnItsFixture() {
        Path fixtures = fixturesRoot().resolve("violations");
        SourceRules.Scan scan = SourceRules.fixtureTree(fixtures, MAX_LINES).scan();
        assertThat(scan.files()).isNotEmpty();

        Set<String> actualRules =
                scan.violations().stream().map(Violation::rule).collect(Collectors.toSet());
        assertThat(actualRules)
                .as("rules that fired: %s%nviolations: %s", actualRules, scan.messages())
                .containsAll(EXPECTED_RULES);

        for (Map.Entry<String, Set<String>> expected : FIXTURES.entrySet()) {
            List<String> fired =
                    scan.violations().stream()
                            .filter(violation -> violation.file().endsWith("/" + expected.getKey()))
                            .map(Violation::rule)
                            .toList();
            assertThat(fired)
                    .as(
                            "%s should fire %s; all violations: %s",
                            expected.getKey(), expected.getValue(), scan.messages())
                    .containsAll(expected.getValue());
        }

        Set<String> expectedFiles = FIXTURES.keySet();
        for (SourceFile file : scan.files()) {
            assertThat(expectedFiles)
                    .as("fixture %s has no expected-rule entry", file.relativePath())
                    .anyMatch(file.relativePath()::endsWith);
        }

        assertThat(scan.violations())
                .filteredOn(violation -> violation.rule().equals(SourceRules.SERVICES_RESOURCE))
                .map(Violation::file)
                .as("META-INF/services fixture")
                .anyMatch(
                        file ->
                                file.endsWith(
                                        "META-INF/services/dev.akinova.zero.fixture.Provider"));
    }

    @Test
    void cleanFixturesProduceNoViolations() {
        Path clean = fixturesRoot().resolve("clean");
        SourceRules.Scan scan =
                SourceRules.fixtureTree(clean, SourceRules.DEFAULT_MAX_FILE_LINES).scan();
        assertThat(scan.files()).as("clean fixtures are scanned").isNotEmpty();
        assertThat(scan.violations())
                .as("clean fixtures must not trigger source rules: %s", scan.messages())
                .isEmpty();
    }

    private static Path fixturesRoot() {
        return RepoLayout.moduleDir("zero-qa").resolve("src/test/resources/fixtures");
    }
}
