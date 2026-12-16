package dev.akinova.zero.bootstrap.internal;

import dev.akinova.zero.kernel.command.annotation.Command;
import dev.akinova.zero.kernel.config.ConfigFile;
import dev.akinova.zero.kernel.config.ConfigModel;
import dev.akinova.zero.kernel.runtime.Diagnostics;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.internal.ComponentScanner;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The declarations of one activation: the classes found by the package scan plus the classes the
 * builder declared explicitly, merged by class name. A class found twice is installed once, which
 * is what lets a plugin add {@code scan(...)} next to its explicit declarations without a duplicate
 * command or component.
 */
final class ZeroDeclarations {

    private final List<Class<?>> components;
    private final List<Class<?>> commands;
    private final List<Class<?>> configs;

    private ZeroDeclarations(
            List<Class<?>> components, List<Class<?>> commands, List<Class<?>> configs) {
        this.components = components;
        this.commands = commands;
        this.configs = configs;
    }

    static ZeroDeclarations resolve(
            List<String> scannedNames,
            List<Class<?>> explicitComponents,
            List<Class<?>> explicitCommands,
            List<Class<?>> explicitConfigs,
            ComponentScanner scanner,
            ClassLoader classLoader,
            Diagnostics diagnostics) {
        Objects.requireNonNull(scannedNames, "scannedNames");
        Objects.requireNonNull(explicitComponents, "explicitComponents");
        Objects.requireNonNull(explicitCommands, "explicitCommands");
        Objects.requireNonNull(explicitConfigs, "explicitConfigs");
        Objects.requireNonNull(scanner, "scanner");
        Objects.requireNonNull(classLoader, "classLoader");
        Objects.requireNonNull(diagnostics, "diagnostics");

        List<Class<?>> components =
                scanner.loadComponents(
                        names(scannedNames, explicitComponents), classLoader, diagnostics);
        List<Class<?>> commands =
                activationCommands(
                        scanner.loadCommands(
                                names(scannedNames, explicitCommands),
                                classLoader,
                                diagnostics,
                                Command.class));
        List<Class<?>> configs =
                scanner.loadConfigs(
                        names(scannedNames, explicitConfigs),
                        classLoader,
                        diagnostics,
                        ConfigFile.class,
                        ConfigModel.class);
        for (Class<?> configClass : configs) {
            if (components.contains(configClass)) {
                diagnostics.add(
                        ErrorCode.CONTAINER_INVALID_COMPONENT,
                        configClass.getName(),
                        "a class cannot be both @Component and @ConfigFile");
            }
        }
        return new ZeroDeclarations(components, commands, configs);
    }

    List<Class<?>> components() {
        return components;
    }

    List<Class<?>> commands() {
        return commands;
    }

    List<Class<?>> configs() {
        return configs;
    }

    /**
     * Drops classes marked {@code @Command(runtimeOnly = true)}: they are installed only by {@code
     * ZeroScope.command(instance)} and must never be constructed as activation commands, even when
     * their class happens to live under a scanned package.
     */
    private static List<Class<?>> activationCommands(List<Class<?>> discovered) {
        List<Class<?>> commands = new ArrayList<>(discovered.size());
        for (Class<?> commandClass : discovered) {
            Command declaration = commandClass.getAnnotation(Command.class);
            if (declaration != null && declaration.runtimeOnly()) {
                continue;
            }
            commands.add(commandClass);
        }
        return List.copyOf(commands);
    }

    private static List<String> names(List<String> scannedNames, List<Class<?>> explicit) {
        Set<String> names = new LinkedHashSet<>(scannedNames);
        for (Class<?> type : explicit) {
            names.add(type.getName());
        }
        return List.copyOf(names);
    }
}
