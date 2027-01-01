package dev.akinova.zero.buildtools;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Proves that the API index rejects unassigned packages and missing nested documentation. */
class ApiIndexSelfTest {

    @TempDir Path temp;

    @Test
    void rejectsPublicTypesInUnassignedPackages() throws IOException {
        write(
                "dev/akinova/zero/weird/Unassigned.java",
                source("dev.akinova.zero.weird", "Unassigned"));
        assertThatThrownBy(() -> ApiIndex.collect(scan()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("unassigned");
    }

    @Test
    void indexesNestedPublicTypesWithEnclosingType() throws IOException {
        write(
                "dev/akinova/zero/api/runtime/Outer.java",
                """
                package dev.akinova.zero.api.runtime;

                /** Outer type. @since 0.10.0 */
                public final class Outer {
                    /** Nested type. @since 0.10.0 */
                    public static final class Inner {
                        /** Deeply nested type. @since 0.10.0 */
                        public static final class Deep {}
                    }

                    /** Package-private nested type is not public API. */
                    static final class Hidden {
                        public static final class NotPublic {}
                    }
                }

                /** Package-private outer type is not public API. */
                final class HiddenOuter {
                    public static final class Nested {}
                }
                """);
        List<ApiIndex.TypeEntry> entries = ApiIndex.collect(scan());
        assertThat(entries)
                .extracting(ApiIndex.TypeEntry::fullyQualifiedName)
                .containsExactly(
                        "dev.akinova.zero.api.runtime.Outer",
                        "dev.akinova.zero.api.runtime.Outer.Inner",
                        "dev.akinova.zero.api.runtime.Outer.Inner.Deep");
        ApiIndex.TypeEntry inner =
                entries.stream()
                        .filter(entry -> entry.simpleName().equals("Outer.Inner"))
                        .findFirst()
                        .orElseThrow();
        assertThat(inner.enclosing()).isEqualTo("dev.akinova.zero.api.runtime.Outer");
        assertThat(inner.nested()).isTrue();
        ApiIndex.TypeEntry deep =
                entries.stream()
                        .filter(entry -> entry.simpleName().equals("Outer.Inner.Deep"))
                        .findFirst()
                        .orElseThrow();
        assertThat(deep.enclosing()).isEqualTo("dev.akinova.zero.api.runtime.Outer.Inner");
    }

    @Test
    void rejectsNestedTypesWithoutSince() throws IOException {
        write(
                "dev/akinova/zero/api/runtime/NoSince.java",
                """
                package dev.akinova.zero.api.runtime;

                /** Outer. @since 0.10.0 */
                public final class NoSince {
                    /** Nested type without a since tag. */
                    public static final class MissingSince {}
                }
                """);
        assertThatThrownBy(() -> ApiIndex.collect(scan()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("NoSince.MissingSince")
                .hasMessageContaining("@since");
    }

    @Test
    void rejectsNestedTypesWithoutJavadoc() throws IOException {
        write(
                "dev/akinova/zero/api/runtime/NoJavadoc.java",
                """
                package dev.akinova.zero.api.runtime;

                /** Outer. @since 0.10.0 */
                public final class NoJavadoc {
                    public static final class Undocumented {}
                }
                """);
        assertThatThrownBy(() -> ApiIndex.collect(scan()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("NoJavadoc.Undocumented")
                .hasMessageContaining("Javadoc");
    }

    @Test
    void ignoresInternalPackagesIncludingNestedPublicTypes() throws IOException {
        write(
                "dev/akinova/zero/api/runtime/internal/InternalHolder.java",
                """
                package dev.akinova.zero.api.runtime.internal;

                public final class InternalHolder {
                    public static final class PublicNested {}
                }
                """);
        assertThat(ApiIndex.collect(scan())).isEmpty();
    }

    @Test
    void enforcesTheNestedTypeBudget() throws IOException {
        StringBuilder types = new StringBuilder();
        for (int index = 0; index < ApiIndex.MAX_NESTED_TYPES + 1; index++) {
            types.append(
                    """

                        /** Nested. @since 0.10.0 */
                        public static final class N"""
                            + index
                            + " {}\n");
        }
        write(
                "dev/akinova/zero/api/runtime/TooMany.java",
                "package dev.akinova.zero.api.runtime;\n\n"
                        + "/** Outer. @since 0.10.0 */\n"
                        + "public final class TooMany {\n"
                        + types
                        + "}\n");
        assertThatThrownBy(() -> ApiIndex.collect(scan()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("nested types")
                .hasMessageContaining(String.valueOf(ApiIndex.MAX_NESTED_TYPES));
    }

    private SourceRules.Scan scan() {
        return SourceRules.fixtureTree(temp, SourceRules.DEFAULT_MAX_FILE_LINES).scan();
    }

    private void write(String relative, String content) throws IOException {
        Path file = temp.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }

    private static String source(String packageName, String simpleName) {
        return "package "
                + packageName
                + ";\n\n/** Public type. @since 0.10.0 */\npublic final class "
                + simpleName
                + " {}\n";
    }
}
