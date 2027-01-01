package dev.akinova.zero.buildtools;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Executable layer and slice rules over the production classes of the reactor.
 *
 * <p>No rule opts out of empty-should checks, and every test first asserts that the imported class
 * set is non-empty, so a misconfigured classpath cannot turn the architecture gate into a no-op.
 * {@code ArchitectureRuleSelfTest} proves each rule still detects its own violation.
 */
class ArchitectureTest {

    private static final int MINIMUM_PRODUCTION_CLASSES = 200;

    private static final JavaClasses PRODUCTION =
            new ClassFileImporter()
                    .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                    .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_PACKAGE_INFOS)
                    .importPackages("dev.akinova.zero");

    @Test
    void layersRespectDependencyDirection() {
        assertProductionImported();
        ArchitectureRules.layers().check(PRODUCTION);
    }

    @Test
    void slicesAreFreeOfCycles() {
        assertProductionImported();
        ArchitectureRules.slicesAreFreeOfCycles().check(PRODUCTION);
    }

    @Test
    void kernelIsPlatformFree() {
        assertProductionImported();
        ArchitectureRules.kernelHasNoPlatformDependencies().check(PRODUCTION);
    }

    @Test
    void dataIsPaperFree() {
        assertProductionImported();
        ArchitectureRules.dataHasNoPaperDependencies().check(PRODUCTION);
    }

    @Test
    void bootstrapDependsOnlyOnAbstractions() {
        assertProductionImported();
        ArchitectureRules.bootstrapHasNoImplementationDependencies().check(PRODUCTION);
    }

    @Test
    void bukkitEntryPointIsOnlyUsedInPlatformOrBootstrap() {
        assertProductionImported();
        ArchitectureRules.bukkitEntryPointIsOnlyUsedInPlatformOrBootstrap().check(PRODUCTION);
    }

    @Test
    void packageNamesFollowTheContract() {
        assertProductionImported();
        ArchitectureRules.bannedPackageNames().check(PRODUCTION);
    }

    @Test
    void rootPackageContainsOnlyEntryTypes() {
        assertProductionImported();
        ArchitectureRules.rootPackageContainsOnlyEntryTypes().check(PRODUCTION);
    }

    @Test
    void internalPackagesDoNotLeakAcrossSlices() {
        assertProductionImported();
        for (ArchRule rule : ArchitectureRules.internalPackagesDoNotLeakAcrossSlices()) {
            rule.check(PRODUCTION);
        }
    }

    @Test
    void productionClassesStayInsideTheZeroNamespace() {
        assertProductionImported();
        assertThat(PRODUCTION.stream())
                .allMatch(
                        javaClass -> javaClass.getPackageName().startsWith(ArchitectureRules.ZERO));
    }

    @Test
    void everyProductionClassIsAssignedToALayerAndSlice() {
        assertProductionImported();
        for (JavaClass productionClass : PRODUCTION) {
            String packageName = productionClass.getPackageName();
            assertThat(Slices.layerOfPackage(packageName))
                    .as("layer of %s", productionClass.getName())
                    .isNotEqualTo(Slices.UNASSIGNED);
            assertThat(Slices.ofPackage(packageName))
                    .as("slice of %s", productionClass.getName())
                    .isNotEqualTo(Slices.UNASSIGNED);
        }
        Set<String> layers =
                PRODUCTION.stream()
                        .map(javaClass -> Slices.layerOfPackage(javaClass.getPackageName()))
                        .collect(Collectors.toSet());
        assertThat(layers).contains("kernel", "api", "platform", "bootstrap");
        Set<String> slices =
                PRODUCTION.stream()
                        .map(javaClass -> Slices.ofPackage(javaClass.getPackageName()))
                        .collect(Collectors.toSet());
        assertThat(slices)
                .containsExactlyInAnyOrderElementsOf(
                        java.util.stream.Stream.concat(
                                        Slices.OWNED.stream(),
                                        java.util.stream.Stream.of(Slices.ENTRY))
                                .toList());
    }

    private static void assertProductionImported() {
        assertThat(PRODUCTION.size())
                .as("production classes imported for the architecture gate")
                .isGreaterThanOrEqualTo(MINIMUM_PRODUCTION_CLASSES);
    }
}
