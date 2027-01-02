package dev.akinova.zero.buildtools;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Guards the CI, release and supply-chain policy that the repository documents: pinned actions,
 * least-privilege permissions, real-server smoke semantics, safe publishing order, an SBOM/OSV
 * lane, Dependabot coverage and bounded JSON parsers.
 */
class CiWorkflowPolicyTest {

    private static final Path WORKFLOWS = RepoLayout.root().resolve(".github/workflows");

    @Test
    void actionsArePinnedToFullCommitShas() throws IOException {
        Pattern uses = Pattern.compile("^\\s*uses:\\s*(\\S+)");
        List<String> unpinned = new ArrayList<>();
        int count = 0;
        try (Stream<Path> files = Files.list(WORKFLOWS)) {
            for (Path file :
                    files.filter(path -> path.toString().endsWith(".yml")).sorted().toList()) {
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    Matcher matcher = uses.matcher(line);
                    if (!matcher.find()) {
                        continue;
                    }
                    String reference = matcher.group(1);
                    if (reference.startsWith("./")) {
                        continue;
                    }
                    count++;
                    int at = reference.lastIndexOf('@');
                    if (at < 0 || !reference.substring(at + 1).matches("[0-9a-f]{40}")) {
                        unpinned.add(file.getFileName() + ": " + reference);
                    }
                }
            }
        }
        assertThat(count).as("pinned action uses").isGreaterThanOrEqualTo(15);
        assertThat(unpinned).as("actions must be pinned by commit SHA").isEmpty();
    }

    @Test
    void workflowsDeclareLeastPrivilegePermissions() throws IOException {
        String ci = workflow("ci.yml");
        assertThat(ci)
                .as("CI defaults to read-only contents")
                .contains("permissions:\n  contents: read");
        String release = workflow("release.yml");
        assertThat(release)
                .as("release needs contents: write to create the GitHub release")
                .contains("permissions:\n  contents: write");
        assertThat(ci).doesNotContain("pages: write", "id-token: write");
        String adr = workflow("adr-check.yml");
        assertThat(adr)
                .as("ADR check reads pull request files")
                .contains("contents: read", "pull-requests: read");
    }

    @Test
    void smokeJobsValidateBundlesWithoutSecretsAndSkipExplicitly() throws IOException {
        String ci = workflow("ci.yml");
        assertThat(ci)
                .as("smoke jobs always validate the self-contained bundle")
                .contains(
                        "./scripts/paper-smoke.sh --bundle-only",
                        "./scripts/folia-smoke.sh --bundle-only");
        assertThat(ci)
                .as("a missing server secret must be an explicit warning and summary, not silence")
                .contains(
                        "::warning title=Real Paper smoke skipped::",
                        "::warning title=Real Folia smoke skipped::",
                        "Real server run: **SKIPPED**");
        assertThat(ci)
                .as("the old silent skip must be gone")
                .doesNotContain("skipping the real-server smoke job");
        assertThat(ci)
                .as("the required verify lane exercises the relocated smoke artifact")
                .contains("clean verify -P relocation", "zero-paper-*-relocated.jar");
    }

    @Test
    void releasePublishesAndVerifiesBeforeCreatingTheGitHubRelease() throws IOException {
        String release = workflow("release.yml");
        assertThat(release)
                .as(
                        "release refuses to create a GitHub release when Central credentials are missing")
                .doesNotContain("skipping deployment")
                .contains(
                        "Missing Central/GPG secrets",
                        "The release must publish to Maven Central before a GitHub release is created.");
        assertThat(release)
                .as("the release tag must be a signed annotated tag verified with git verify-tag")
                .contains("Verify the signed release tag", "git verify-tag", "BEGIN PGP SIGNATURE");
        assertThat(release)
                .as("temporary GPG home and Maven settings are cleaned up")
                .contains(
                        "export GNUPGHOME=\"$(mktemp -d)\"",
                        "rm -rf \"$GNUPGHOME\"",
                        "rm -f \"$HOME/.m2/settings.xml\"",
                        "trap cleanup EXIT");
        assertThat(release)
                .as("the release waits for Central to expose the artifact")
                .contains(
                        "Verify that the release is visible on Maven Central",
                        "repo1.maven.org/maven2/dev/akinova/zero-paper");
        int publish = release.indexOf("name: Publish to Maven Central");
        int central = release.indexOf("name: Verify that the release is visible on Maven Central");
        int create = release.indexOf("name: Create the release");
        assertThat(publish).as("publish step order").isPositive();
        assertThat(central).as("Central verification runs after publish").isGreaterThan(publish);
        assertThat(create).as("GitHub release is created last").isGreaterThan(central);
        assertThat(release)
                .as("release verification runs the deep relocation lane")
                .contains("clean verify -P relocation");
    }

    @Test
    void supplyChainLaneAndDependabotCoverTheBuild() throws IOException {
        String ci = workflow("ci.yml");
        assertThat(ci)
                .contains(
                        "supply-chain:",
                        "package dependency:list",
                        "scripts/supply-chain.py --scan");
        assertThat(ci).contains("zero-sbom.cdx.json", "osv-report.json");
        String dependabot = read(".github/dependabot.yml");
        assertThat(dependabot)
                .contains("package-ecosystem: maven", "package-ecosystem: github-actions")
                .contains("directory: /examples/hello-zero");
        Path supplyChain = RepoLayout.root().resolve("scripts/supply-chain.py");
        assertThat(supplyChain).isRegularFile();
        String script = Files.readString(supplyChain, StandardCharsets.UTF_8);
        for (String module : List.of("zero-database", "zero-ultraft", "zero-particle")) {
            assertThat(script).contains(module + "/target/dependencies.txt");
        }
        assertThat(script)
                .as("OSV findings only block compile/runtime dependencies")
                .contains("api.osv.dev/v1/querybatch", "compile", "runtime", "BLOCKING");
    }

    @Test
    void jsonParsersKeepDepthAndSizeLimits() throws IOException {
        String itemParser = read("zero-api/src/main/java/dev/akinova/zero/api/item/Json.java");
        assertThat(itemParser)
                .contains("MAX_DEPTH", "MAX_INPUT_LENGTH")
                .containsPattern("MAX_DEPTH\\s*=\\s*\\d+")
                .containsPattern("depth\\s*>\\s*MAX_DEPTH")
                .containsPattern("length\\(\\)\\s*>\\s*MAX_INPUT_LENGTH");
        String itemTests =
                read(
                        "zero-api/src/test/java/dev/akinova/zero/api/item/ItemSnapshotValidationTest.java");
        assertThat(itemTests)
                .as("item snapshot tests cover excessive nesting and size")
                .contains("deeplyNestedAndOversizedSnapshotsAreRejected", "Json.MAX_INPUT_LENGTH");

        String dataParser =
                read("zero-data/src/main/java/dev/akinova/zero/data/internal/Json.java");
        assertThat(dataParser)
                .contains("MAX_DEPTH", "MAX_DOCUMENT_CHARS")
                .containsPattern("MAX_DEPTH\\s*=\\s*\\d+")
                .containsPattern("MAX_DOCUMENT_CHARS\\s*=")
                .containsPattern("depth\\s*>\\s*MAX_DEPTH")
                .containsPattern("length\\(\\)\\s*>\\s*MAX_DOCUMENT_CHARS");
        String dataTests =
                read(
                        "zero-data/src/test/java/dev/akinova/zero/data/internal/DataRegressionTest.java");
        assertThat(dataTests)
                .as("data tests cover deeply nested corrupt documents")
                .contains("deeplyNestedCorruptJsonIsQuarantined");
    }

    @Test
    void smokeScriptsAreExecutableAndSelfContained() throws IOException {
        for (String script :
                List.of(
                        "scripts/paper-smoke.sh",
                        "scripts/folia-smoke.sh",
                        "scripts/smoke-bundle.sh",
                        "scripts/smoke-common.sh")) {
            Path path = RepoLayout.root().resolve(script);
            assertThat(path).as("%s exists", script).isRegularFile();
            assertThat(Files.isExecutable(path)).as("%s is executable", script).isTrue();
        }
        String common = read("scripts/smoke-common.sh");
        assertThat(common)
                .as("the smoke script waits for readiness, sends zero-smoke and checks clean stop")
                .contains(
                        "Done (",
                        "zero-smoke",
                        "ZERO-SMOKE OK",
                        "printf 'stop\\n'",
                        "Error occurred while");
        String demoPlugin = read("examples/zero-demo/src/main/resources/plugin.yml");
        assertThat(demoPlugin)
                .as("the Folia smoke path uses a Folia-declared demo plugin")
                .contains("folia-supported: true")
                .doesNotContain("libraries:");
    }

    private static String workflow(String name) throws IOException {
        return read(".github/workflows/" + name);
    }

    private static String read(String relative) throws IOException {
        Path path = RepoLayout.root().resolve(relative);
        assertThat(path).as("file %s", relative).isRegularFile();
        return Files.readString(path, StandardCharsets.UTF_8);
    }
}
