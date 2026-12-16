package dev.akinova.zero.bukkit.runtime.internal;

import org.bukkit.Bukkit;

final class CleanBukkitAdapterFixture {
    Object server() {
        return Bukkit.getServer();
    }

    void broadcast() {
        org.bukkit.Bukkit.broadcastMessage("hello");
    }

    Object reflect() throws Exception {
        return Class.forName("java.lang.String");
    }
}
