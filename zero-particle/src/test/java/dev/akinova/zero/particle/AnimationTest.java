package dev.akinova.zero.particle;

import static dev.akinova.zero.api.particle.Particles.*;
import static dev.akinova.zero.particle.ZeroParticle.*;
import static org.assertj.core.api.Assertions.*;
import static org.bukkit.Particle.*;

import dev.akinova.zero.api.particle.Playback.State;
import java.util.*;
import org.junit.jupiter.api.*;
import org.mockbukkit.mockbukkit.MockBukkit;

class AnimationTest {
    Clock clock;

    @BeforeEach
    void setUp() {
        MockBukkit.mock();
        clock = new Clock();
    }

    @AfterEach
    void close() {
        clock.engine.close();
        MockBukkit.unmock();
    }

    @Test
    void coreShapesAndTimeline() {
        var charge =
                parallel(repeat(ring(FLAME).samples(6)).everyTicks(2).durationTicks(6), delay(5));
        var cast = sequence(charge, point(HEART));
        assertThat(cast.ticks()).isEqualTo(7);
        var run = cast.start(clock);
        clock.advance(1);
        assertThat(clock.samples).hasSize(6);
        run.pause();
        clock.advance(2);
        assertThat(run.tick()).isEqualTo(1);
        assertThat(run.state()).isEqualTo(State.PAUSED);
        run.resume();
        run.speed(2);
        clock.advance(3);
        assertThat(clock.samples).hasSize(19);
        assertThat(run.state()).isEqualTo(State.FINISHED);
        assertThat(clock.engine.active()).isZero();
        assertThatThrownBy(run::resume).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void playbackIsolationAndAtomicChanges() {
        var original = blackHole();
        var quiet = original.edit(DISK.then(OUTER_EMITTER), a -> a.ratePerTick(1));
        var left = quiet.start(clock);
        var right = original.start(clock);
        clock.advance(2);
        left.replace(DISK, spiral(SNOWFLAKE));
        left.edit(tree -> tree.insertBefore(COLLAPSE, new Part("wave"), shockwave()));
        assertThat(left.definition().parts()).hasSize(3);
        assertThat(right.definition()).isSameAs(original);
        var before = left.definition();
        assertThatThrownBy(() -> left.replace(new Part("unknown"), aura(HEART)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(left.definition()).isSameAs(before);
        left.edit(a -> a.moveBefore(COLLAPSE, new Part("wave")).remove(new Part("wave")));
        left.stop();
        left.stop();
        clock.advance(4);
        assertThat(right.tick()).isEqualTo(6);
        assertThat(left.tick()).isEqualTo(2);
        assertThat(clock.engine.active()).isOne();
        clock.engine.close();
        assertThat(right.state()).isEqualTo(State.STOPPED);
    }

    @Test
    void replayDoesNotRepeatDamageUnlessRequested() {
        for (ReplayPolicy policy : ReplayPolicy.values()) {
            List<Integer> hits = new ArrayList<>();
            var event = Animation.from(point(FLAME)).onStart(hits::add);
            var playback = sequence(delay(20), event, delay(29), event, delay(9)).start(clock);
            clock.advance(30);
            assertThat(hits).containsExactly(20);
            playback.seekTicks(10, policy);
            clock.advance(50);
            assertThat(hits)
                    .hasSize(
                            switch (policy) {
                                case DEDUPLICATE -> 2;
                                case PREVIEW -> 1;
                                case RETRIGGER -> 3;
                            });
            assertThat(playback.done()).isTrue();
        }
        assertThat(clock.samples).hasSize(9);
    }

    @Test
    void curvesAndLifetimeAreDeterministicAcrossSeeks() {
        var path = bezier(Vec.ZERO, vec(1, 2, 0), vec(2, 0, 0));
        assertThat(path.apply(0.5)).isEqualTo(vec(1, 1, 0));
        var mist =
                emitter(SNOWFLAKE)
                        .along(path)
                        .easing(ZeroParticle::smooth)
                        .durationTicks(4)
                        .lifetimeTicks(3)
                        .ratePerTick(2)
                        .acceleration(p -> vec(-p.z(), 0.1, p.x()))
                        .gravity(0.05);
        assertThat(mist.ticks()).isEqualTo(6);
        var play = mist.start(clock);
        clock.advance(3);
        assertThat(clock.samples).hasSize(12);
        var last = List.copyOf(clock.samples.subList(6, 12));
        clock.samples.clear();
        play.seekTicks(2);
        clock.advance(1);
        assertThat(clock.samples).isEqualTo(last);
        clock.advance(3);
        assertThat(play.done()).isTrue();
    }

    @Test
    void catalogIsComposable() {
        var tree =
                parallel(
                        aura(FLAME),
                        wings(END_ROD),
                        spiral(ENCHANT),
                        trail(HEART),
                        lightning(),
                        meteorShower(),
                        blackHole()
                                .disk(spiral(SNOWFLAKE))
                                .core(sphere(FLAME))
                                .collapse(burst(HEART)),
                        magicCircle().tilt(0.5).roll(0.2).radius(2),
                        shockwave());
        var play = tree.start(clock);
        clock.advance(105);
        assertThat(play.failure()).isEmpty();
        assertThat(play.done()).isTrue();
        assertThat(clock.samples.size()).isGreaterThan(5000);
        assertThat(clock.queue).isEmpty();
    }

    @Test
    void waitForRemoteSweepWithTimeoutAndLateArrival() {
        clock.cross = true;
        var shot =
                projectile(FLAME)
                        .onBlockHit(bounce(0.5))
                        .collisionFallback(1, CollisionFallback.DISSIPATE)
                        .lifetimeTicks(5);
        var run = shot.start(clock);
        clock.advance(1);
        assertThat(clock.samples).isEmpty();
        clock.transfer();
        clock.advance(1);
        assertThat(clock.samples).hasSize(1);
        clock.advance(4);
        clock.transfer();
        assertThat(run.unresolved()).isOne();
        assertThat(clock.samples).hasSize(1);
        assertThat(clock.rays).isOne();
        assertThat(run.done()).isTrue();
    }

    @Test
    void unloadedChunksAndBounceAndSplit() {
        clock.loaded = false;
        var shot = projectile(FLAME).lifetimeTicks(4).onBlockHit(1);
        var visual = shot.collisionFallback(0, CollisionFallback.VISUAL_ONLY).start(clock);
        clock.advance(6);
        assertThat(visual.unresolved()).isOne();
        assertThat(clock.rays).isZero();
        assertThat(clock.samples).hasSize(4);
        clock.samples.clear();
        clock.loaded = true;
        clock.wall = true;
        shot.start(clock);
        clock.advance(4);
        assertThat(clock.samples.getLast().getZ()).isNegative();
        clock.samples.clear();
        clock.wall = true;
        shot.split(4).start(clock);
        clock.advance(6);
        assertThat(clock.samples.size()).isGreaterThan(4);
    }

    @Test
    void finalEntityImpactAndCancellation() {
        var player = MockBukkit.getMock().addPlayer();
        clock.entity = player;
        List<ParticleHit> hits = new ArrayList<>();
        var shot =
                projectile(FLAME)
                        .lifetimeTicks(1)
                        .filter(e -> e == player)
                        .onEntityHit(burst(SNOWFLAKE), hits::add);
        var stopped = shot.start(clock);
        clock.advance(1);
        stopped.stop();
        clock.advance(2);
        assertThat(hits).isEmpty();
        var normal = shot.start(clock);
        clock.advance(3);
        assertThat(normal.done()).isTrue();
        assertThat(hits)
                .singleElement()
                .satisfies(hit -> assertThat(hit.entity()).isSameAs(player));
    }

    @Test
    void budgetsAndInvalidPaths() {
        assertThatThrownBy(() -> new Part("x/")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ring(FLAME).color(org.bukkit.Color.RED))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> aura(FLAME).ratePerTick(1))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new Vec(Double.NaN, 1, 0))
                .isInstanceOf(IllegalArgumentException.class);
        var run = emitter(FLAME).ratePerTick(9000).start(clock);
        clock.advance(2);
        assertThat(run.state()).isEqualTo(State.FAILED);
        assertThat(run.failure()).isPresent();
    }

    @Test
    void editingOneLayerKeepsOtherPendingHits() {
        var player = MockBukkit.getMock().addPlayer();
        clock.entity = player;
        List<ParticleHit> hits = new ArrayList<>();
        var shot = projectile(END_ROD).onEntityHit(burst(SNOWFLAKE), hits::add);
        var run = parallel(shot, shot).start(clock);
        clock.advance(1);
        run.replace(new Part("part0"), aura(HEART));
        clock.advance(1);
        assertThat(hits).hasSize(1);
        run.seekTicks(0);
        clock.advance(3);
        assertThat(hits).hasSize(1);
        run.seekTicks(0, ReplayPolicy.RETRIGGER);
        clock.advance(3);
        assertThat(hits).hasSize(2);
    }

    @Test
    void blockHitAndTravelAcrossChunkBoundary() {
        clock.center.setZ(15.5);
        List<org.bukkit.Location> hits = new ArrayList<>();
        var shot = projectile(END_ROD).onBlockHit(0.8, hits::add).speed(3).lifetimeTicks(3);
        var run = shot.start(clock);
        clock.advance(1);
        assertThat(clock.rays).isEqualTo(2);
        clock.wall = true;
        clock.advance(3);
        assertThat(hits).hasSize(1);
        assertThat(run.done()).isTrue();
        assertThat(run.unresolved()).isZero();
    }

    @Test
    void purePreviewSamplesFrameWithoutCallbacks() {
        var event = new java.util.concurrent.atomic.AtomicInteger();
        var cast =
                sequence(
                                delay(2),
                                parallel(
                                        emitter(FLAME)
                                                .ratePerTick(3)
                                                .lifetimeTicks(5)
                                                .durationTicks(10),
                                        aura(HEART).onStart(t -> event.incrementAndGet())))
                        .style(s -> s.count(2));
        List<Vec> points = new ArrayList<>();
        cast.preview(
                2,
                (v, s) -> {
                    points.add(v);
                    assertThat(s.count()).isEqualTo(2);
                });
        assertThat(points).hasSize(27);
        assertThat(event.get()).isZero();
        assertThat(clock.engine.active()).isZero();
        assertThatThrownBy(() -> cast.preview(-1, (v, s) -> {}))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void repeatGetsANewEventIdentityEvenWithOneDefinition() {
        List<Integer> fired = new ArrayList<>();
        var single = delay(1).onStart(fired::add);
        var run = repeat(single).everyTicks(3).durationTicks(10).start(clock);
        clock.advance(5);
        run.seekTicks(1);
        clock.advance(9);
        assertThat(fired).containsExactly(0, 3, 6, 9);
    }

    @Test
    void independentStateAndAppearanceStayReproducible() {
        var snow =
                emitter(FLAME)
                        .ratePerTick(2)
                        .durationTicks(1)
                        .lifetimeTicks(5)
                        .update(
                                p ->
                                        p.position(vec(p.index(), p.age(), 0))
                                                .velocity(vec(1, 0, 0))
                                                .lifetime(p.index() == 0 ? 1 : 4))
                        .appearance((p, s) -> p.index() == 0 ? point(SNOWFLAKE) : s);
        List<org.bukkit.Particle> types = new ArrayList<>();
        snow.preview(0, (v, s) -> types.add(s.particle()));
        assertThat(types).containsExactly(SNOWFLAKE, FLAME);
        var playback = snow.start(clock);
        clock.advance(4);
        assertThat(clock.samples).hasSize(5);
        assertThat(clock.samples.getLast().getY()).isEqualTo(69);
        assertThat(playback.failure()).isEmpty();
    }

    @Test
    void repeatedTicksAndLiveReplacementStartLocally() {
        var seen = new ArrayList<Integer>();
        var run = blackHole().start(clock);
        clock.advance(55);
        run.replace(DISK, frame(3, (tick, progress, out) -> seen.add(tick)));
        clock.advance(4);
        assertThat(seen).containsExactly(0, 1, 2);
        assertThat(run.tick()).isEqualTo(59);
    }

    @Test
    void visualBudgetAndAudienceDoNotChangeGameplay() {
        var sparse = new Clock(1);
        var viewer = MockBukkit.getMock().addPlayer();
        clock.entity = viewer;
        sparse.entity = viewer;
        List<ParticleHit> hits = new ArrayList<>();
        var shot = projectile(END_ROD).onEntityHit(point(HEART), hits::add).lifetimeTicks(2);
        var cast = parallel(aura(FLAME).durationTicks(3), shot);
        cast.start(clock);
        cast.style(shape -> shape.viewers(viewer)).start(sparse);
        clock.advance(3);
        sparse.advance(3);
        assertThat(clock.samples.size()).isGreaterThan(sparse.samples.size());
        assertThat(sparse.samples).hasSize(3);
        assertThat(hits).hasSize(2);
        assertThat(clock.rays).isEqualTo(sparse.rays);
        assertThat(sparse.engine.active()).isZero();
    }

    @Test
    void cancelledForeignSweepCannotDispatch() {
        clock.cross = true;
        var cast =
                projectile(FLAME)
                        .onBlockHit(
                                1,
                                at -> {
                                    throw new AssertionError("stale hit");
                                });
        var run = cast.start(clock);
        clock.advance(1);
        run.stop();
        clock.transfer();
        assertThat(clock.rays).isZero();
        assertThat(clock.engine.active()).isZero();
    }

    @Test
    void wingsTurnWithTheirAnchor() {
        var wings = wings(END_ROD);
        wings.start(clock);
        clock.advance(1);
        var first = clock.samples.getFirst();
        clock.samples.clear();
        clock.center.setYaw(90);
        clock.advance(1);
        var second = clock.samples.getFirst();
        assertThat(first.getX()).isNegative();
        assertThat(second.getX()).isPositive();
        assertThat(second.getZ()).isNegative();
    }
}
