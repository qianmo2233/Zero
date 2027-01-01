package dev.akinova.zero.bootstrap.runtimeonly;

import dev.akinova.zero.kernel.command.annotation.Command;
import dev.akinova.zero.kernel.command.annotation.Sender;
import dev.akinova.zero.kernel.command.annotation.Subcommand;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.command.CommandSender;

/**
 * A per-round command that carries a primitive constructor parameter. It lives inside the scanned
 * package but is marked runtime-only, so activation must skip it and a scope can install it later.
 */
@Command(name = "runtimeonly", runtimeOnly = true)
public final class RuntimeOnlyCommand {

    private static final AtomicInteger RUNS = new AtomicInteger();

    private final int round;

    public RuntimeOnlyCommand(int round) {
        this.round = round;
    }

    public static int runs() {
        return RUNS.get();
    }

    @Subcommand("run")
    public void run(@Sender CommandSender sender) {
        RUNS.incrementAndGet();
    }

    public int round() {
        return round;
    }
}
