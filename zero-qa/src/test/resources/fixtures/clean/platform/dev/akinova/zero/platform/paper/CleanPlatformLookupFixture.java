package dev.akinova.zero.platform.paper;

import org.bukkit.Bukkit;

final class CleanPlatformLookupFixture {
    boolean folia() throws Exception {
        Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
        return Bukkit.getServer() != null;
    }
}
