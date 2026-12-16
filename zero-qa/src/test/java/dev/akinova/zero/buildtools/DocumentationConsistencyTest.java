package dev.akinova.zero.buildtools;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;

/**
 * Keeps the release-facing documents on the same version, access-mode and API-surface facts as the
 * build. Facts are derived from the POM and the generated API index instead of being duplicated in
 * the test.
 */
class DocumentationConsistencyTest {

    @Test
    void publicDocumentsUseTheCurrentVersionAndBaseline() throws IOException {
        String version = RepoLayout.projectVersion();
        String readme = read("README.md");
        String readmeZh = read("README.zh-CN.md");
        String project = read("PROJECT.md");
        String compat = read("COMPATIBILITY.md");
        String rules = read("docs/architecture/rules.md");
        String errors = read("docs/error-codes/README.md");
        String debt = read("docs/architecture/debt.md");

        assertThat(readme).contains(version).doesNotContain("M4 in progress");
        assertThat(readmeZh).contains(version);
        assertThat(project).contains("Baseline: `" + version + "`");
        assertThat(compat).contains("Baseline: `" + version + "`");
        assertThat(rules).contains("Baseline: `" + version + "`");
        assertThat(errors).contains("Baseline: `" + version + "`");
        assertThat(debt).contains("Baseline: `" + version + "`");
        assertThat(readme).doesNotContain("M0 (current)").doesNotContain("five decisions");
        assertThat(rules).doesNotContain("rule budget is 20");
        assertThat(read("docs/releases/" + version + ".md")).isNotBlank();
    }

    @Test
    void changelogStartsWithTheCurrentRelease() throws IOException {
        String changelog = read("CHANGELOG.md");
        Matcher heading = Pattern.compile("(?m)^## \\[([^\\]]+)\\]").matcher(changelog);
        assertThat(heading.find()).as("CHANGELOG must contain a release heading").isTrue();
        assertThat(heading.group(1))
                .as("the latest CHANGELOG heading must be the current release")
                .isEqualTo(RepoLayout.projectVersion());
    }

    @Test
    void accessModeAndApiVersionAreConsistent() throws IOException {
        String apiVersion = "1.21";
        assertThat(read("README.md")).contains("api-version: '" + apiVersion + "'");
        assertThat(read("README.zh-CN.md")).contains("api-version: '" + apiVersion + "'");
        assertThat(read("COMPATIBILITY.md"))
                .contains("| Minecraft API version | `" + apiVersion + "`");
        for (String example : List.of("zero-demo", "zero-demo-libraries", "zero-plain")) {
            assertThat(read("examples/" + example + "/src/main/resources/plugin.yml"))
                    .as("%s plugin.yml", example)
                    .contains("api-version: '" + apiVersion + "'");
        }
        assertThat(read("docs/quickstart.md")).contains("api-version: '" + apiVersion + "'");
        assertThat(read("docs/quickstart.zh-CN.md")).contains("api-version: '" + apiVersion + "'");
    }

    @Test
    void pomVersionsMatchDocumentedToolchain() throws IOException {
        Document root = Poms.parse(RepoLayout.root().resolve("pom.xml"));
        String paper = Poms.property(root, "paper.version");
        String adventure = Poms.property(root, "adventure.version");
        String java = Poms.property(root, "java.version");
        String junit = Poms.property(root, "junit.version");
        String assertj = Poms.property(root, "assertj.version");
        String archunit = Poms.property(root, "archunit.version");
        String spotless = Poms.property(root, "spotless-maven-plugin.version");
        String formatter = Poms.property(root, "google-java-format.version");

        String compat = read("COMPATIBILITY.md");
        assertThat(compat).contains(paper);
        assertThat(compat).contains("Adventure `" + adventure + "`");
        assertThat(compat).contains("| Java | " + java + " |");

        String project = read("PROJECT.md");
        assertThat(project)
                .contains(paper, "Adventure | `" + adventure + "`")
                .contains("JUnit " + junit)
                .contains("AssertJ " + assertj)
                .contains("ArchUnit " + archunit)
                .contains("Spotless " + spotless)
                .contains("google-java-format " + formatter)
                .contains("| JDK | " + java + " ");
        assertThat(read("README.md")).contains("JDK " + java);
    }

