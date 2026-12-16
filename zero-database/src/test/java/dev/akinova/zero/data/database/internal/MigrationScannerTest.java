package dev.akinova.zero.data.database.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.akinova.zero.data.database.DatabaseKind;
import dev.akinova.zero.data.database.SqlMigration;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MigrationScannerTest {

    private static final String JAR_PACKAGE = "dev.akinova.zero.data.database.fixtures.jar";
    private static final String INVALID_PACKAGE = "dev.akinova.zero.data.database.fixtures.invalid";
    private static final String MISMATCH_PACKAGE =
            "dev.akinova.zero.data.database.fixtures.mismatch";

    @TempDir Path directory;

    @Test
    void scansPackagePrefixInsideAJar() throws Exception {
        Path jarPath = directory.resolve("migrations.jar");
        writeJarEntry(jarPath);
        try (URLClassLoader loader =
                new URLClassLoader(
                        new URL[] {jarPath.toUri().toURL()},
                        MigrationScannerTest.class.getClassLoader())) {
            List<Class<?>> found =
                    MigrationScanner.scan(
                            loader, List.of(JAR_PACKAGE), DatabaseKind.SQLITE, SqlMigration.class);
            assertThat(found)
                    .extracting(Class::getName)
                    .containsExactly("dev.akinova.zero.data.database.fixtures.jar.JarMigration");
        }
    }

    @Test
    void rejectsInvalidAnnotatedMigrationClasses() {
        for (String pkg :
                List.of(
                        INVALID_PACKAGE + ".abstractclass",
                        INVALID_PACKAGE + ".packageprivate",
                        INVALID_PACKAGE + ".privateconstructor",
                        INVALID_PACKAGE + ".blankid")) {
            assertThatThrownBy(
                            () ->
                                    MigrationScanner.scan(
                                            getClass().getClassLoader(),
                                            List.of(pkg),
                                            DatabaseKind.SQLITE,
                                            SqlMigration.class))
                    .as("package %s", pkg)
                    .isInstanceOf(ZeroException.class)
                    .extracting(failure -> ((ZeroException) failure).code())
                    .isEqualTo(ErrorCode.DATABASE_MIGRATION_FAILED);
        }
        assertThatThrownBy(
                        () ->
                                MigrationScanner.scan(
                                        getClass().getClassLoader(),
                                        List.of(MISMATCH_PACKAGE),
                                        DatabaseKind.SQLITE,
                                        SqlMigration.class))
                .isInstanceOf(ZeroException.class)
                .hasMessageContaining("does not implement SqlMigration");
    }

    private void writeJarEntry(Path jarPath) throws Exception {
        Class<?> type = Class.forName("dev.akinova.zero.data.database.fixtures.jar.JarMigration");
        Path classesRoot =
                Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI());
        String relative = JAR_PACKAGE.replace('.', '/') + "/JarMigration.class";
        try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(jarPath))) {
            String[] parts = relative.split("/");
            StringBuilder current = new StringBuilder();
            for (int index = 0; index < parts.length - 1; index++) {
                current.append(parts[index]).append('/');
                jar.putNextEntry(new JarEntry(current.toString()));
                jar.closeEntry();
            }
            jar.putNextEntry(new JarEntry(relative));
            jar.write(Files.readAllBytes(classesRoot.resolve(relative)));
            jar.closeEntry();
        }
    }
}
