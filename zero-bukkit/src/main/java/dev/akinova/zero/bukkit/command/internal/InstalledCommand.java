package dev.akinova.zero.bukkit.command.internal;

import dev.akinova.zero.api.command.spi.CommandInstaller;
import dev.akinova.zero.kernel.runtime.spi.TaskHandle;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One installed command root and the state that belongs only to it: cooldowns, usage limits and
 * asynchronous tasks. Removing it never changes the state of another root.
 */
final class InstalledCommand implements CommandInstaller.Registration {

    private final CommandRegistry registry;
    private final CompiledCommand compiled;
    private final ZeroCommand command;
    private final List<String> roots;
    private final Map<String, Long> cooldownStamps = new ConcurrentHashMap<>();
    private final Set<String> activeRoutes = ConcurrentHashMap.newKeySet();
    private final Set<TaskHandle> asyncTasks = ConcurrentHashMap.newKeySet();
    private volatile boolean removed;

    InstalledCommand(CommandRegistry registry, CompiledCommand compiled) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.compiled = Objects.requireNonNull(compiled, "compiled");
        this.roots = compiled.rootNames();
        this.command = new ZeroCommand(this, registry.installer());
    }

    CompiledCommand compiled() {
        return compiled;
    }

    ZeroCommand command() {
        return command;
    }

    List<String> roots() {
        return roots;
    }

    Map<String, Long> cooldownStamps() {
        return cooldownStamps;
    }

    Set<String> activeRoutes() {
        return activeRoutes;
    }

    Set<TaskHandle> asyncTasks() {
        return asyncTasks;
    }

    boolean isRemoved() {
        return removed;
    }

    void markRemoved() {
        removed = true;
    }

    @Override
    public void unregister() {
        registry.unregister(this, true);
    }
}
