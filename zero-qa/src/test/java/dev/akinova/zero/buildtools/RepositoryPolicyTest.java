package dev.akinova.zero.buildtools;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Governance documents, contract package documentation, error catalog and debt ledger. */
class RepositoryPolicyTest {

    private static final List<String> CONTRACT_PACKAGES =
            List.of(
                    "kernel.runtime",
                    "kernel.runtime.spi",
                    "kernel.command",
                    "kernel.command.annotation",
                    "kernel.config",
                    "kernel.config.spi",
                    "kernel.text",
                    "kernel.text.spi",
                    "kernel.data",
                    "kernel.data.spi",
                    "api.runtime",
                    "api.runtime.execution",
                    "api.runtime.selection",
                    "api.runtime.signal",
                    "api.runtime.listener",
                    "api.runtime.scope",
                    "api.runtime.spi",
                    "api.entry",
                    "api.command",
                    "api.command.spi",
                    "api.config.spi",
                    "api.text",
                    "api.item",
                    "api.item.spi",
                    "api.ui",
                    "api.ui.spi");

    private static final List<String> PLATFORM_ENTRY_PACKAGES =
            List.of("platform.paper", "platform.folia");

    private static final List<String> REQUIRED_DOCUMENTS =
            List.of(
                    "README.md",
                    "README.zh-CN.md",
                    "PROJECT.md",
                    "COMPATIBILITY.md",
                    "CONTRIBUTING.md",
                    "CHANGELOG.md",
                    "LICENSE",
                    "docs/README.md",
                    "docs/zero-design.md",
                    "docs/adr/README.md",
                    "docs/architecture/current-tree.md",
                    "docs/architecture/owners.md",
                    "docs/architecture/rules.md",
                    "docs/architecture/debt.md",
                    "docs/error-codes/README.md",
                    "docs/migration/ultitools.md",
                    "docs/cookbook.md",
                    "docs/deprecation.md",
                    "docs/quickstart.md");

    private static final Pattern VERSION = Pattern.compile("^(\\d+)\\.(\\d+)\\.(\\d+).*$");
    private static final Pattern ADR_FILE = Pattern.compile("^(\\d{4})-[a-z0-9-]+\\.md$");
    private static final Pattern ADR_LINK = Pattern.compile("\\[(\\d{4})\\]\\(([^)]+\\.md)\\)");
    private static final Pattern TEST_NAME = Pattern.compile("[A-Za-z0-9_]+(?:Test|IT)");
    private static final Pattern ERROR_CODE_LITERAL = Pattern.compile("ZERO-(\\d{4})");

    private static final List<String> OPEN_DEBT_HEADER =
            List.of("ID", "规则", "对象", "原因", "owner", "创建", "到期", "退出条件");
    private static final List<String> CLOSED_DEBT_HEADER = List.of("ID", "Closed", "Outcome");
    private static final List<String> CATALOG_HEADER =
            List.of("Code", "Status", "Summary", "Trigger", "Fix", "Test");

