package dev.akinova.zero.api.particle;

import static dev.akinova.zero.api.particle.Particles.fromCommand;
import static org.assertj.core.api.Assertions.*;

import org.bukkit.*;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

class ParticleCommandTest {
    private final Location origin = new Location(null, 12, 64, -8, 90, 0);

    @Test
    void omittedFieldsAndWorldCoordinates() {
        Shape spark = fromCommand("   /particle minecraft:flame  ");
        assertThat(spark.particle()).isEqualTo(Particle.FLAME);
        assertThat(spark.count()).isZero();
        assertThat(spark.positionAt(origin)).isEqualTo(origin).isNotSameAs(origin);
        assertThat(spark.speed()).isZero();
        Shape point = fromCommand("minecraft:particle heart 1 65 -3");
        assertThat(point.positionAt(origin).toVector())
                .isEqualTo(new org.bukkit.util.Vector(1.5, 65, -2.5));
        var mixed = fromCommand("particle heart 1.0 ~1 ~-2");
        assertThat(mixed.positionAt(origin).toVector())
                .isEqualTo(new org.bukkit.util.Vector(1, 65, -10));
    }

    @Test
    void deltaAndSourceBindAtPlayTime() {
        var effect =
                fromCommand("/particle minecraft:end_rod ~ ~1 ~ 0.1 -0.25 0.4 0.05 0 force @s");
        assertThat(effect.force()).isTrue();
        assertThat(effect.selector()).contains("@s");
        assertThat(effect.count()).isZero();
        assertThat(effect.speed()).isEqualTo(0.05);
        assertThat(effect.deltaAt(origin).toVector())
                .isEqualTo(new org.bukkit.util.Vector(0.1, -0.25, 0.4));
        assertThat(effect.positionAt(origin).getY()).isEqualTo(65);
        assertThat(effect.positionAt(origin.clone().add(1, 2, 3)).getY()).isEqualTo(67);
        assertThat(origin.getY()).isEqualTo(64);
        var changed = effect.count(12).spread(0.4).range(15).force(false);
        assertThat(changed.positionAt(origin).getY()).isEqualTo(65);
        assertThat(changed.deltaAt(origin).getY()).isEqualTo(0.4);
        assertThat(changed.selector()).isEmpty();
        assertThat(effect.count()).isZero();
    }

    @Test
    void localCoordinatesUseLeftUpForwardAndPitch() {
        var s = fromCommand("particle heart ^1 ^2 ^3");
        assertThat(s.positionAt(origin).getX()).isCloseTo(9.0, within(1e-6));
        assertThat(s.positionAt(origin).getY()).isCloseTo(66.0, within(1e-6));
        assertThat(s.positionAt(origin).getZ()).isCloseTo(-7.0, within(1e-6));
        origin.setPitch(-90);
        assertThat(s.positionAt(origin).getY()).isCloseTo(67.0, within(1e-6));
    }

    @Test
    void typedParticleOptionsAndSelector() {
        var s =
                fromCommand(
                        "/particle minecraft:dust{color: [1.0f, 0.0, 0.0], scale: 1.5f} ~ ~ ~ .4 .2 .4 0 20 normal @a[distance=..12]");
        var dust = (Particle.DustOptions) s.data();
        assertThat(dust.getColor()).isEqualTo(Color.RED);
        assertThat(dust.getSize()).isEqualTo(1.5f);
        assertThat(s.selector()).contains("@a[distance=..12]");
        assertThat(s.count()).isEqualTo(20);
        var fade =
                fromCommand(
                        "particle dust_color_transition{from_color:16711680,to_color:255,scale:1}");
        assertThat(((Particle.DustTransition) fade.data()).getToColor()).isEqualTo(Color.BLUE);
        assertThat(fromCommand("particle shriek{delay:5}").data()).isEqualTo(5);
        assertThat(fromCommand("particle sculk_charge{roll:0.5f}").data()).isEqualTo(.5f);
        assertThat(fromCommand("particle entity_effect{color:[1,0,0,1]}").data())
                .isEqualTo(Color.RED);
        assertThat(fromCommand("particle effect").data()).isInstanceOf(Particle.Spell.class);
        assertThat(fromCommand("particle dragon_breath").data()).isEqualTo(1f);
        assertThat(fromCommand("particle geyser{water_blocks:2}").data())
                .isInstanceOf(Particle.Geyser.class);
        assertThat(
                        fromCommand("particle geyser_base{water_blocks:2,burst_impulse_base:1.5}")
                                .data())
                .isInstanceOf(Particle.GeyserBase.class);
    }

    @Test
    void trailAndVibrationBindTheirWorldLazily() {
        var trail = fromCommand("particle trail{target:[1.2d,3.4,5],color:[0,1,0],duration:15}");
        var vibration =
                fromCommand(
                        "particle vibration{destination:{type:'minecraft:block',pos:[I;1,2,3]},arrival_in_ticks:6}");
        var server = MockBukkit.mock();
        try {
            var world = server.addSimpleWorld("test");
            var position = new Location(world, 0, 0, 0);
            assertThat(((Particle.Trail) trail.dataAt(position)).getTarget().getWorld())
                    .isSameAs(world);
            assertThat(((Particle.Trail) trail.data()).getTarget().getWorld()).isNull();
            assertThat(
                            ((Vibration.Destination.BlockDestination)
                                            ((Vibration) vibration.dataAt(position))
                                                    .getDestination())
                                    .getLocation()
                                    .getWorld())
                    .isSameAs(world);
            assertThat(
                            ((org.bukkit.block.data.BlockData)
                                            fromCommand(
                                                            "particle block{block_state:\"minecraft:stone\"}")
                                                    .data())
                                    .getMaterial())
                    .isEqualTo(Material.STONE);
            assertThat(
                            ((org.bukkit.inventory.ItemStack)
                                            fromCommand(
                                                            "particle item{item:{id:'minecraft:diamond',count:2}}")
                                                    .data())
                                    .getAmount())
                    .isEqualTo(2);
        } finally {
            MockBukkit.unmock();
        }
    }

    @Test
    void malformedInputAndOtherCommandsAreRejected() {
        for (String input :
                java.util.List.of(
                        "",
                        "/execute run particle flame",
                        "say hi",
                        "particle foo:heart",
                        "particle flame ~ ~",
                        "particle flame ^ ~ ~",
                        "particle flame ~ ~ ~ 1 2 3 4",
                        "particle flame ~ ~ ~ 1 2 3 -1 2",
                        "particle flame ~ ~ ~ 1 2 3 0 65537",
                        "particle flame ~ ~ ~ 1 2 3 0 1 force @a run foo",
                        "particle flame\nkill @a",
                        "particle dust",
                        "particle dust{color:[1,0,0],scale:0}",
                        "particle dust{color: [1,0,0],scale:1,scale:2}",
                        "particle flame{foo:1}",
                        "particle flame ~NaN 0 0",
                        "particle heart 1 2 3 0 0 0 0 0 force @s[tag=test] other")) {
            assertThatThrownBy(() -> fromCommand(input))
                    .as(input)
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
