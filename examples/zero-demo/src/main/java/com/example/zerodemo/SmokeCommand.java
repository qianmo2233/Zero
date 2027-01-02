package com.example.zerodemo;

import static dev.akinova.zero.api.particle.Particles.ring;

import static org.bukkit.Particle.FLAME;

import dev.akinova.zero.Zero;
import dev.akinova.zero.api.item.Items;
import dev.akinova.zero.kernel.command.annotation.Command;
import dev.akinova.zero.kernel.command.annotation.Sender;
import dev.akinova.zero.kernel.command.annotation.Subcommand;
import dev.akinova.zero.kernel.data.Repository;
import dev.akinova.zero.kernel.text.Text;

import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.inventory.ItemStack;

/**
 * A console-runnable smoke check used by the real Paper CI job. It exercises commands, messages,
 * data and items without needing a player client.
 */
@Command(name = "zero-smoke", description = "Run the Zero smoke check")
public final class SmokeCommand {

    private final Zero zero;

    public SmokeCommand(Zero zero) {
        this.zero = zero;
    }

    @Subcommand("")
    public void run(@Sender CommandSender sender) {
        Repository<SmokeEntity, String> repository = zero.data(SmokeEntity.class);
        SmokeEntity saved = repository.save(new SmokeEntity("paper"));
        if (!repository.find(saved.id()).isPresent()) {
            throw new IllegalStateException("data round-trip failed");
        }
        ItemStack stack =
                Items.render(Items.builder(Material.STONE).name(Text.plain("Smoke")).build());
        if (stack.getType() != Material.STONE) {
            throw new IllegalStateException("item rendering failed");
        }
        RecipeExamples.check(zero);
        var center = org.bukkit.Bukkit.getWorlds().getFirst().getSpawnLocation();
        zero.particles().play(center, ring(FLAME));
        int online = zero.selection().onlinePlayers().count();
        sender.sendMessage("ZERO-SMOKE OK selection=" + online);
        zero.logger().info("ZERO-SMOKE OK selection=" + online);
    }
}