    @Test
    void contractPackagesCarryDocumentation() throws IOException {
        for (String contractPackage : CONTRACT_PACKAGES) {
            Path packageInfo = packageInfo(contractPackage);
            assertThat(packageInfo).as("package-info for %s", contractPackage).isRegularFile();
            String content = Files.readString(packageInfo, StandardCharsets.UTF_8);
            assertThat(content)
                    .as(
                            "%s must document audience, lifecycle, thread affinity and API status",
                            contractPackage)
                    .contains("Audience:", "Lifecycle:", "Thread affinity:", "API status:")
                    .containsPattern("@since \\d+\\.\\d+\\.\\d+");
            assertThat(content)
                    .as("%s must declare a known API status", contractPackage)
                    .containsPattern("API status: (experimental|provisional|stable)");
        }

        for (String contractPackage : PLATFORM_ENTRY_PACKAGES) {
            String module = "zero-paper-platform";
            Path packageInfo =
                    RepoLayout.mainJavaDir(module)
                            .resolve("dev/akinova/zero")
                            .resolve(contractPackage.replace('.', '/'))
                            .resolve("package-info.java");
            assertThat(packageInfo).as("package-info for %s", contractPackage).isRegularFile();
            String content = Files.readString(packageInfo, StandardCharsets.UTF_8);
            assertThat(content)
                    .as(
                            "%s must document audience, lifecycle, thread affinity and API status",
                            contractPackage)
                    .contains("Audience:", "Lifecycle:", "Thread affinity:", "API status:")
                    .containsPattern("API status: (experimental|provisional|stable)")
                    .containsPattern("@since \\d+\\.\\d+\\.\\d+");
        }

        Set<String> kernelPackages = packageInfoPackages("zero-kernel");
        Set<String> apiPackages = packageInfoPackages("zero-api");
        assertThat(kernelPackages)
                .containsExactlyInAnyOrderElementsOf(
                        CONTRACT_PACKAGES.stream()
                                .filter(name -> name.startsWith("kernel."))
                                .sorted()
                                .toList());
        assertThat(apiPackages)
                .containsExactlyInAnyOrderElementsOf(
                        CONTRACT_PACKAGES.stream()
                                .filter(name -> name.startsWith("api."))
                                .sorted()
                                .toList());
    }

    @Test
    void requiredGovernanceDocumentsExist() throws IOException {
        for (String document : REQUIRED_DOCUMENTS) {
            assertThat(RepoLayout.root().resolve(document))
                    .as("required document %s", document)
                    .isRegularFile();
        }
        // Every release that has a note keeps it; the current version must have one. A new release
        // is therefore required to file its notes without editing this list.
        Path releases = RepoLayout.docsDir().resolve("releases");
        assertThat(releases).as("release notes directory").isDirectory();
        List<Path> notes;
        try (var stream = Files.list(releases)) {
            notes =
                    stream.filter(path -> path.getFileName().toString().endsWith(".md"))
                            .sorted()
                            .toList();
        }
        assertThat(notes).as("release notes must be filed for every released version").isNotEmpty();
        for (Path note : notes) {
            assertThat(Files.readString(note, StandardCharsets.UTF_8))
                    .as("release note %s", note.getFileName())
                    .isNotBlank();
        }
        assertThat(releases.resolve(RepoLayout.projectVersion() + ".md"))
                .as("release notes for the current version")
                .isRegularFile();
    }

