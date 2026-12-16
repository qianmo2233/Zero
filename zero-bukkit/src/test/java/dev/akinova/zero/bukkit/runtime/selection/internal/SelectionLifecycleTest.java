package dev.akinova.zero.bukkit.runtime.selection.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.akinova.zero.api.runtime.selection.EntityHandle;
import dev.akinova.zero.api.runtime.selection.LiveSelection;
import dev.akinova.zero.api.runtime.selection.PlayerHandle;
import dev.akinova.zero.api.runtime.selection.SnapshotSelection;
import dev.akinova.zero.bukkit.runtime.execution.internal.BukkitExecutionService;
import dev.akinova.zero.bukkit.runtime.internal.BukkitRuntimeBackend;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import dev.akinova.zero.kernel.runtime.spi.RuntimeBackend;
import dev.akinova.zero.kernel.runtime.spi.TaskHandle;
import java.util.logging.Logger;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;

/** Selection lifetime, closed state and Folia owning-context handle access. */
class SelectionLifecycleTest {

    private ServerMock server;
    private PluginMock plugin;
    private World world;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        plugin = MockBukkit.createMockPlugin("ZeroSelectionLifecycle");
        world = server.addSimpleWorld("lifecycle-world");
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    void closingTheServiceInvalidatesLiveSelectionsAndHandlesButKeepsSnapshots() {
        BukkitSelectionService selection =
                new BukkitSelectionService(plugin, new BukkitRuntimeBackend(plugin));
        PlayerMock player = server.addPlayer("Lifetime");
        player.setLocation(new Location(world, 0, 64, 0));
        LiveSelection<?> live = selection.onlinePlayers();
        SnapshotSelection<org.bukkit.entity.Player> snapshot = selection.onlinePlayers().snapshot();
        PlayerHandle handle = selection.player(player.getUniqueId());

        selection.close();

        assertClosed(() -> live.toList());
        assertClosed(handle::isPresent);
        assertClosed(() -> handle.health().set(10));
        assertClosed(() -> handle.teleport(new Location(world, 1, 64, 1)));
        assertClosed(() -> handle.execute(() -> {}));
        assertClosed(() -> selection.player(player.getUniqueId()));
        assertClosed(selection::onlinePlayers);

        assertThat(snapshot.toList()).containsExactly(player);
    }

    @Test
    void aHandleIsUsableInTheRegionThatOwnsItsTarget() {
        FoliaRegionLikeBackend regionContext = new FoliaRegionLikeBackend();
        BukkitExecutionService executions = new BukkitExecutionService(plugin, regionContext);
        BukkitSelectionService selection =
                new BukkitSelectionService(plugin, regionContext, executions);
        try {
            PlayerMock player = server.addPlayer("RegionOwned");
            player.setLocation(new Location(world, 0, 64, 0));
            Entity zombie = world.spawnEntity(new Location(world, 0, 64, 0), EntityType.ZOMBIE);
            PlayerHandle playerHandle = selection.player(player.getUniqueId());
            EntityHandle entityHandle = selection.entity(zombie.getUniqueId());

            assertThat(playerHandle.name().get()).isEqualTo("RegionOwned");
            playerHandle.health().set(10);
            assertThat(player.getHealth()).isEqualTo(10.0);
            assertThat(entityHandle.type().get()).isEqualTo(EntityType.ZOMBIE);
            assertThat(entityHandle.isValid()).isTrue();
        } finally {
            selection.close();
            executions.close();
        }
    }

    private static void assertClosed(ThrowingRunnable action) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        failure ->
                                assertThat(failure.code()).isEqualTo(ErrorCode.LIFECYCLE_CLOSED));
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run();
    }

    /** A runtime whose only global thread is elsewhere: the current thread is a region thread. */
    private static final class FoliaRegionLikeBackend implements RuntimeBackend {

        @Override
        public Logger logger() {
            return Logger.getLogger("selection-region");
        }

        @Override
        public boolean isGlobalThread() {
            return false;
        }

        @Override
        public TaskHandle schedule(
                long delayTicks, long periodTicks, boolean async, Runnable action) {
            throw new UnsupportedOperationException("not used");
        }

        @Override
        public void registerListener(Object listener) {
            throw new UnsupportedOperationException("not used");
        }

        @Override
        public void unregisterListener(Object listener) {
            throw new UnsupportedOperationException("not used");
        }
    }
}
