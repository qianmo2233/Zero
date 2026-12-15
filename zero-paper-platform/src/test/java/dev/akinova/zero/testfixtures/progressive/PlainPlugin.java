package dev.akinova.zero.testfixtures.progressive;

import dev.akinova.zero.api.entry.Platform;
import dev.akinova.zero.api.entry.PlatformFactory;
import dev.akinova.zero.platform.paper.PaperPlatform;
import org.bukkit.plugin.java.JavaPlugin;

/** An ordinary JavaPlugin that carries its own platform factory. */
public class PlainPlugin extends JavaPlugin implements PlatformFactory {

    @Override
    public Platform create() {
        return PaperPlatform.create(this);
    }
}