    @Test
    void adrRecordsAreEnumeratedAndValidated() throws IOException {
        Path adrDirectory = RepoLayout.docsDir().resolve("adr");
        List<Path> records = adrRecords(adrDirectory);
        assertThat(records).as("ADR records discovered from the filesystem").isNotEmpty();
        Set<String> names =
                records.stream()
                        .map(path -> path.getFileName().toString())
                        .collect(Collectors.toSet());
        assertThat(names)
                .as("the auto-enumerated ADR set covers the previously skipped records")
                .contains("0022-single-paper-family-artifact.md", "0024-resource-scopes.md");

        LocalDate today = LocalDate.now();
        Set<String> numbers = new LinkedHashSet<>();
        for (Path record : records) {
            String fileName = record.getFileName().toString();
            Matcher fileMatcher = ADR_FILE.matcher(fileName);
            assertThat(fileMatcher.matches()).as("ADR file name %s", fileName).isTrue();
            String number = fileMatcher.group(1);
            assertThat(numbers.add(number)).as("duplicate ADR number %s", number).isTrue();

            String content = Files.readString(record, StandardCharsets.UTF_8);
            assertThat(content)
                    .as("%s must start with an ADR heading", fileName)
                    .startsWith("# ADR-" + number + ":");
            assertThat(content)
                    .as("%s must carry an English summary", fileName)
                    .contains("> English summary:");
            assertThat(content)
                    .as("%s must use the repository ADR template", fileName)
                    .contains(
                            "## 背景", "## 决策", "## 后果", "## 替代方案", "## 复核日期", "- 状态：", "- 日期：",
                            "- 决策者：", "- 关联：");
            assertThat(content)
                    .as("%s must link the governing section of the seed design", fileName)
                    .contains("zero-design.md");

            String status = metadata(content, "状态");
            assertThat(status).as("%s status", fileName).isNotBlank();
            boolean validStatus =
                    status.startsWith("accepted")
                            || status.startsWith("proposed")
                            || status.startsWith("rejected")
                            || status.startsWith("superseded by");
            assertThat(validStatus).as("%s has an unknown status: %s", fileName, status).isTrue();
            Matcher statusReferences = Pattern.compile("(?:ADR-)?(\\d{4})").matcher(status);
            while (statusReferences.find()) {
                String target = statusReferences.group(1);
                assertThat(names)
                        .as("%s status references a missing ADR-%s", fileName, target)
                        .anyMatch(name -> name.startsWith(target + "-"));
            }

            LocalDate decided = parseDate(metadata(content, "日期"), fileName + " 日期");
            assertThat(metadata(content, "决策者")).as("%s owner", fileName).isNotBlank();
            assertThat(metadata(content, "关联")).as("%s links", fileName).isNotBlank();

            String reviewSection = sectionOf(content, "## 复核日期");
            Matcher reviewMatcher =
                    Pattern.compile("(\\d{4}-\\d{2}-\\d{2})").matcher(reviewSection);
            assertThat(reviewMatcher.find())
                    .as("%s must carry a review date (YYYY-MM-DD) under 复核日期", fileName)
                    .isTrue();
            LocalDate review = parseDate(reviewMatcher.group(1), fileName + " 复核日期");
            assertThat(review)
                    .as("%s review date %s must not be in the past", fileName, review)
                    .isAfterOrEqualTo(today);
            assertThat(review)
                    .as(
                            "%s review date %s must follow the decision date %s",
                            fileName, review, decided)
                    .isAfter(decided);
        }

        String index = Files.readString(adrDirectory.resolve("README.md"), StandardCharsets.UTF_8);
        Matcher links = ADR_LINK.matcher(index);
        Set<String> linkedFiles = new LinkedHashSet<>();
        while (links.find()) {
            linkedFiles.add(links.group(2));
            assertThat(adrDirectory.resolve(links.group(2)))
                    .as("ADR index links missing record %s", links.group(2))
                    .isRegularFile();
        }
        for (String fileName : names) {
            assertThat(linkedFiles)
                    .as("docs/adr/README.md must link the auto-enumerated ADR %s", fileName)
                    .contains(fileName);
        }
    }

    @Test
    void errorCodeCatalogIsConsistent() throws IOException {
        Path catalog = RepoLayout.docsDir().resolve("error-codes/README.md");
        assertThat(catalog).isRegularFile();
        List<CatalogRow> rows = catalogRows(Files.readString(catalog, StandardCharsets.UTF_8));
        assertThat(rows).as("catalog must contain the reserved codes").isNotEmpty();

        Set<String> codes = new LinkedHashSet<>();
        Set<String> testFiles = testClassFiles();
        for (CatalogRow row : rows) {
            assertThat(row.code()).as("code format").matches("ZERO-\\d{4}");
            assertThat(codes.add(row.code())).as("duplicate code %s", row.code()).isTrue();
            int segment = row.code().charAt("ZERO-".length()) - '0';
            assertThat(segment).as("segment of %s", row.code()).isBetween(1, 5);
            assertThat(row.status()).as("status of %s", row.code()).isIn("planned", "active");
            assertThat(row.summary()).as("summary of %s", row.code()).isNotBlank();
            assertThat(row.trigger()).as("trigger of %s", row.code()).isNotBlank();
            assertThat(row.fix()).as("fix of %s", row.code()).isNotBlank();
            if (row.status().equals("active")) {
                List<String> tests =
                        TEST_NAME
                                .matcher(row.test())
                                .results()
                                .map(match -> match.group())
                                .toList();
                assertThat(tests)
                        .as("active code %s must reference at least one test", row.code())
                        .isNotEmpty();
                for (String test : tests) {
                    assertThat(testFiles)
                            .as("active code %s references missing test %s", row.code(), test)
                            .contains(test + ".java");
                }
            }
        }

        SourceRules.Scan scan = SourceRules.repository().scan();
        Map<String, String> enumCodes = errorCodeConstants(scan.files());
        for (Map.Entry<String, String> constant : enumCodes.entrySet()) {
            assertThat(codes)
                    .as(
                            "ErrorCode.%s (%s) is missing from the error catalog",
                            constant.getKey(), constant.getValue())
                    .contains(constant.getValue());
        }
        for (CatalogRow row : rows) {
            if (row.status().equals("active")) {
                assertThat(enumCodes)
                        .as("active catalog code %s has no ErrorCode constant", row.code())
                        .containsValue(row.code());
            }
        }
    }

