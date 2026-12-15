package dev.akinova.zero.buildtools;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

/** Proves that every production architecture rule detects its corresponding violation. */
class ArchitectureRuleSelfTest {

    private static final JavaClasses FIXTURES =
            new ClassFileImporter()
                    .importClasses(
                            dev.akinova.zero.kernel.fixtures.KernelBukkitFixture.class,
                            dev.akinova.zero.kernel.fixtures.KernelGameFixture.class,
                            dev.akinova.zero.api.fixtures.ApiFixture.class,
                            dev.akinova.zero.api.fixtures.ApiBukkitAccessFixture.class,
                            dev.akinova.zero.api.fixtures.ApiInternalLeakFixture.class,
                            dev.akinova.zero.bootstrap.fixtures.BootstrapPlatformFixture.class,
                            dev.akinova.zero.kernel.runtime.internal.FixtureInternal.class,
                            dev.akinova.zero.kernel.runtime.FixtureCycleA.class,
                            dev.akinova.zero.api.command.FixtureCycleB.class,
                            dev.akinova.zero.manager.ManagerFixture.class,
                            dev.akinova.zero.RootFixture.class,
                            dev.akinova.zero.data.fixtures.DataBukkitFixture.class);

    @Test
    void layerRuleDetectsTheKernelToApiBackEdge() {
        expectViolation(() -> ArchitectureRules.layers().allowEmptyShould(true).check(FIXTURES));
    }

    @Test
    void sliceRuleDetectsTheRuntimeCommandCycle() {
        expectViolation(() -> ArchitectureRules.slicesAreFreeOfCycles().check(FIXTURES));
    }

    @Test
    void kernelRuleDetectsBukkitUse() {
        expectViolation(() -> ArchitectureRules.kernelHasNoPlatformDependencies().check(FIXTURES));
    }

    @Test
    void dataRuleDetectsBukkitUse() {
        expectViolation(() -> ArchitectureRules.dataHasNoPaperDependencies().check(FIXTURES));
    }

    @Test
    void bootstrapRuleDetectsAnImplementationImport() {
        expectViolation(
                () -> ArchitectureRules.bootstrapHasNoImplementationDependencies().check(FIXTURES));
    }

    @Test
    void bukkitRuleDetectsAnApiAccess() {
        expectViolation(
                () ->
                        ArchitectureRules.bukkitEntryPointIsOnlyUsedInPlatformOrBootstrap()
                                .check(FIXTURES));
    }

    @Test
    void packageRuleDetectsTheManagerPackage() {
        expectViolation(() -> ArchitectureRules.bannedPackageNames().check(FIXTURES));
    }

    @Test
    void rootPackageRuleDetectsAnUnexpectedEntryType() {
        expectViolation(
                () -> ArchitectureRules.rootPackageContainsOnlyEntryTypes().check(FIXTURES));
    }

    @Test
    void internalRuleDetectsACrossSliceLeak() {
        expectViolation(
                () -> {
                    for (ArchRule rule :
                            ArchitectureRules.internalPackagesDoNotLeakAcrossSlices()) {
                        rule.check(FIXTURES);
                    }
                });
    }

    private static void expectViolation(ThrowingCallable callable) {
        assertThatThrownBy(callable).isInstanceOf(AssertionError.class);
    }
}
