package dev.akinova.zero.buildtools;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Enforces the closed platform-type allowlist in every public API signature position (ADR-0003,
 * ARCH-Z09): fields, methods, constructors, generics, arrays, varargs, superclasses, interfaces and
 * type-parameter bounds of the kernel and game layers. The allowlist itself is single-sourced in
 * {@link PlatformTypes} and exported verbatim by the API index.
 */
class PlatformTypeAllowlistTest {

    private static final JavaClasses PRODUCTION =
            new ClassFileImporter()
                    .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                    .importPackages("dev.akinova.zero");

    @Test
    void onlyAllowlistedPlatformTypesAppearInGameAndKernelSignatures() {
        assertThat(PRODUCTION).isNotEmpty();
        List<Violation> violations = PlatformTypes.check(PRODUCTION);
        assertThat(violations)
                .as(
                        "public signatures may only expose the controlled platform types: %s",
                        violations)
                .isEmpty();
    }

    @Test
    void allowlistIsClosedAndSharedWithTheIndex() {
        assertThat(PlatformTypes.ALLOWED).doesNotHaveDuplicates().isNotEmpty();
        assertThat(ApiIndex.PLATFORM_TYPES).isEqualTo(PlatformTypes.ALLOWED);

        Map<String, Object> generated = ApiIndex.build();
        assertThat(generated.get("platformTypes")).isEqualTo(PlatformTypes.ALLOWED);

        assertThat(PlatformTypes.ALLOWED)
                .doesNotContain(
                        "org.bukkit.inventory.Inventory",
                        "org.bukkit.inventory.meta.ItemMeta",
                        "org.bukkit.configuration.ConfigurationSection",
                        "org.bukkit.command.Command",
                        "org.bukkit.scheduler.BukkitTask");

        Set<String> used = PlatformTypes.usedAllowlistedTypes(PRODUCTION);
        assertThat(used)
                .as(
                        "every allowlisted type is used in a public API signature; dead allowlist entries must be removed")
                .containsExactlyInAnyOrderElementsOf(PlatformTypes.ALLOWED);
    }

    @Test
    void kernelAndGameClassesAreCovered() {
        Set<String> packages =
                PRODUCTION.stream()
                        .map(JavaClass::getPackageName)
                        .filter(
                                name ->
                                        name.startsWith("dev.akinova.zero.api")
                                                || name.startsWith("dev.akinova.zero.kernel"))
                        .collect(Collectors.toSet());
        assertThat(packages)
                .as("api and kernel packages inspected by the signature gate")
                .anyMatch(name -> name.startsWith("dev.akinova.zero.api"))
                .anyMatch(name -> name.startsWith("dev.akinova.zero.kernel"));
    }
}