    @Test
    void errorCodesAreEmittedThroughTheEnum() throws IOException {
        SourceRules.Scan scan = SourceRules.repository().scan();
        Map<String, String> enumCodes = errorCodeConstants(scan.files());
        StringBuilder production = new StringBuilder();
        List<String> literalEmissions = new ArrayList<>();
        for (SourceFile file : scan.files()) {
            if (file.relativePath().endsWith("kernel/runtime/ErrorCode.java")) {
                continue;
            }
            production.append(file.strippedText()).append('\n');
            Matcher literal = ERROR_CODE_LITERAL.matcher(file.strippedText());
            while (literal.find()) {
                literalEmissions.add(
                        file.relativePath() + " emits hardcoded code " + literal.group());
            }
        }
        assertThat(literalEmissions)
                .as(
                        "production code must emit codes through ErrorCode constants, not string"
                                + " literals (use ErrorCode.<NAME>.code())")
                .isEmpty();
        String code = production.toString();
        for (Map.Entry<String, String> constant : enumCodes.entrySet()) {
            String reference = "ErrorCode." + constant.getKey();
            assertThat(
                            Pattern.compile("\\b" + Pattern.quote(reference) + "\\b")
                                    .matcher(code)
                                    .find())
                    .as(
                            "ErrorCode.%s (%s) is declared but never referenced in production",
                            constant.getKey(), constant.getValue())
                    .isTrue();
        }
    }

    @Test
    void debtLedgerIsValidAndNotExpired() throws IOException {
        Path ledger = RepoLayout.docsDir().resolve("architecture/debt.md");
        assertThat(ledger).isRegularFile();
        String content = Files.readString(ledger, StandardCharsets.UTF_8);
        String currentVersion = RepoLayout.projectVersion().replace("-SNAPSHOT", "");

        List<DebtRow> open = openDebtRows(content);
        List<ClosedDebtRow> closed = closedDebtRows(content);
        assertThat(open.size())
                .as("open debt rows must stay below the 10-row cap")
                .isLessThanOrEqualTo(10);

        Set<String> ids = new LinkedHashSet<>();
        for (ClosedDebtRow row : closed) {
            assertThat(ids.add(row.id())).as("duplicate debt id %s", row.id()).isTrue();
            assertThat(row.id()).matches("DEBT-Z\\d{3}");
            versionParts(row.closed());
            assertThat(row.outcome()).isNotBlank();
        }

        Set<String> adrNumbers = adrNumbersWithAcceptedStatus();
        Map<String, String> adrContents = acceptedAdrContents();
        for (DebtRow row : open) {
            assertThat(ids.add(row.id())).as("duplicate debt id %s", row.id()).isTrue();
            assertThat(row.id()).matches("DEBT-Z\\d{3}");
            assertThat(row.rule()).matches("(ARCH|GOV)-Z\\d{2}");
            assertThat(row.object()).isNotBlank();
            assertThat(row.reason()).isNotBlank();
            assertThat(row.owner()).isNotBlank();
            assertThat(row.exitCondition()).isNotBlank();
            assertThat(compareVersions(row.expires(), currentVersion))
                    .as("%s expired at %s (current %s)", row.id(), row.expires(), currentVersion)
                    .isGreaterThan(0);
            assertThat(compareVersions(row.created(), row.expires()))
                    .as(
                            "%s created %s must precede expiry %s",
                            row.id(), row.created(), row.expires())
                    .isLessThan(0);
            assertThat(versionParts(row.created())[0])
                    .as("%s must not cross a major version", row.id())
                    .isEqualTo(versionParts(row.expires())[0]);
            boolean hasAdr = adrContents.values().stream().anyMatch(adr -> adr.contains(row.id()));
            assertThat(hasAdr)
                    .as(
                            "open debt %s needs an accepted ADR that names the debt row; accepted"
                                    + " ADR numbers: %s",
                            row.id(), adrNumbers)
                    .isTrue();
        }
    }

