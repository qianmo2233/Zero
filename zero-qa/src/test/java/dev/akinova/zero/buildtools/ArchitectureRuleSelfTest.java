package dev.akinova.zero.buildtools;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import dev.akinova.zero.RootFixture;
import dev.akinova.zero.api.command.FixtureCycleB;
import dev.akinova.zero.api.fixtures.ApiBukkitAccessFixture;
import dev.akinova.zero.api.fixtures.ApiFixture;
import dev.akinova.zero.api.fixtures.ApiInternalLeakFixture;
import dev.akinova.zero.bootstrap.fixtures.BootstrapPlatformFixture;
import dev.akinova.zero.data.fixtures.DataBukkitFixture;
import dev.akinova.zero.kernel.fixtures.KernelBukkitFixture;
import dev.akinova.zero.kernel.fixtures.KernelGameFixture;
import dev.akinova.zero.kernel.runtime.FixtureCycleA;
import dev.akinova.zero.kernel.runtime.internal.FixtureInternal;
import dev.akinova.zero.manager.ManagerFixture;
import dev.akinova.zero.platform.paper.PaperPlatform;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

/**
 * Proves that every production architecture rule detects its own violation. Each test imports only
 * the fixture(s) for that rule and asserts that the violation names the expected class, so a test
 * cannot pass because an unrelated fixture happened to be present.
 */
class ArchitectureRuleSelfTest {

    @Test
    void layerRuleDetectsTheKernelToApiBackEdge() {
        JavaClasses fixtures = classes(KernelGameFixture.class, ApiFixture.class);
        expectViolation(
                () -> ArchitectureRules.layers().check(fixtures),
                "KernelGameFixture",
                "ApiFixture");
    }

    @Test
    void sliceRuleDetectsTheRuntimeCommandCycle() {
        JavaClasses fixtures = classes(FixtureCycleA.class, FixtureCycleB.class);
        expectViolation(
                () -> ArchitectureRules.slicesAreFreeOfCycles().check(fixtures),
                "FixtureCycleA",
                "FixtureCycleB");
    }

    @Test
    void kernelRuleDetectsBukkitUse() {
        JavaClasses fixtures = classes(KernelBukkitFixture.class);
        expectViolation(
                () -> ArchitectureRules.kernelHasNoPlatformDependencies().check(fixtures),
                "KernelBukkitFixture");
    }

    @Test
    void dataRuleDetectsBukkitUse() {
        JavaClasses fixtures = classes(DataBukkitFixture.class);
        expectViolation(
                () -> ArchitectureRules.dataHasNoPaperDependencies().check(fixtures),
                "DataBukkitFixture");
    }

    @Test
    void bootstrapRuleDetectsAnImplementationImport() {
        JavaClasses fixtures = classes(BootstrapPlatformFixture.class, PaperPlatform.class);
        expectViolation(
                () -> ArchitectureRules.bootstrapHasNoImplementationDependencies().check(fixtures),
                "BootstrapPlatformFixture");
    }

    @Test
    void bukkitRuleDetectsAnApiAccess() {
        JavaClasses fixtures = classes(ApiBukkitAccessFixture.class);
        expectViolation(
                () ->
                        ArchitectureRules.bukkitEntryPointIsOnlyUsedInPlatformOrBootstrap()
                                .check(fixtures),
                "ApiBukkitAccessFixture");
    }

    @Test
    void packageRuleDetectsTheManagerPackage() {
        JavaClasses fixtures = classes(ManagerFixture.class);
        expectViolation(
                () -> ArchitectureRules.bannedPackageNames().check(fixtures), "ManagerFixture");
    }

    @Test
    void rootPackageRuleDetectsAnUnexpectedEntryType() {
        JavaClasses fixtures = classes(RootFixture.class);
        expectViolation(
                () -> ArchitectureRules.rootPackageContainsOnlyEntryTypes().check(fixtures),
                "RootFixture");
    }

    @Test
    void internalRuleDetectsACrossSliceLeak() {
        JavaClasses fixtures = classes(ApiInternalLeakFixture.class, FixtureInternal.class);
        expectViolation(
                () -> {
                    for (ArchRule rule :
                            ArchitectureRules.internalPackagesDoNotLeakAcrossSlices()) {
                        rule.check(fixtures);
                    }
                },
                "ApiInternalLeakFixture",
                "FixtureInternal");
    }

    private static JavaClasses classes(Class<?>... types) {
        return new ClassFileImporter().importClasses(types);
    }

    private static void expectViolation(ThrowingCallable callable, String... expectedClasses) {
        assertThatThrownBy(callable)
                .isInstanceOf(AssertionError.class)
                .satisfies(
                        error -> {
                            for (String expectedClass : expectedClasses) {
                                org.assertj.core.api.Assertions.assertThat(error.getMessage())
                                        .as(
                                                "violation message must name %s: %s",
                                                expectedClass, error.getMessage())
                                        .contains(expectedClass);
                            }
                        });
    }
}
