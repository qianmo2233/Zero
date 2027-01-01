package dev.akinova.zero.buildtools;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Enforces the generated API index, the layered public-type budgets and the Javadoc contract.
 *
 * <p>Refresh command (clean tree, no coverage gate needed):
 *
 * <pre>
 * ./mvnw -B -ntp -pl zero-qa -am test -Dtest=ApiIndexTest -DfailIfNoTests=false \
 *     -Dzero.api-index.write=true
 * </pre>
 */
class ApiIndexTest {

    @Test
    void committedIndexMatchesPublicSources() throws IOException {
        String generated = ApiIndex.render();
        Path committed = ApiIndex.committedPath();
        if (Boolean.getBoolean("zero.api-index.write")) {
            Files.writeString(committed, generated, StandardCharsets.UTF_8);
            return;
        }
        assertThat(committed).as("compatibility/api-index.json").isRegularFile();
        assertThat(Files.readString(committed, StandardCharsets.UTF_8))
                .as(
                        "compatibility/api-index.json is stale; refresh it with: ./mvnw -B -ntp"
                                + " -pl zero-qa -am test -Dtest=ApiIndexTest -DfailIfNoTests=false"
                                + " -Dzero.api-index.write=true")
                .isEqualTo(generated);
    }

    @Test
    void publicSurfaceStaysWithinLayeredBudgets() {
        List<ApiIndex.TypeEntry> entries = ApiIndex.collect();
        long topLevel = entries.stream().filter(entry -> !entry.nested()).count();
        long nested = entries.size() - topLevel;

        assertThat(topLevel)
                .as("top-level public types (budget %d)", ApiIndex.MAX_TOP_LEVEL_TYPES)
                .isPositive()
                .isLessThanOrEqualTo(ApiIndex.MAX_TOP_LEVEL_TYPES);
        assertThat(nested)
                .as("nested public types (budget %d)", ApiIndex.MAX_NESTED_TYPES)
                .isPositive()
                .isLessThanOrEqualTo(ApiIndex.MAX_NESTED_TYPES);

        assertThat(entries)
                .extracting(ApiIndex.TypeEntry::fullyQualifiedName)
                .contains(
                        "dev.akinova.zero.api.item.ItemSpec.Builder",
                        "dev.akinova.zero.api.ui.Form.TextField",
                        "dev.akinova.zero.api.runtime.scope.ZeroScope.Registration",
                        "dev.akinova.zero.kernel.data.DataStore.Transaction",
                        "dev.akinova.zero.api.runtime.listener.ZeroListener.Builder");

        String projectVersion = RepoLayout.projectVersion();
        for (ApiIndex.TypeEntry entry : entries) {
            assertThat(entry.since())
                    .as(
                            "%s @since must not be newer than the project version",
                            entry.fullyQualifiedName())
                    .matches("\\d+\\.\\d+\\.\\d+");
            assertThat(compareVersions(entry.since(), projectVersion))
                    .as(
                            "%s @since %s > project version %s",
                            entry.fullyQualifiedName(), entry.since(), projectVersion)
                    .isLessThanOrEqualTo(0);
            assertThat(entry.status()).isIn("experimental", "provisional", "stable");
            assertThat(Slices.UNASSIGNED).isNotEqualTo(Slices.layerOfPackage(entry.packageName()));
            assertThat(Slices.UNASSIGNED).isNotEqualTo(Slices.ofPackage(entry.packageName()));
            if (entry.nested()) {
                assertThat(entry.enclosing())
                        .as(
                                "nested type %s must name its enclosing type",
                                entry.fullyQualifiedName())
                        .isNotBlank();
                assertThat(entry.simpleName()).contains(".");
                assertThat(entry.fullyQualifiedName())
                        .isEqualTo(entry.enclosing() + "." + simpleSuffix(entry));
            } else {
                assertThat(entry.enclosing()).isNull();
                assertThat(entry.simpleName()).doesNotContain(".");
            }
        }
    }

    @Test
    void generatedIndexRecordsLayeredCountsAndVersion() {
        Map<String, Object> index = ApiIndex.build();
        assertThat(index.get("schemaVersion")).isEqualTo(2);
        assertThat(index.get("version")).isEqualTo(RepoLayout.projectVersion());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> types = (List<Map<String, Object>>) index.get("types");
        long nested = types.stream().filter(type -> type.containsKey("enclosing")).count();
        assertThat(index.get("typeCount")).isEqualTo(types.size());
        assertThat(index.get("topLevelTypeCount")).isEqualTo((int) (types.size() - nested));
        assertThat(index.get("nestedTypeCount")).isEqualTo((int) nested);
        assertThat(index.get("maxTopLevelTypes")).isEqualTo(ApiIndex.MAX_TOP_LEVEL_TYPES);
        assertThat(index.get("maxNestedTypes")).isEqualTo(ApiIndex.MAX_NESTED_TYPES);
        assertThat(ApiIndex.PLATFORM_TYPES)
                .contains("org.bukkit.entity.Player")
                .doesNotContain("org.bukkit.inventory.meta.ItemMeta");
    }

    private static String simpleSuffix(ApiIndex.TypeEntry entry) {
        String enclosingSimple =
                entry.enclosing().substring(entry.enclosing().lastIndexOf('.') + 1);
        return entry.simpleName().substring(enclosingSimple.length() + 1);
    }

    private static int compareVersions(String left, String right) {
        String[] leftParts = left.split("\\.");
        String[] rightParts = right.split("\\.");
        for (int index = 0; index < 3; index++) {
            int comparison =
                    Integer.compare(
                            Integer.parseInt(leftParts[index]),
                            Integer.parseInt(rightParts[index]));
            if (comparison != 0) {
                return comparison;
            }
        }
        return 0;
    }
}