    private static List<Path> adrRecords(Path adrDirectory) throws IOException {
        try (Stream<Path> entries = Files.list(adrDirectory)) {
            return entries.filter(Files::isRegularFile)
                    .filter(path -> ADR_FILE.matcher(path.getFileName().toString()).matches())
                    .sorted()
                    .toList();
        }
    }

    private static Map<String, String> acceptedAdrContents() throws IOException {
        Map<String, String> contents = new LinkedHashMap<>();
        for (Path record : adrRecords(RepoLayout.docsDir().resolve("adr"))) {
            String content = Files.readString(record, StandardCharsets.UTF_8);
            if (metadata(content, "状态").equals("accepted")) {
                contents.put(record.getFileName().toString(), content);
            }
        }
        return contents;
    }

    private static Set<String> adrNumbersWithAcceptedStatus() throws IOException {
        return acceptedAdrContents().keySet().stream()
                .map(name -> name.substring(0, 4))
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static String metadata(String content, String key) {
        for (String line : content.split("\\R")) {
            String stripped = line.strip();
            if (stripped.startsWith("- " + key + "：")) {
                return stripped.substring(("- " + key + "：").length()).strip();
            }
        }
        return "";
    }

    private static String sectionOf(String content, String heading) {
        List<String> section = sectionLines(content, heading);
        return String.join("\n", section);
    }

    private static LocalDate parseDate(String value, String label) {
        try {
            return LocalDate.parse(value.strip());
        } catch (DateTimeParseException exception) {
            throw new AssertionError(label + " is not a YYYY-MM-DD date: " + value, exception);
        }
    }

    private static Path packageInfo(String contractPackage) {
        String layer = contractPackage.substring(0, contractPackage.indexOf('.'));
        String module = layer.equals("kernel") ? "zero-kernel" : "zero-api";
        return RepoLayout.mainJavaDir(module)
                .resolve("dev/akinova/zero")
                .resolve(contractPackage.replace('.', '/'))
                .resolve("package-info.java");
    }

    private static Set<String> packageInfoPackages(String module) throws IOException {
        Path root = RepoLayout.mainJavaDir(module);
        try (Stream<Path> files = Files.walk(root)) {
            return files.filter(path -> path.getFileName().toString().equals("package-info.java"))
                    .map(
                            path -> {
                                Path relativeParent = root.relativize(path).getParent();
                                String packageName = relativeParent.toString().replace('/', '.');
                                String prefix = "dev.akinova.zero.";
                                return packageName.startsWith(prefix)
                                        ? packageName.substring(prefix.length())
                                        : packageName;
                            })
                    .collect(java.util.stream.Collectors.toSet());
        }
    }

    private static Set<String> testClassFiles() throws IOException {
        Set<String> files = new LinkedHashSet<>();
        for (Path root : RepoLayout.testJavaDirs()) {
            try (Stream<Path> walk = Files.walk(root)) {
                walk.filter(path -> path.toString().endsWith(".java"))
                        .forEach(path -> files.add(path.getFileName().toString()));
            }
        }
        return files;
    }

    private static Map<String, String> errorCodeConstants(List<SourceFile> files) {
        Pattern constant =
                Pattern.compile(
                        "public\\s+static\\s+final\\s+ErrorCode\\s+(\\w+)\\s*=\\s*new\\s+ErrorCode\\(\\s*\"(ZERO-\\d{4})\"");
        SourceFile source =
                files.stream()
                        .filter(
                                file ->
                                        file.relativePath()
                                                .endsWith("kernel/runtime/ErrorCode.java"))
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("ErrorCode.java was not scanned"));
        Matcher matcher = constant.matcher(source.strippedText());
        Map<String, String> constants = new LinkedHashMap<>();
        while (matcher.find()) {
            assertThat(constants.put(matcher.group(1), matcher.group(2)))
                    .as("duplicate ErrorCode constant code %s", matcher.group(2))
                    .isNull();
        }
        assertThat(constants).as("ErrorCode constants discovered").hasSizeGreaterThanOrEqualTo(20);
        return constants;
    }

