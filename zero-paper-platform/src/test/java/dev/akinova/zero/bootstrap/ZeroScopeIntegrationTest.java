package dev.akinova.zero.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.akinova.zero.Zero;
import dev.akinova.zero.api.runtime.Ticks;
import dev.akinova.zero.api.runtime.scope.ZeroScope;
import dev.akinova.zero.kernel.command.annotation.Command;
import dev.akinova.zero.kernel.command.annotation.Subcommand;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import dev.akinova.zero.testfixtures.progressive.PlainPlugin;
import java.util.concurrent.atomic.AtomicInteger;
import net.kyori.adventure.text.Component;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.PluginDescriptionFile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

/** End-to-end scope ownership: listeners, tasks and commands on the real runtime lifecycle. */
class ZeroScopeIntegrationTest {

    private ServerMock server;
    private PlainPlugin plugin;
    private Zero zero;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        plugin =
                MockBukkit.loadWith(
                        PlainPlugin.class,
                        new PluginDescriptionFile(
                                "ZeroScopeIntegration", "1.0.0", PlainPlugin.class.getName()));
        ScopeShutdownProbe.EVENTS.clear();
        zero = Zero.builder(plugin).component(ScopeShutdownProbe.class).enable();
    }

    @AfterEach
    void tearDown() {
        if (zero != null) {
            zero.close();
            zero = null;
        }
        MockBukkit.unmock();
    }

    @Test
    void listenersAndTasksStopAtCloseWhileASiblingScopeKeepsRunning() {
        PlayerMock player = server.addPlayer("Player");
        ZeroScope game = zero.scope("game");
        ZeroScope match = game.child("match");
        AtomicInteger joins = new AtomicInteger();
        AtomicInteger ticks = new AtomicInteger();
        ZeroScope.Registration listener =
                match.listen(PlayerJoinEvent.class, event -> joins.incrementAndGet());
        match.scheduler().runRepeating(Ticks.of(1), Ticks.of(1), task -> ticks.incrementAndGet());
        game.listen(PlayerJoinEvent.class, event -> joins.addAndGet(100));

        server.getPluginManager().callEvent(new PlayerJoinEvent(player, Component.empty()));
        server.getScheduler().performTicks(1);
        assertThat(joins).hasValue(101);
        assertThat(ticks.get()).isGreaterThan(0);

        int afterClose = ticks.get();
        match.close();
        assertThat(match.isClosed()).isTrue();
        assertThat(listener.isClosed()).isTrue();
        assertThat(game.isClosed()).isFalse();

        server.getPluginManager().callEvent(new PlayerJoinEvent(player, Component.empty()));
        server.getScheduler().performTicks(3);
        assertThat(joins).hasValue(201);
        assertThat(ticks).hasValue(afterClose);

        game.close();
        server.getPluginManager().callEvent(new PlayerJoinEvent(player, Component.empty()));
        server.getScheduler().performTicks(2);
        assertThat(joins).hasValue(201);
        assertThat(ticks).hasValue(afterClose);
    }

    @Test
    void scopedCommandsUseTheLazyInstallerAndReuseTheirNameAfterClose() {
        ScopedCommand first = new ScopedCommand();
        ZeroScope one = zero.scope("commands");
        one.command(first);

        org.bukkit.command.Command root = server.getCommandMap().getCommand("scoped");
        assertThat(root).isNotNull();
        assertThat(root.execute(server.getConsoleSender(), "scoped", new String[] {"run"}))
                .isTrue();
        assertThat(first.runs).hasValue(1);

        one.close();
        assertThat(server.getCommandMap().getCommand("scoped")).isNull();
        assertThat(root.execute(server.getConsoleSender(), "scoped", new String[] {"run"}))
                .isFalse();
        assertThat(first.runs).hasValue(1);

        ScopedCommand second = new ScopedCommand();
        ZeroScope two = zero.scope("commands-2");
        two.command(second);
        org.bukkit.command.Command replacement = server.getCommandMap().getCommand("scoped");
        assertThat(replacement).isNotNull();
        assertThat(replacement.execute(server.getConsoleSender(), "scoped", new String[] {"run"}))
                .isTrue();
        assertThat(second.runs).hasValue(1);

        two.close();
        zero.close();
        zero = null;
        assertThat(server.getCommandMap().getCommand("scoped")).isNull();
    }

    @Test
    void zeroCloseClosesRemainingScopesAndRejectsNewOnes() {
        PlayerMock player = server.addPlayer("Closing");
        ScopedCommand command = new ScopedCommand();
        ZeroScope scope = zero.scope("remaining");
        AtomicInteger joins = new AtomicInteger();
        scope.listen(PlayerJoinEvent.class, event -> joins.incrementAndGet());
        scope.command(command);
        Zero closed = zero;

        zero.close();
        zero = null;

        assertThat(scope.isClosed()).isTrue();
        assertThat(server.getCommandMap().getCommand("scoped")).isNull();
        assertThatThrownBy(() -> closed.scope("later"))
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        failure ->
                                assertThat(failure.code()).isEqualTo(ErrorCode.LIFECYCLE_CLOSED));
        assertThatThrownBy(scope::scheduler)
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        failure ->
                                assertThat(failure.code()).isEqualTo(ErrorCode.LIFECYCLE_CLOSED));
        server.getPluginManager().callEvent(new PlayerJoinEvent(player, Component.empty()));
        assertThat(joins).hasValue(0);
    }

    @Test
    void reloadKeepsScopesAndTheirCommandsAlive() {
        ZeroScope scope = zero.scope("reload");
        AtomicInteger closures = new AtomicInteger();
        scope.onClose(closures::incrementAndGet);
        ScopedCommand command = new ScopedCommand();
        scope.command(command);

        zero.reload();

        assertThat(scope.isClosed()).isFalse();
        assertThat(closures).hasValue(0);
        org.bukkit.command.Command root = server.getCommandMap().getCommand("scoped");
        assertThat(root).isNotNull();
        assertThat(root.execute(server.getConsoleSender(), "scoped", new String[] {"run"}))
                .isTrue();

        scope.close();
        assertThat(closures).hasValue(1);
        assertThat(server.getCommandMap().getCommand("scoped")).isNull();
    }

    @Test
    void zeroClosesScopesBeforeComponentPreDestroy() {
        ZeroScope scope = zero.scope("shutdown-order");
        scope.onClose(() -> ScopeShutdownProbe.EVENTS.add("scope"));

        zero.close();
        zero = null;

        assertThat(ScopeShutdownProbe.EVENTS).containsExactly("scope", "component");
    }

    @Command(name = "scoped")
    public static final class ScopedCommand {

        private final AtomicInteger runs = new AtomicInteger();

        @Subcommand("run")
        public void run() {
            runs.incrementAndGet();
        }
    }
}
