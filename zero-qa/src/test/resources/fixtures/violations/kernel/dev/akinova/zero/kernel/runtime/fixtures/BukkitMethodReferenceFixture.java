package dev.akinova.zero.kernel.runtime.fixtures;

import java.util.function.Supplier;
import org.bukkit.Bukkit;

final class BukkitMethodReferenceFixture {
    Supplier<Object> server() {
        return Bukkit::getServer;
    }
}
