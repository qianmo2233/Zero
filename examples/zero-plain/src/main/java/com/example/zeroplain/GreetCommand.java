package com.example.zeroplain;

import dev.akinova.zero.api.text.Messages;
import dev.akinova.zero.kernel.command.annotation.Arg;
import dev.akinova.zero.kernel.command.annotation.Command;
import dev.akinova.zero.kernel.command.annotation.Sender;
import dev.akinova.zero.kernel.command.annotation.Subcommand;
import org.bukkit.command.CommandSender;

/**
 * A command declared with {@code builder.command(GreetCommand.class)}: no package scan, no
 * {@code ZeroPlugin}. The container constructs it and injects the declared configuration.
 */
@Command(name = "greet", description = "Greet a player")
public final class GreetCommand {

    private final Messages messages;
    private final PlainConfig config;

    public GreetCommand(Messages messages, PlainConfig config) {
        this.messages = messages;
        this.config = config;
    }

    @Subcommand("<name>")
    public void greet(@Sender CommandSender sender, @Arg("name") String name) {
        messages.send(
                sender,
                messages.key("plain.greet"),
                dev.akinova.zero.kernel.text.Arg.string("name", name));
        if (config.announce()) {
            messages.send(
                    sender,
                    messages.key("plain.announce"),
                    dev.akinova.zero.kernel.text.Arg.string("name", name));
        }
    }
}
