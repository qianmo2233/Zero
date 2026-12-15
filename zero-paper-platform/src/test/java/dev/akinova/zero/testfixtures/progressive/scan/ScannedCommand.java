package dev.akinova.zero.testfixtures.progressive.scan;

import dev.akinova.zero.kernel.command.annotation.Command;
import dev.akinova.zero.kernel.command.annotation.Sender;
import dev.akinova.zero.kernel.command.annotation.Subcommand;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.command.CommandSender;

/** Found by the package scan and also declared explicitly in the dedupe test. */
@Command(name = "scanned", description = "Dedupe fixture")
public final class ScannedCommand {

    public static final AtomicInteger RUNS = new AtomicInteger();

    @Subcommand("")
    public void run(@Sender CommandSender sender) {
        RUNS.incrementAndGet();
    }
}
