package dev.akinova.zero.bootstrap;

import dev.akinova.zero.kernel.command.annotation.Command;
import dev.akinova.zero.kernel.command.annotation.Subcommand;
import dev.akinova.zero.kernel.runtime.PlayerCache;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** A command class that also owns a player cache, proving the managed-instance scans agree. */
@Command(name = "managedcache")
public final class ManagedCacheCommand {

    public static volatile ManagedCacheCommand INSTANCE;

    @PlayerCache public final Map<UUID, String> sessions = new ConcurrentHashMap<>();

    public ManagedCacheCommand() {
        INSTANCE = this;
    }

    @Subcommand("run")
    public void run() {}
}
