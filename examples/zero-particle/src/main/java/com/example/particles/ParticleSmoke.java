package com.example.particles;

import static dev.akinova.zero.api.particle.Particles.*;
import static dev.akinova.zero.particle.ZeroParticle.*;

import static org.bukkit.Particle.*;

import dev.akinova.zero.Zero;
import dev.akinova.zero.api.particle.Playback;
import dev.akinova.zero.api.runtime.Ticks;
import dev.akinova.zero.kernel.command.annotation.Command;
import dev.akinova.zero.kernel.command.annotation.Sender;
import dev.akinova.zero.kernel.command.annotation.Subcommand;
import dev.akinova.zero.particle.CollisionFallback;

import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Run from the console for an end-to-end test, or as a player for a visual demo. */
@Command(name = "particle-smoke", description = "Run the Zero Particle demo")
public final class ParticleSmoke {
    private final Zero zero;
    private final JavaPlugin plugin;

    public ParticleSmoke(Zero zero, JavaPlugin plugin) {
        this.zero = zero;
        this.plugin = plugin;
    }

    @Subcommand("")
    public void run(@Sender CommandSender sender) {
        var fx = zero.particles();
        var halo = ring(FLAME).radius(2);
        if (sender instanceof Player player) {
            fx.play(player, "/particle minecraft:heart ^ ^1 ^2 0 0 0 0 1 normal @s");
            fx.play(
                    player,
                    sequence(
                            parallel(repeat(halo).everyTicks(2).durationTicks(40), spiral(END_ROD)),
                            blackHole().disk(spiral(SNOWFLAKE))));
            return;
        }
        var center =
                plugin.getServer().getWorlds().getFirst().getSpawnLocation().clone().add(0, 4, 0);
        var hits = new AtomicInteger();
        var core = fx.play(center, halo);
        var parsed =
                fromCommand(
                        "/particle minecraft:dust{color:[1.0,0.25,0.0],scale:1.2} ~ ~1 ~ .25 .5 .25"
                            + " 0 12 force @a");
        var nativeDraw = fx.play(center, "particle end_rod ^ ^1 ^2 0 1 0 0.1 0 normal");
        var item =
                fromCommand(
                        "particle"
                            + " item{item:{id:'minecraft:diamond_sword',components:{'minecraft:damage':2}}}");
        var block =
                fromCommand(
                        "particle"
                            + " block{block_state:{Name:'minecraft:oak_log',Properties:{axis:'x'}}}");
        var demo =
                fx.play(
                        center,
                        sequence(
                                parallel(
                                        parsed,
                                        item,
                                        block,
                                        repeat(halo).everyTicks(2).durationTicks(8),
                                        spiral(END_ROD).durationTicks(8)),
                                shockwave().onStart(t -> hits.incrementAndGet())));
        var cancelled = fx.play(center, blackHole());
        cancelled.stop();
        var boundary =
                fx.play(
                        center,
                        projectile(FLAME)
                                .offset(16384, 0, 0)
                                .onBlockHit(bounce(0.4))
                                .collisionFallback(2, CollisionFallback.DISSIPATE)
                                .lifetimeTicks(5));
        var remote = remoteHit(center);
        var count = new AtomicInteger();
        zero.scheduler()
                .runRepeating(
                        Ticks.of(1),
                        Ticks.of(1),
                        task -> {
                            if (core.done()
                                    && nativeDraw.done()
                                    && demo.done()
                                    && boundary.done()
                                    && remote.get()) {
                                task.cancel();
                                if (core.state() != Playback.State.FINISHED
                                        || nativeDraw.state() != Playback.State.FINISHED
                                        || demo.state() != Playback.State.FINISHED
                                        || cancelled.state() != Playback.State.STOPPED
                                        || boundary.state() != Playback.State.FINISHED
                                        || boundary.unresolved() != 1
                                        || hits.get() != 1) {
                                    throw new IllegalStateException(
                                            "Particle check failed: "
                                                    + core.state()
                                                    + " "
                                                    + demo.state()
                                                    + " "
                                                    + boundary.state()
                                                    + " "
                                                    + boundary.unresolved()
                                                    + " "
                                                    + hits.get());
                                }
                                plugin.getLogger()
                                        .info(
                                                "ZERO-PARTICLE OK core, command, timeline, unloaded"
                                                        + " boundary, cancellation, remote target");
                            } else if (count.incrementAndGet() > 600) {
                                task.cancel();
                                throw new IllegalStateException("Particle playback timed out");
                            }
                        });
    }

    // Only the isolated smoke harness creates a distant fixture. The engine must never
    // generate a chunk on behalf of a projectile.
    private AtomicBoolean remoteHit(Location center) {
        var complete = new AtomicBoolean(!Boolean.getBoolean("zero.smoke.particles"));
        if (complete.get()) return complete;
        var world = center.getWorld();
        double x = (center.getBlockX() >> 4) * 16 + 1032.5;
        double z = (center.getBlockZ() >> 4) * 16 + 8.5;
        var destination = new Location(world, x, world.getMaxHeight() - 10, z);
        var owner = zero.executors().region(destination);
        world.getChunkAtAsync(destination)
                .thenRun(() -> owner.execute(() -> launch(center, destination, complete)))
                .exceptionally(
                        error -> {
                            plugin.getLogger().warning("Remote setup failed: " + error);
                            return null;
                        });
        return complete;
    }

    private void launch(Location center, Location destination, AtomicBoolean complete) {
        var world = destination.getWorld();
        int cx = destination.getBlockX() >> 4, cz = destination.getBlockZ() >> 4;
        world.addPluginChunkTicket(cx, cz, plugin);
        var stand =
                world.spawn(
                        destination,
                        ArmorStand.class,
                        entity -> {
                            entity.setGravity(false);
                            entity.setPersistent(false);
                        });
        Runnable cleanup =
                () -> {
                    stand.remove();
                    world.removePluginChunkTicket(cx, cz, plugin);
                };
        var offset = destination.clone().subtract(center);
        var bolt =
                projectile(END_ROD)
                        .offset(offset.getX(), offset.getY() + 0.75, offset.getZ() - 2)
                        .seekTarget(stand)
                        .speed(3)
                        .lifetimeTicks(12)
                        .filter(entity -> entity == stand)
                        .collisionFallback(30, CollisionFallback.DISSIPATE)
                        .onEntityHit(
                                burst(HEART),
                                hit -> {
                                    if (!plugin.getServer().isOwnedByCurrentRegion(hit.entity()))
                                        throw new IllegalStateException(
                                                "Hit delivered outside target context");
                                    cleanup.run();
                                    complete.set(true);
                                });
        var run = zero.particles().play(center, bolt);
        zero.executors()
                .region(destination)
                .executeLater(
                        Ticks.of(100),
                        () -> {
                            if (complete.get()) return;
                            cleanup.run();
                            throw new IllegalStateException(
                                    "Missing remote hit, state="
                                            + run.state()
                                            + ", unresolved="
                                            + run.unresolved(),
                                    run.failure().orElse(null));
                        });
    }
}
