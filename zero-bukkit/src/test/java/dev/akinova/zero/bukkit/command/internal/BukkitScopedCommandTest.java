package dev.akinova.zero.bukkit.command.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.akinova.zero.api.command.spi.CommandInstaller;
import dev.akinova.zero.api.runtime.Scheduler;
import dev.akinova.zero.api.runtime.Ticks;
import dev.akinova.zero.api.text.Messages;
import dev.akinova.zero.bukkit.text.internal.AdventureTextBackend;
import dev.akinova.zero.kernel.command.annotation.Async;
import dev.akinova.zero.kernel.command.annotation.Command;
import dev.akinova.zero.kernel.command.annotation.Subcommand;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import dev.akinova.zero.kernel.runtime.spi.TaskHandle;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.logging.Logger;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;

/** Runtime registration and individual removal of commands. */
class BukkitScopedCommandTest {

    private ServerMock server;
    private PluginMock plugin;
    private BukkitCommandInstaller installer;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        plugin = MockBukkit.createMockPlugin("ScopedCommandTest");
        Messages messages =
                new Messages(
                        "scoped-command-test",
                        new AdventureTextBackend(Logger.getLogger("scoped-command-test")),
                        Locale.US,
                        Path.of("missing"));
        installer =
                new BukkitCommandInstaller(
                        plugin, new NoopScheduler(), messages, Map.of(), Map.of(), Map.of());
    }

    @AfterEach
    void tearDown() {
        installer.uninstallAll();
        MockBukkit.unmock();
    }

    @Test
    void registerWorksBeforeAnyActivationInstallAndRemovalFreesTheRoot() {
        ScopedCommand first = new ScopedCommand();
        CommandInstaller.Registration registration = installer.register(first);
        org.bukkit.command.Command root = server.getCommandMap().getCommand("scoped");
        assertThat(root).isNotNull();
        CommandSender console = server.getConsoleSender();
        assertThat(root.execute(console, "scoped", new String[] {"run"})).isTrue();
        assertThat(first.runs).hasValue(1);

        registration.unregister();
        registration.unregister();

        assertThat(server.getCommandMap().getCommand("scoped")).isNull();
        assertThat(root.execute(console, "scoped", new String[] {"run"})).isFalse();
        assertThat(first.runs).hasValue(1);

        ScopedCommand replacement = new ScopedCommand();
        installer.register(replacement);
        org.bukkit.command.Command secondRoot = server.getCommandMap().getCommand("scoped");
        assertThat(secondRoot).isNotNull();
        assertThat(secondRoot.execute(console, "scoped", new String[] {"run"})).isTrue();
        assertThat(replacement.runs).hasValue(1);
    }

    @Test
    void activeCommandsShareOneNamespaceUntilTheyAreRemoved() {
        CommandInstaller.Registration first = installer.register(new ScopedCommand());

        assertThatThrownBy(() -> installer.register(new ScopedCommand()))
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        failure -> assertThat(failure.code()).isEqualTo(ErrorCode.DUPLICATE_ROUTE));

        first.unregister();
        CommandInstaller.Registration second = installer.register(new ScopedCommand());
        assertThat(server.getCommandMap().getCommand("scoped")).isNotNull();
        second.unregister();
    }

    @Test
    void removingAScopedCommandKeepsTheActivationCommand() {
        ActivationCommand staticCommand = new ActivationCommand();
        installer.install(List.of(staticCommand));
        ScopedCommand scoped = new ScopedCommand();
        CommandInstaller.Registration registration = installer.register(scoped);
        CommandSender console = server.getConsoleSender();

        registration.unregister();

        org.bukkit.command.Command root = server.getCommandMap().getCommand("activation");
        assertThat(root).isNotNull();
        assertThat(root.execute(console, "activation", new String[] {"run"})).isTrue();
        assertThat(staticCommand.runs).hasValue(1);
        assertThat(server.getCommandMap().getCommand("scoped")).isNull();
    }

    @Test
    void anInvalidDeclarationRegistersNothingAndRemainsRemovable() {
        assertThatThrownBy(() -> installer.register(new Object()))
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        failure ->
                                assertThat(failure.code()).isEqualTo(ErrorCode.DECLARATION_FAILED));
        assertThat(server.getCommandMap().getCommand("scoped")).isNull();

        CommandInstaller.Registration registration = installer.register(new ScopedCommand());
        assertThat(server.getCommandMap().getCommand("scoped")).isNotNull();
        registration.unregister();
    }

    @Test
    void uninstallAllRemovesStaticAndScopedCommands() {
        installer.install(List.of(new ActivationCommand()));
        CommandInstaller.Registration scoped = installer.register(new ScopedCommand());
        PlayerMock player = server.addPlayer("Online");

        installer.uninstallAll();

        assertThat(server.getCommandMap().getCommand("activation")).isNull();
        assertThat(server.getCommandMap().getCommand("scoped")).isNull();
        scoped.unregister();
        assertThatThrownBy(() -> installer.install(List.of(new ActivationCommand())))
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        failure ->
                                assertThat(failure.code())
                                        .isEqualTo(ErrorCode.LATE_COMMAND_REGISTRATION));
        assertThat(player.isOnline()).isTrue();
    }

    @Test
    void aPresentPlayerDoesNotBreakRegistrationOrRemoval() {
        server.addPlayer("Viewer");
        CommandInstaller.Registration registration = installer.register(new ScopedCommand());
        assertThat(server.getCommandMap().getCommand("scoped")).isNotNull();
        registration.unregister();
        assertThat(server.getCommandMap().getCommand("scoped")).isNull();
    }

    @Test
    void removingOneCommandCancelsOnlyItsAsyncWork() {
        DeferredScheduler scheduler = new DeferredScheduler();
        BukkitCommandInstaller asyncInstaller =
                new BukkitCommandInstaller(
                        plugin,
                        scheduler,
                        new Messages(
                                "scoped-command-test",
                                new AdventureTextBackend(Logger.getLogger("scoped-command-test")),
                                Locale.US,
                                Path.of("missing")),
                        Map.of(),
                        Map.of(),
                        Map.of());
        try {
            CommandInstaller.Registration first = asyncInstaller.register(new ScopedCommand());
            CommandInstaller.Registration second = asyncInstaller.register(new ActivationCommand());
            CommandSender console = server.getConsoleSender();
            server.getCommandMap()
                    .getCommand("scoped")
                    .execute(console, "scoped", new String[] {"delayed"});
            server.getCommandMap()
                    .getCommand("activation")
                    .execute(console, "activation", new String[] {"delayed"});
            assertThat(scheduler.tasks).hasSize(2);

            first.unregister();

            assertThat(scheduler.tasks.get(0).isCancelled()).isTrue();
            assertThat(scheduler.tasks.get(1).isCancelled()).isFalse();
            assertThat(server.getCommandMap().getCommand("scoped")).isNull();
            assertThat(server.getCommandMap().getCommand("activation")).isNotNull();

            second.unregister();
            assertThat(scheduler.tasks.get(1).isCancelled()).isTrue();
        } finally {
            asyncInstaller.uninstallAll();
        }
    }

    @Command(name = "scoped")
    public static final class ScopedCommand {

        private final AtomicInteger runs = new AtomicInteger();

        @Subcommand("run")
        public void run() {
            runs.incrementAndGet();
        }

        @Async
        @Subcommand("delayed")
        public void delayed() {
            runs.incrementAndGet();
        }
    }

    @Command(name = "activation")
    public static final class ActivationCommand {

        private final AtomicInteger runs = new AtomicInteger();

        @Subcommand("run")
        public void run() {
            runs.incrementAndGet();
        }

        @Async
        @Subcommand("delayed")
        public void delayed() {
            runs.incrementAndGet();
        }
    }

    private static final class DeferredScheduler implements Scheduler {

        private final List<TaskHandle> tasks = new java.util.ArrayList<>();

        @Override
        public TaskHandle runLater(Ticks delay, Runnable action) {
            return defer();
        }

        @Override
        public TaskHandle runRepeating(Ticks delay, Ticks period, Consumer<TaskHandle> action) {
            throw new UnsupportedOperationException();
        }

        @Override
        public TaskHandle runAsync(Runnable action) {
            return defer();
        }

        @Override
        public TaskHandle runAsyncRepeating(
                Ticks delay, Ticks period, Consumer<TaskHandle> action) {
            throw new UnsupportedOperationException();
        }

        @Override
        public TaskHandle sync(Runnable action) {
            return defer();
        }

        private TaskHandle defer() {
            Handle handle = new Handle();
            tasks.add(handle);
            return handle;
        }

        private static final class Handle implements TaskHandle {

            private boolean cancelled;

            @Override
            public void cancel() {
                cancelled = true;
            }

            @Override
            public boolean isCancelled() {
                return cancelled;
            }
        }
    }

    private static final class NoopScheduler implements Scheduler {

        @Override
        public TaskHandle runLater(Ticks delay, Runnable action) {
            return new Handle();
        }

        @Override
        public TaskHandle runRepeating(Ticks delay, Ticks period, Consumer<TaskHandle> action) {
            return new Handle();
        }

        @Override
        public TaskHandle runAsync(Runnable action) {
            return new Handle();
        }

        @Override
        public TaskHandle runAsyncRepeating(
                Ticks delay, Ticks period, Consumer<TaskHandle> action) {
            return new Handle();
        }

        @Override
        public TaskHandle sync(Runnable action) {
            return new Handle();
        }

        private static final class Handle implements TaskHandle {

            @Override
            public void cancel() {}

            @Override
            public boolean isCancelled() {
                return false;
            }
        }
    }
}
