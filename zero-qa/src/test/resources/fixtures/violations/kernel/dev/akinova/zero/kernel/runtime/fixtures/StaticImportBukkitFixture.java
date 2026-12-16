package dev.akinova.zero.kernel.runtime.fixtures;

import static org.bukkit.Bukkit.getServer;

final class StaticImportBukkitFixture {
    Object server() {
        return getServer();
    }
}
