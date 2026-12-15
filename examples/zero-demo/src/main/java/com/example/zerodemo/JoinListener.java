package com.example.zerodemo;

import dev.akinova.zero.Zero;
import dev.akinova.zero.api.runtime.Ticks;
import dev.akinova.zero.api.text.Messages;
import dev.akinova.zero.kernel.runtime.Component;
import dev.akinova.zero.kernel.text.Arg;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

/** A component that is also a Bukkit listener; it is registered and unregistered by the runtime. */
@Component
public final class JoinListener implements Listener {

    private final Zero zero;
    private final DemoConfig config;
    private final Messages messages;

    public JoinListener(Zero zero, DemoConfig config, Messages messages) {
        this.zero = zero;
        this.config = config;
        this.messages = messages;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        zero.scheduler()
                .runLater(
                        Ticks.of(config.welcomeDelay()),
                        () -> {
                            if (player.isOnline()) {
                                messages.send(
                                        player,
                                        messages.key("demo.welcome"),
                                        Arg.string("player", player.getName()));
                            }
                        });
    }
}
