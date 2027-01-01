package dev.akinova.zero.kernel.runtime.internal;

final class PlatformClassLookupFixture {
    void probe() throws Exception {
        Class.forName("org.bukkit.Bukkit");
    }
}