    /** Parses the catalog table strictly; any malformed row fails instead of being skipped. */
    static List<CatalogRow> catalogRows(String catalog) {
        List<String> section = sectionLines(catalog, "## Catalog");
        List<List<String>> table = tableLines(section);
        assertThat(table).as("error catalog table").isNotEmpty();
        assertThat(table.get(0)).as("error catalog header").isEqualTo(CATALOG_HEADER);
        List<CatalogRow> rows = new ArrayList<>();
        for (int index = 1; index < table.size(); index++) {
            List<String> cells = table.get(index);
            if (cells.size() != 6) {
                throw new IllegalArgumentException(
                        "malformed error catalog row (expected 6 cells, got "
                                + cells.size()
                                + "): "
                                + String.join(" | ", cells));
            }
            rows.add(
                    new CatalogRow(
                            stripCode(cells.get(0)),
                            cells.get(1).toLowerCase(Locale.ROOT),
                            cells.get(2),
                            cells.get(3),
                            cells.get(4),
                            cells.get(5)));
        }
        return rows;
    }

    /** Parses open debt rows from markdown; the table header and every row are validated. */
    static List<DebtRow> openDebtRows(String markdown) {
        List<String> section = sectionLines(markdown, "## Open rows");
        List<List<String>> table = tableLines(section);
        if (table.isEmpty()) {
            boolean none =
                    section.stream()
                            .map(String::strip)
                            .anyMatch(line -> line.equals("None.") || line.equals("None"));
            if (!none) {
                throw new IllegalArgumentException(
                        "## Open rows must state None. or contain a debt table with the required"
                                + " header");
            }
            return List.of();
        }
        if (!table.get(0).equals(OPEN_DEBT_HEADER)) {
            throw new IllegalArgumentException(
                    "## Open rows header must be " + OPEN_DEBT_HEADER + " but was " + table.get(0));
        }
        List<DebtRow> rows = new ArrayList<>();
        for (int index = 1; index < table.size(); index++) {
            List<String> cells = table.get(index);
            if (cells.size() != 8) {
                throw new IllegalArgumentException(
                        "malformed open debt row (expected 8 cells, got "
                                + cells.size()
                                + "): "
                                + String.join(" | ", cells));
            }
            rows.add(
                    new DebtRow(
                            stripCode(cells.get(0)),
                            cells.get(1),
                            cells.get(2),
                            cells.get(3),
                            cells.get(4),
                            cells.get(5),
                            cells.get(6),
                            cells.get(7)));
        }
        return rows;
    }

