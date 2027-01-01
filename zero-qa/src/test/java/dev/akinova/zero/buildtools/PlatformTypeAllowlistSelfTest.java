package dev.akinova.zero.buildtools;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import dev.akinova.zero.api.leak.ArrayParameterLeakFixture;
import dev.akinova.zero.api.leak.ArrayReturnLeakFixture;
import dev.akinova.zero.api.leak.ClassBoundLeakFixture;
import dev.akinova.zero.api.leak.ConstructorLeakFixture;
import dev.akinova.zero.api.leak.FieldLeakFixture;
import dev.akinova.zero.api.leak.GenericBoundLeakFixture;
import dev.akinova.zero.api.leak.GenericParameterLeakFixture;
import dev.akinova.zero.api.leak.GenericReturnLeakFixture;
import dev.akinova.zero.api.leak.InterfaceLeakFixture;
import dev.akinova.zero.api.leak.NestedAllowlistedFixture;
import dev.akinova.zero.api.leak.StaticFieldLeakFixture;
import dev.akinova.zero.api.leak.SuperclassLeakFixture;
import dev.akinova.zero.api.leak.VarargsLeakFixture;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Proves that every public-signature leak shape is detected by the allowlist gate. */
class PlatformTypeAllowlistSelfTest {

    private static final List<Class<?>> LEAK_FIXTURES =
            List.of(
                    FieldLeakFixture.class,
                    StaticFieldLeakFixture.class,
                    GenericReturnLeakFixture.class,
                    GenericParameterLeakFixture.class,
                    ArrayReturnLeakFixture.class,
                    ArrayParameterLeakFixture.class,
                    VarargsLeakFixture.class,
                    SuperclassLeakFixture.class,
                    InterfaceLeakFixture.class,
                    GenericBoundLeakFixture.class,
                    ClassBoundLeakFixture.class,
                    ConstructorLeakFixture.class);

    @Test
    void everyLeakShapeIsDetected() {
        for (Class<?> fixture : LEAK_FIXTURES) {
            JavaClasses classes = new ClassFileImporter().importClasses(fixture);
            List<Violation> violations = PlatformTypes.check(classes);
            assertThat(violations)
                    .as("%s must be rejected by the signature allowlist", fixture.getSimpleName())
                    .isNotEmpty();
            assertThat(violations)
                    .as("violation must name the offending fixture")
                    .anyMatch(violation -> violation.detail().contains(fixture.getName()));
        }
    }

    @Test
    void nestedTypesOfAllowlistedBasesPass() {
        JavaClasses classes = new ClassFileImporter().importClasses(NestedAllowlistedFixture.class);
        assertThat(PlatformTypes.check(classes)).isEmpty();
    }
}
