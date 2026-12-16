package dev.akinova.zero.kernel.runtime.internal;

import dev.akinova.zero.kernel.runtime.Component;
import dev.akinova.zero.kernel.runtime.Diagnostics;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.Service;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.io.IOException;
import java.lang.annotation.Annotation;
import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.Objects;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Discovers component classes in the plugin JAR. Discovery only reads class metadata: no user class
 * is initialised, no file is written and no registration happens here.
 */
public final class ComponentScanner {

    /** Lists top-level class names in a plugin JAR or a class directory. */
    public List<String> classNames(Path location, List<String> prefixes) {
        Objects.requireNonNull(location, "location");
        if (java.nio.file.Files.isDirectory(location)) {
            return classNamesInDirectory(location, prefixes);
        }
        return classNamesInJar(location, prefixes);
    }

    /** Lists top-level class names in the plugin JAR that match at least one package prefix. */
    public List<String> classNamesInJar(Path jar, List<String> prefixes) {
        Objects.requireNonNull(jar, "jar");
        Objects.requireNonNull(prefixes, "prefixes");
        try (JarFile archive = new JarFile(jar.toFile())) {
            List<String> classNames = new ArrayList<>();
            Enumeration<JarEntry> entries = archive.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String entryName = entry.getName();
                if (!entryName.endsWith(".class") || entryName.startsWith("META-INF/")) {
                    continue;
                }
                String className =
                        entryName
                                .substring(0, entryName.length() - ".class".length())
                                .replace('/', '.');
                if (className.contains("$")
                        || className.endsWith("module-info")
                        || className.endsWith("package-info")) {
                    continue;
                }
                boolean matches =
                        prefixes.stream()
                                .anyMatch(
                                        prefix ->
                                                className.equals(prefix)
                                                        || className.startsWith(prefix + "."));
                if (matches) {
                    classNames.add(className);
                }
            }
            classNames.sort(Comparator.naturalOrder());
            return List.copyOf(classNames);
        } catch (IOException exception) {
            throw new ZeroException(
                    ErrorCode.DECLARATION_FAILED, "Cannot read the plugin JAR: " + jar, exception);
        }
    }

    private List<String> classNamesInDirectory(Path directory, List<String> prefixes) {
        try (java.util.stream.Stream<Path> files = java.nio.file.Files.walk(directory)) {
            List<String> classNames = new ArrayList<>();
            files.filter(path -> path.toString().endsWith(".class"))
                    .forEach(
                            path -> {
                                String relative =
                                        directory
                                                .relativize(path)
                                                .toString()
                                                .replace('/', '.')
                                                .replace('\\', '.');
                                String className =
                                        relative.substring(
                                                0, relative.length() - ".class".length());
                                if (className.contains("$")
                                        || className.endsWith("module-info")
                                        || className.endsWith("package-info")) {
                                    return;
                                }
                                boolean matches =
                                        prefixes.stream()
                                                .anyMatch(
                                                        prefix ->
                                                                className.equals(prefix)
                                                                        || className.startsWith(
                                                                                prefix + "."));
                                if (matches) {
                                    classNames.add(className);
                                }
                            });
            classNames.sort(Comparator.naturalOrder());
            return List.copyOf(classNames);
        } catch (IOException exception) {
            throw new ZeroException(
                    ErrorCode.DECLARATION_FAILED,
                    "Cannot read the plugin classes: " + directory,
                    exception);
        }
    }

    /**
     * Loads classes carrying the exact {@code @Command} annotation and validates their declaration
     * shape. Matching by annotation type, not by simple name, keeps a third-party {@code @Command}
     * in the scanned package from being treated as a Zero declaration.
     *
     * @param classNames the candidate class names
     * @param classLoader the loader used to read the classes
     * @param diagnostics the activation diagnostics
     * @param commandAnnotation the Zero {@code @Command} annotation type
     * @return the validated command classes, sorted by name
     */
    public List<Class<?>> loadCommands(
            List<String> classNames,
            ClassLoader classLoader,
            Diagnostics diagnostics,
            Class<? extends Annotation> commandAnnotation) {
        Objects.requireNonNull(classNames, "classNames");
        Objects.requireNonNull(classLoader, "classLoader");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(commandAnnotation, "commandAnnotation");
        List<Class<?>> commands = new ArrayList<>();
        for (String className : classNames) {
            Class<?> type;
            try {
                type = Class.forName(className, false, classLoader);
            } catch (ClassNotFoundException | LinkageError failure) {
                diagnostics.add(
                        ErrorCode.CONTAINER_INVALID_COMPONENT,
                        className,
                        "cannot load command class: " + failure);
                continue;
            }
            if (!type.isAnnotationPresent(commandAnnotation)) {
                continue;
            }
            if (validate(type, diagnostics, "command")) {
                commands.add(type);
            }
        }
        commands.sort(Comparator.comparing(Class::getName));
        return List.copyOf(commands);
    }

    /**
     * Loads classes carrying the exact {@code @ConfigFile} annotation and validates the model
     * shape.
     *
     * @param classNames the candidate class names
     * @param classLoader the loader used to read the classes
     * @param diagnostics the activation diagnostics
     * @param configFileAnnotation the Zero {@code @ConfigFile} annotation type
     * @param configModelType the {@code ConfigModel} base type from the configuration slice
     * @return the validated configuration classes, sorted by name
     */
    public List<Class<?>> loadConfigs(
            List<String> classNames,
            ClassLoader classLoader,
            Diagnostics diagnostics,
            Class<? extends Annotation> configFileAnnotation,
            Class<?> configModelType) {
        Objects.requireNonNull(classNames, "classNames");
        Objects.requireNonNull(classLoader, "classLoader");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(configFileAnnotation, "configFileAnnotation");
        Objects.requireNonNull(configModelType, "configModelType");
        List<Class<?>> configs = new ArrayList<>();
        for (String className : classNames) {
            Class<?> type;
            try {
                type = Class.forName(className, false, classLoader);
            } catch (ClassNotFoundException | LinkageError failure) {
                diagnostics.add(
                        ErrorCode.CONTAINER_INVALID_COMPONENT,
                        className,
                        "cannot load configuration class: " + failure);
                continue;
            }
            if (!type.isAnnotationPresent(configFileAnnotation)) {
                continue;
            }
            if (!validate(type, diagnostics, "configuration")) {
                continue;
            }
            if (!extendsConfigModel(type, configModelType)) {
                diagnostics.add(
                        ErrorCode.CONFIG_VALIDATION_FAILED,
                        type.getName(),
                        "a configuration class must extend ConfigModel");
                continue;
            }
            configs.add(type);
        }
        configs.sort(Comparator.comparing(Class::getName));
        return List.copyOf(configs);
    }

    /** Loads candidate classes without initialising them and keeps the valid components. */
    public List<Class<?>> loadComponents(
            List<String> classNames, ClassLoader classLoader, Diagnostics diagnostics) {
        Objects.requireNonNull(classNames, "classNames");
        Objects.requireNonNull(classLoader, "classLoader");
        Objects.requireNonNull(diagnostics, "diagnostics");
        List<Class<?>> components = new ArrayList<>();
        for (String className : classNames) {
            Class<?> type;
            try {
                type = Class.forName(className, false, classLoader);
            } catch (ClassNotFoundException | LinkageError failure) {
                diagnostics.add(
                        ErrorCode.CONTAINER_INVALID_COMPONENT,
                        className,
                        "cannot load component class: " + failure);
                continue;
            }
            if (!isComponent(type)) {
                continue;
            }
            if (validate(type, diagnostics, "component")) {
                components.add(type);
            }
        }
        components.sort(Comparator.comparing(Class::getName));
        return List.copyOf(components);
    }

    private static boolean extendsConfigModel(Class<?> type, Class<?> configModelType) {
        for (Class<?> current = type.getSuperclass();
                current != null && current != Object.class;
                current = current.getSuperclass()) {
            if (current == configModelType) {
                return true;
            }
        }
        return false;
    }

    private static boolean isComponent(Class<?> type) {
        return type.isAnnotationPresent(Component.class) || type.isAnnotationPresent(Service.class);
    }

    private static boolean validate(Class<?> type, Diagnostics diagnostics, String kind) {
        String location = type.getName();
        if (type.isInterface() || type.isAnnotation() || type.isEnum()) {
            diagnostics.add(
                    ErrorCode.CONTAINER_INVALID_COMPONENT,
                    location,
                    "a " + kind + " must be a concrete class");
            return false;
        }
        if (Modifier.isAbstract(type.getModifiers())) {
            diagnostics.add(
                    ErrorCode.CONTAINER_INVALID_COMPONENT,
                    location,
                    "a " + kind + " must not be abstract");
            return false;
        }
        if (type.getEnclosingClass() != null) {
            diagnostics.add(
                    ErrorCode.CONTAINER_INVALID_COMPONENT,
                    location,
                    "a " + kind + " must be a top-level class");
            return false;
        }
        boolean hasAccessibleConstructor = false;
        for (Constructor<?> constructor : type.getDeclaredConstructors()) {
            if (!Modifier.isPrivate(constructor.getModifiers())) {
                hasAccessibleConstructor = true;
                break;
            }
        }
        if (!hasAccessibleConstructor) {
            diagnostics.add(
                    ErrorCode.CONTAINER_INVALID_COMPONENT,
                    location,
                    "a " + kind + " needs a public or package-visible constructor");
            return false;
        }
        return true;
    }
}
