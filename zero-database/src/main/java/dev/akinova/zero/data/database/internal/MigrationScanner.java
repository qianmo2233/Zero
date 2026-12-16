package dev.akinova.zero.data.database.internal;

import dev.akinova.zero.data.database.DatabaseKind;
import dev.akinova.zero.data.database.Migration;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

/** Package-scoped class discovery for explicitly registered migration packages. */
final class MigrationScanner {

    private MigrationScanner() {}

    static List<Class<?>> scan(
            ClassLoader classLoader,
            List<String> packagePrefixes,
            DatabaseKind target,
            Class<?> migrationInterface) {
        Set<String> names = new LinkedHashSet<>();
        for (String prefix : packagePrefixes) {
            names.addAll(classNames(classLoader, prefix));
        }
        List<Class<?>> selected = new ArrayList<>();
        for (String name : names) {
            Class<?> candidate;
            try {
                candidate = Class.forName(name, false, classLoader);
            } catch (ClassNotFoundException | LinkageError | SecurityException ignored) {
                // A package may contain unrelated classes that need optional dependencies.
                continue;
            }
            Migration annotation = candidate.getAnnotation(Migration.class);
            if (annotation == null || annotation.database() != target) {
                continue;
            }
            validate(candidate, annotation, target, migrationInterface);
            selected.add(candidate);
        }
        return List.copyOf(selected);
    }

    private static void validate(
            Class<?> candidate,
            Migration annotation,
            DatabaseKind target,
            Class<?> migrationInterface) {
        if (!migrationInterface.isAssignableFrom(candidate)) {
            throw migrationError(
                    candidate.getName()
                            + " is annotated for "
                            + target
                            + " but does not implement "
                            + migrationInterface.getSimpleName());
        }
        String id = annotation.value();
        if (id.isBlank() || id.length() > 191) {
            throw migrationError(
                    candidate.getName() + " has an empty or overlong migration identifier");
        }
        int modifiers = candidate.getModifiers();
        if (!java.lang.reflect.Modifier.isPublic(modifiers)
                || java.lang.reflect.Modifier.isAbstract(modifiers)
                || candidate.isInterface()
                || candidate.isMemberClass()) {
            throw migrationError(
                    candidate.getName() + " must be a public concrete top-level class");
        }
        try {
            var constructor = candidate.getDeclaredConstructor();
            if (!java.lang.reflect.Modifier.isPublic(constructor.getModifiers())) {
                throw migrationError(
                        candidate.getName() + " must have a public no-argument constructor");
            }
        } catch (NoSuchMethodException failure) {
            throw migrationError(
                    candidate.getName() + " must have a public no-argument constructor", failure);
        }
    }

    private static ZeroException migrationError(String message) {
        return new ZeroException(ErrorCode.DATABASE_MIGRATION_FAILED, message);
    }

    private static ZeroException migrationError(String message, Throwable cause) {
        return new ZeroException(ErrorCode.DATABASE_MIGRATION_FAILED, message, cause);
    }

    private static Set<String> classNames(ClassLoader classLoader, String packagePrefix) {
        String resourcePath = packagePrefix.replace('.', '/') + "/";
        Set<String> names = new LinkedHashSet<>();
        try {
            Enumeration<URL> resources = classLoader.getResources(resourcePath);
            while (resources.hasMoreElements()) {
                URL url = resources.nextElement();
                if ("file".equals(url.getProtocol())) {
                    scanDirectory(packagePrefix, url, names);
                } else if ("jar".equals(url.getProtocol())) {
                    scanJar(resourcePath, url, names);
                }
            }
        } catch (IOException failure) {
            throw migrationError("Cannot scan migration packages: " + packagePrefix, failure);
        }
        return names;
    }

    private static void scanDirectory(String packagePrefix, URL url, Set<String> names)
            throws IOException {
        Path root;
        try {
            root = Path.of(url.toURI());
        } catch (URISyntaxException failure) {
            throw migrationError("Cannot resolve package resource: " + url, failure);
        }
        if (!Files.isDirectory(root)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path path : paths.filter(Files::isRegularFile).toList()) {
                String relative = root.relativize(path).toString().replace('\\', '/');
                if (!relative.endsWith(".class")
                        || relative.endsWith("module-info.class")
                        || path.getFileName().toString().contains("$")) {
                    continue;
                }
                String suffix =
                        relative.substring(0, relative.length() - ".class".length())
                                .replace('/', '.');
                names.add(packagePrefix + "." + suffix);
            }
        }
    }

    private static void scanJar(String resourcePath, URL url, Set<String> names)
            throws IOException {
        String external = url.toString();
        int separator = external.indexOf("!/");
        if (!external.startsWith("jar:") || separator < 0) {
            return;
        }
        Path jarPath;
        try {
            jarPath = Path.of(new URI(external.substring(4, separator)));
        } catch (URISyntaxException failure) {
            throw migrationError("Cannot resolve migration jar: " + url, failure);
        }
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory()
                        || !name.startsWith(resourcePath)
                        || !name.endsWith(".class")
                        || name.endsWith("module-info.class")
                        || name.contains("$")) {
                    continue;
                }
                names.add(name.substring(0, name.length() - ".class".length()).replace('/', '.'));
            }
        }
    }
}