    @Test
    void apiIndexCountsAndBudgetsAreDocumentedEverywhere() throws IOException {
        String version = RepoLayout.projectVersion();
        Map<String, Object> index = ApiIndex.build();
        int total = (Integer) index.get("typeCount");
        int topLevel = (Integer) index.get("topLevelTypeCount");
        int nested = (Integer) index.get("nestedTypeCount");
        int maxTopLevel = ApiIndex.MAX_TOP_LEVEL_TYPES;
        int maxNested = ApiIndex.MAX_NESTED_TYPES;

        String committed = read("compatibility/api-index.json");
        assertThat(committed)
                .contains("\"schemaVersion\": 2")
                .contains("\"version\": \"" + version + "\"")
                .contains("\"typeCount\": " + total)
                .contains("\"topLevelTypeCount\": " + topLevel)
                .contains("\"nestedTypeCount\": " + nested)
                .contains("\"maxTopLevelTypes\": " + maxTopLevel)
                .contains("\"maxNestedTypes\": " + maxNested);

        assertThat(read("COMPATIBILITY.md"))
                .contains(maxTopLevel + " top-level types")
                .contains(maxNested + " nested public types")
                .contains(
                        topLevel
                                + " top-level + "
                                + nested
                                + " nested = "
                                + total
                                + " public types");

        String websiteEnglish = read("website/content/docs/en/api-reference/index.mdx");
        assertThat(websiteEnglish)
                .contains(maxTopLevel + " top-level types")
                .contains(maxNested + " nested public types")
                .contains(
                        "`"
                                + version
                                + "` index contains "
                                + topLevel
                                + " top-level and "
                                + nested
                                + " nested")
                .contains("entries (" + total + " total)");

        String websiteChinese = read("website/content/docs/zh-CN/api-reference/index.mdx");
        assertThat(websiteChinese)
                .contains("`" + version + "`")
                .contains(maxTopLevel + " 个顶层类型")
                .contains(maxNested + " 个公开嵌套类型")
                .contains(topLevel + " 个顶层与 " + nested + " 个嵌套")
                .contains("共 " + total + " 个");
    }

    @Test
    void quickstartAndExamplesPointAtTheCurrentVersion() throws IOException {
        String version = RepoLayout.projectVersion();
        for (String guide : List.of("docs/quickstart.md", "docs/quickstart.zh-CN.md")) {
            String content = read(guide);
            assertThat(content)
                    .as("%s zero-paper version", guide)
                    .contains("<version>" + version + "</version>")
                    .contains("dev.akinova:zero-paper:" + version);
        }
        for (String example : List.of("zero-demo", "zero-demo-libraries", "zero-plain")) {
            assertThat(read("examples/" + example + "/README.md"))
                    .as("%s README version", example)
                    .contains(version);
        }
    }

    @Test
    void adrIndexAndMigrationDocumentArePresent() throws IOException {
        String index = read("docs/adr/README.md");
        assertThat(index).contains("0007-data-slice-and-async-json.md");
        assertThat(index).contains("0008-ui-dialog-and-item-mechanism.md");
        assertThat(index).contains("0009-release-and-publishing.md");
        assertThat(index).contains("0010-api-budget-and-v02-surface.md");
        assertThat(index).contains("0013-ten-modules-three-artifacts.md");
        assertThat(index).contains("0014-platform-spi-and-explicit-injection.md");
        assertThat(index).contains("0024-resource-scopes.md");
        assertThat(read("docs/migration/ultitools.md")).contains("Entity<String>");
        assertThat(read("docs/deprecation.md")).contains("0.2.0");
    }

    private static String read(String relative) throws IOException {
        Path path = RepoLayout.root().resolve(relative);
        assertThat(path).as("documentation file %s", relative).isRegularFile();
        return Files.readString(path, StandardCharsets.UTF_8);
    }
}
