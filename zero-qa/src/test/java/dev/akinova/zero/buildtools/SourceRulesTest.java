package dev.akinova.zero.buildtools;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Syntax-level rules over every production source root of the reactor. */
class SourceRulesTest {

    @Test
    void productionSourcesObeyTheSourceRules() throws IOException {
        SourceRules.Scan scan = SourceRules.repository().scan();
        long expectedFiles = 0;
        for (Path root : RepoLayout.sourceJavaDirs()) {
            assertThat(root).as("source root for %s", root).isDirectory();
            try (Stream<Path> walk = Files.walk(root)) {
                expectedFiles += walk.filter(path -> path.toString().endsWith(".java")).count();
            }
        }
        assertThat(scan.files())
                .as("every source file under the source roots is scanned")
                .hasSize((int) expectedFiles)
                .hasSizeGreaterThan(200);
        Set<String> modules =
                scan.files().stream().map(SourceFile::module).collect(Collectors.toSet());
        assertThat(modules).containsAll(RepoLayout.SOURCE_MODULES);
        assertThat(scan.violations())
                .as(
                        "source rule violations:%n%s",
                        String.join(System.lineSeparator(), scan.messages()))
                .isEmpty();
    }
}
