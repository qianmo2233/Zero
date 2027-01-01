package dev.akinova.zero.bukkit.command.internal;

import dev.akinova.zero.api.command.spi.CommandInstaller;
import dev.akinova.zero.kernel.runtime.Diagnostics;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import dev.akinova.zero.kernel.runtime.spi.TaskHandle;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.logging.Level;
import org.bukkit.command.CommandMap;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Owns the installed command entries, the activation install gate and the namespace shared by
 * activation-time and runtime-installed commands. It never dispatches routes; the installer keeps
 * the route, cooldown and completion logic.
 */
final class CommandRegistry {

    private static final String PREFIX = "[Zero] ";

    private final JavaPlugin plugin;
    private final BukkitCommandInstaller installer;
    private final CommandCompiler compiler;
    private final List<InstalledCommand> installed = new ArrayList<>();
    private final Set<String> activeRoots = new LinkedHashSet<>();
    private boolean installedOnce;
    private boolean closed;

    CommandRegistry(JavaPlugin plugin, BukkitCommandInstaller installer, CommandCompiler compiler) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.installer = Objects.requireNonNull(installer, "installer");
        this.compiler = Objects.requireNonNull(compiler, "compiler");
    }

    BukkitCommandInstaller installer() {
        return installer;
    }

    /** Compiles and registers every activation command; returns the number of routes. */
    int install(List<Object> commandInstances) {
        Objects.requireNonNull(commandInstances, "commandInstances");
        if (closed) {
            throw new ZeroException(
                    ErrorCode.LATE_COMMAND_REGISTRATION,
                    "commands have been shut down and cannot be installed again");
        }
        if (installedOnce) {
            throw new ZeroException(
                    ErrorCode.LATE_COMMAND_REGISTRATION,
                    "commands must be installed exactly once during activation");
        }

        Diagnostics diagnostics = new Diagnostics();
        Set<String> rootNames = new HashSet<>(activeRoots);
        List<CompiledCommand> compiled = new ArrayList<>();
        for (Object instance : commandInstances) {
            Objects.requireNonNull(instance, "commandInstance");
            compiled.add(compiler.compile(instance, instance.getClass(), diagnostics, rootNames));
        }
        checkServerRoots(compiled, diagnostics);
        diagnostics.throwIfAny();

        List<InstalledCommand> added = new ArrayList<>();
        try {
            for (CompiledCommand command : compiled) {
                added.add(registerCompiled(command));
            }
        } catch (RuntimeException | Error failure) {
            for (int index = added.size() - 1; index >= 0; index--) {
                try {
                    unregister(added.get(index), false);
                } catch (RuntimeException | Error rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
            }
            throw failure;
        }
        // The gate closes only after a successful registration, so a retry after a failed
        // validation/rollback is possible (GAP-03).
        installedOnce = true;
        refreshCommandTrees();
        int routes = 0;
        for (CompiledCommand command : compiled) {
            routes += command.routeCount();
        }
        return routes;
    }

    /** Compiles and registers one additional command; returns its individual removal handle. */
    CommandInstaller.Registration register(Object commandInstance) {
        Objects.requireNonNull(commandInstance, "commandInstance");
        if (closed) {
            throw new ZeroException(
                    ErrorCode.LATE_COMMAND_REGISTRATION,
                    "commands have been shut down and cannot be registered again");
        }
        Diagnostics diagnostics = new Diagnostics();
        Set<String> rootNames = new HashSet<>(activeRoots);
        CompiledCommand compiled =
                compiler.compile(
                        commandInstance, commandInstance.getClass(), diagnostics, rootNames);
        checkServerRoots(List.of(compiled), diagnostics);
        diagnostics.throwIfAny();
        InstalledCommand entry = registerCompiled(compiled);
        refreshCommandTrees();
        return entry;
    }

    /** Removes every command and cancels command-owned asynchronous tasks. Idempotent. */
    void uninstallAll() {
        closed = true;
        if (installed.isEmpty()) {
            return;
        }
        List<InstalledCommand> snapshot = new ArrayList<>(installed);
        RuntimeException failure = null;
        for (int index = snapshot.size() - 1; index >= 0; index--) {
            try {
                unregister(snapshot.get(index), false);
            } catch (RuntimeException entryFailure) {
                if (failure == null) {
                    failure = entryFailure;
                } else {
                    failure.addSuppressed(entryFailure);
                }
            }
        }
        if (failure != null) {
            plugin.getLogger()
                    .log(
                            Level.WARNING,
                            PREFIX + "command cleanup failed: " + failure.getMessage(),
                            failure);
        }
        refreshCommandTrees();
    }

    void unregister(InstalledCommand entry, boolean refresh) {
        synchronized (entry) {
            if (entry.isRemoved()) {
                return;
            }
            entry.markRemoved();
        }
        RuntimeException failure = null;
        ZeroCommand command = entry.command();
        command.disable();
        try {
            unregisterServerCommand(command);
        } catch (RuntimeException unregisterFailure) {
            failure = unregisterFailure;
        }
        installed.remove(entry);
        activeRoots.removeAll(entry.roots());
        entry.cooldownStamps().clear();
        entry.activeRoutes().clear();
        List<TaskHandle> tasks;
        synchronized (entry) {
            tasks = new ArrayList<>(entry.asyncTasks());
            entry.asyncTasks().clear();
        }
        for (TaskHandle task : tasks) {
            try {
                task.cancel();
            } catch (RuntimeException cancelFailure) {
                if (failure == null) {
                    failure = cancelFailure;
                } else {
                    failure.addSuppressed(cancelFailure);
                }
            }
        }
        if (refresh) {
            refreshCommandTrees();
        }
        if (failure != null) {
            throw failure;
        }
    }

    private InstalledCommand registerCompiled(CompiledCommand compiled) {
        InstalledCommand entry = new InstalledCommand(this, compiled);
        ZeroCommand command = entry.command();
        command.setDescription(compiled.description());
        command.setAliases(compiled.aliases());
        CommandMap commandMap = plugin.getServer().getCommandMap();
        if (!commandMap.register(fallbackName(), command)) {
            unregisterServerCommand(command);
            throw new ZeroException(
                    ErrorCode.DUPLICATE_ROUTE,
                    "the command map rejected the root '" + compiled.name() + "'");
        }
        installed.add(entry);
        activeRoots.addAll(compiled.rootNames());
        return entry;
    }

    private void unregisterServerCommand(ZeroCommand command) {
        CommandMap commandMap = plugin.getServer().getCommandMap();
        Map<String, org.bukkit.command.Command> known = commandMap.getKnownCommands();
        List<String> registeredNames = new ArrayList<>();
        for (Map.Entry<String, org.bukkit.command.Command> entry : known.entrySet()) {
            if (entry.getValue() == command) {
                registeredNames.add(entry.getKey());
            }
        }
        for (String name : registeredNames) {
            known.remove(name, command);
        }
        command.unregister(commandMap);
    }

    private void checkServerRoots(List<CompiledCommand> compiled, Diagnostics diagnostics) {
        CommandMap commandMap = plugin.getServer().getCommandMap();
        Map<String, org.bukkit.command.Command> known = commandMap.getKnownCommands();
        String fallback = fallbackName();
        for (CompiledCommand command : compiled) {
            for (String root : command.rootNames()) {
                if (root.isEmpty() || activeRoots.contains(root)) {
                    continue;
                }
                if (known.containsKey(root) || known.containsKey(fallback + ":" + root)) {
                    diagnostics.add(
                            ErrorCode.DUPLICATE_ROUTE,
                            command.name(),
                            "a command or alias is already registered: " + root);
                }
            }
        }
    }

    private void refreshCommandTrees() {
        for (Player player : List.copyOf(plugin.getServer().getOnlinePlayers())) {
            try {
                player.updateCommands();
            } catch (RuntimeException failure) {
                plugin.getLogger()
                        .log(
                                Level.WARNING,
                                PREFIX + "command tree refresh failed for " + player.getName(),
                                failure);
            }
        }
    }

    private String fallbackName() {
        return plugin.getName().toLowerCase(Locale.ROOT);
    }
}
