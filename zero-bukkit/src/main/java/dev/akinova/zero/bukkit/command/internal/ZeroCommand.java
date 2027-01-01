package dev.akinova.zero.bukkit.command.internal;

import java.util.List;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;

/** The {@link Command} registered with the server for one compiled root. */
final class ZeroCommand extends Command {

    private final InstalledCommand entry;
    private final BukkitCommandInstaller installer;
    private volatile boolean disabled;

    ZeroCommand(InstalledCommand entry, BukkitCommandInstaller installer) {
        super(entry.compiled().name());
        this.entry = entry;
        this.installer = installer;
    }

    @Override
    public boolean execute(CommandSender sender, String label, String[] args) {
        if (disabled) {
            return false;
        }
        return installer.execute(entry, sender, label, args);
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String alias, String[] args) {
        if (disabled) {
            return List.of();
        }
        return installer.complete(entry.compiled(), sender, args);
    }

    void disable() {
        this.disabled = true;
    }
}
