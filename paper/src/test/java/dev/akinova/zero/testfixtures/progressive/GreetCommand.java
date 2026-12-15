package dev.akinova.zero.testfixtures.progressive;

import dev.akinova.zero.Zero;
import dev.akinova.zero.api.text.Messages;
import dev.akinova.zero.kernel.command.annotation.Arg;
import dev.akinova.zero.kernel.command.annotation.Command;
import dev.akinova.zero.kernel.command.annotation.Sender;
import dev.akinova.zero.kernel.command.annotation.Subcommand;
import dev.akinova.zero.kernel.text.Text;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.command.CommandSender;

/** A command declared explicitly and constructed by the container. */
@Command(name = "greet", description = "Greet someone")
public final class GreetCommand {

    public static final AtomicInteger RUNS = new AtomicInteger();
    public static volatile boolean CONSTRUCTED;

    private final Messages messages;

    public GreetCommand(Messages messages, Zero zero) {
        this.messages = messages;
        CONSTRUCTED = messages != null && zero != null;
    }

    @Subcommand("<name>")
    public void greet(@Sender CommandSender sender, @Arg("name") String name) {
        RUNS.incrementAndGet();
        messages.send(sender, Text.plain("Hello " + name));
    }
}