    /** Parses closed debt rows from markdown; malformed rows fail instead of being skipped. */
    static List<ClosedDebtRow> closedDebtRows(String markdown) {
        List<String> section = sectionLines(markdown, "## Closed rows");
        List<List<String>> table = tableLines(section);
        if (table.isEmpty()) {
            boolean none =
                    section.stream()
                            .map(String::strip)
                            .anyMatch(line -> line.equals("None.") || line.equals("None"));
            if (!none) {
                throw new IllegalArgumentException(
                        "## Closed rows must state None. or contain a closed-debt table");
            }
            return List.of();
        }
        if (!table.get(0).equals(CLOSED_DEBT_HEADER)) {
            throw new IllegalArgumentException(
                    "## Closed rows header must be "
                            + CLOSED_DEBT_HEADER
                            + " but was "
                            + table.get(0));
        }
        List<ClosedDebtRow> rows = new ArrayList<>();
        for (int index = 1; index < table.size(); index++) {
            List<String> cells = table.get(index);
            if (cells.size() != 3) {
                throw new IllegalArgumentException(
                        "malformed closed debt row (expected 3 cells, got "
                                + cells.size()
                                + "): "
                                + String.join(" | ", cells));
            }
            rows.add(new ClosedDebtRow(stripCode(cells.get(0)), cells.get(1), cells.get(2)));
        }
        return rows;
    }

    private static List<String> sectionLines(String markdown, String heading) {
        List<String> lines = markdown.lines().toList();
        int start = -1;
        for (int index = 0; index < lines.size(); index++) {
            if (lines.get(index).strip().equals(heading)) {
                start = index + 1;
                break;
            }
        }
        if (start < 0) {
            throw new IllegalArgumentException("missing markdown section: " + heading);
        }
        List<String> section = new ArrayList<>();
        for (int index = start; index < lines.size(); index++) {
            String line = lines.get(index);
            if (line.startsWith("## ")) {
                break;
            }
            section.add(line);
        }
        return section;
    }

    private static List<List<String>> tableLines(List<String> lines) {
        List<List<String>> table = new ArrayList<>();
        for (String line : lines) {
            String trimmed = line.strip();
            if (!trimmed.startsWith("|") || !trimmed.endsWith("|")) {
                continue;
            }
            List<String> cells = splitRow(trimmed);
            if (isSeparator(cells)) {
                continue;
            }
            table.add(cells);
        }
        return table;
    }

    private static List<String> splitRow(String row) {
        String[] raw = row.substring(1, row.length() - 1).split("\\|", -1);
        List<String> cells = new ArrayList<>(raw.length);
        for (String cell : raw) {
            cells.add(cell.strip());
        }
        return cells;
    }

    private static boolean isSeparator(List<String> cells) {
        return cells.stream().allMatch(cell -> cell.matches(":?-{3,}:?"));
    }

    private static String stripCode(String cell) {
        return cell.replace("`", "").strip();
    }

    private static int compareVersions(String left, String right) {
        int[] leftParts = versionParts(left);
        int[] rightParts = versionParts(right);
        for (int index = 0; index < 3; index++) {
            int comparison = Integer.compare(leftParts[index], rightParts[index]);
            if (comparison != 0) {
                return comparison;
            }
        }
        return 0;
    }

    private static int[] versionParts(String value) {
        Matcher matcher = VERSION.matcher(value);
        if (!matcher.matches()) {
            throw new IllegalArgumentException("Not a semantic version: " + value);
        }
        return new int[] {
            Integer.parseInt(matcher.group(1)),
            Integer.parseInt(matcher.group(2)),
            Integer.parseInt(matcher.group(3))
        };
    }

    record CatalogRow(
            String code, String status, String summary, String trigger, String fix, String test) {}

    record DebtRow(
            String id,
            String rule,
            String object,
            String reason,
            String owner,
            String created,
            String expires,
            String exitCondition) {}

    record ClosedDebtRow(String id, String closed, String outcome) {}
}
