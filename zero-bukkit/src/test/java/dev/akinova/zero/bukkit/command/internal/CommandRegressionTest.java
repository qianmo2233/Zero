package dev.akinova.zero.bukkit.command.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.akinova.zero.api.runtime.Scheduler;
import dev.akinova.zero.api.runtime.Ticks;
import dev.akinova.zero.api.text.Messages;
import dev.akinova.zero.bukkit.text.internal.AdventureTextBackend;
import dev.akinova.zero.kernel.command.ArgumentType;
import dev.akinova.zero.kernel.command.annotation.Arg;
import dev.akinova.zero.kernel.command.annotation.Command;
import dev.akinova.zero.kernel.command.annotation.Sender;
import dev.akinova.zero.kernel.command.annotation.Subcommand;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import dev.akinova.zero.kernel.runtime.spi.TaskHandle;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.logging.Logger;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.ConsoleCommandSenderMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;

/** Regressions for AUD-CMD-01..05, GAP-02/03, GAP-RT-7 and AUD-E2E-10. */
class CommandRegressionTest {

    private ServerMock server;
    private PluginMock plugin;
    private Messages messages;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        plugin = MockBukkit.createMockPlugin("CommandRegressionTest");
        messages =
                new Messages(
                        "command-regression",
                        new AdventureTextBackend(Logger.getLogger("command-regression")),
                        Locale.US,
                        Path.of("missing"));
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    private BukkitCommandInstaller installer() {
        return new BukkitCommandInstaller(
                plugin, new DirectScheduler(), messages, Map.of(), Map.of(), Map.of());
    }

    // ---------------------------------------------------------------- AUD-CMD-01

    @Test
    void duplicateArgumentNamesAreRejectedAtActivation() {
        BukkitCommandInstaller installer = installer();
        assertThatThrownBy(() -> installer.install(List.of(new DuplicateArgCommand())))
                .isInstanceOf(ZeroException.class)
                .satisfies(
                        failure ->
                                assertThat(((ZeroException) failure).code())
                                        .isEqualTo(ErrorCode.INVALID_ARGUMENT));
        assertThat(server.getCommandMap().getCommand("dupprobe")).isNull();
        installer.uninstallAll();
    }

    // ---------------------------------------------------------------- AUD-CMD-02

    @Test
    void parserRuntimeExceptionBecomesAZero1103Receipt() {
        BukkitCommandInstaller installer =
                new BukkitCommandInstaller(
                        plugin,
                        new DirectScheduler(),
                        messages,
                        Map.of(
                                Token.class,
                                new ArgumentType<Token>() {
                                    @Override
                                    public Token parse(String input) {
                                        throw new IllegalStateException("token rejected");
                                    }
                                }),
                        Map.of(),
                        Map.of());
        installer.install(List.of(new CustomParserCommand()));
        PlayerMock player = server.addPlayer("Tester");

        server.dispatchCommand(player, "parserprobe pay 12.5");

        assertThat(CustomParserCommand.INVOKED).hasValue(0);
        assertThat(lastMessage(player)).contains("ZERO-1103");
        installer.uninstallAll();
    }

    @Test
    void durationOverflowBecomesAZero1103Receipt() {
        BukkitCommandInstaller installer = installer();
        installer.install(List.of(new DurationProbeCommand()));
        PlayerMock player = server.addPlayer("Tester");

        server.dispatchCommand(player, "durprobe wait 9223372036854775807d");

        assertThat(DurationProbeCommand.INVOKED).hasValue(0);
        assertThat(lastMessage(player)).contains("ZERO-1103");
        installer.uninstallAll();
    }

    // ---------------------------------------------------------------- AUD-CMD-05

    @Test
    void nonFiniteNumericArgumentsAreRejected() {
        BukkitCommandInstaller installer = installer();
        installer.install(List.of(new NumberProbeCommand()));
        PlayerMock player = server.addPlayer("Tester");

        for (String value : List.of("NaN", "Infinity", "-Infinity", "1e400", "1d")) {
            NumberProbeCommand.INVOKED.set(0);
            server.dispatchCommand(player, "numprobe double " + value);
            assertThat(NumberProbeCommand.INVOKED)
                    .as("double argument '%s' must be rejected as not a finite number", value)
                    .hasValue(0);
        }
        assertThat(lastMessage(player)).contains("ZERO-1103");
        installer.uninstallAll();
    }

    // ---------------------------------------------------------------- AUD-CMD-03

    @Test
    void enumSuggestionsAreAcceptedByTheParser() {
        BukkitCommandInstaller installer = installer();
        installer.install(List.of(new CompletionProbeCommand()));
        PlayerMock player = server.addPlayer("Ada");
        org.bukkit.command.Command root = server.getCommandMap().getCommand("completeprobe");

        List<String> suggestions =
                root.tabComplete(player, "completeprobe", new String[] {"shade", ""});

        assertThat(suggestions).isNotEmpty();
        for (String suggestion : suggestions) {
            CompletionProbeCommand.ACCEPTED.set(0);
            server.dispatchCommand(player, "completeprobe shade " + suggestion);
            assertThat(CompletionProbeCommand.ACCEPTED)
                    .as("completion candidate '%s' must be parseable", suggestion)
                    .hasValue(1);
        }
        installer.uninstallAll();
    }

    @Test
    void greedyArgumentsKeepSuggestingAfterTheFirstToken() {
        BukkitCommandInstaller installer = installer();
        installer.install(List.of(new CompletionProbeCommand()));
        PlayerMock player = server.addPlayer("Ada");
        server.addPlayer("Alex");
        org.bukkit.command.Command root = server.getCommandMap().getCommand("completeprobe");

        assertThat(root.tabComplete(player, "completeprobe", new String[] {"tell", ""}))
                .contains("Ada", "Alex");
        assertThat(root.tabComplete(player, "completeprobe", new String[] {"tell", "Ada", ""}))
                .contains("Alex");
        installer.uninstallAll();
    }

    @Test
    void completionAndDispatchUseRouteOrderEvenWhenJavaParametersAreReversed() {
        var installer = installer();
        var command = new OrderProbe();
        installer.install(List.of(command));
        var player = server.addPlayer("Ada");
        var root = server.getCommandMap().getCommand("orderprobe");

        assertThat(root.tabComplete(player, "orderprobe", new String[] {"set", "stone", "t"}))
                .contains("true");
        server.dispatchCommand(player, "orderprobe set stone true");
        assertThat(command.value).isEqualTo("stone=true");
        server.dispatchCommand(player, "orderprobe set glass");
        assertThat(command.value).isEqualTo("glass=false");
        installer.uninstallAll();
    }

    @Command(name = "orderprobe")
    public static final class OrderProbe {
        String value;

        @Subcommand("set <name> [flag]")
        public void set(
                @Arg(value = "flag", defaultValue = "false", suggest = "booleans") boolean flag,
                @Arg("name") String name) {
            value = name + "=" + flag;
        }
    }

    // ---------------------------------------------------------------- AUD-CMD-04

    @Test
    void activationInstallAndShutdownRefreshOnlineCommandTrees() {
        SpyPlayer player = new SpyPlayer(server, "Viewer");
        server.addPlayer(player);
        BukkitCommandInstaller installer = installer();

        installer.install(List.of(new ActivationCommand()));
        int afterInstall = player.updates.get();
        assertThat(afterInstall).isGreaterThan(0);

        installer.uninstallAll();
        assertThat(player.updates.get()).isGreaterThan(afterInstall);
    }

    // ---------------------------------------------------------------- GAP-03 / GAP-RT-7

    @Test
    void installCanBeRetriedAfterAFailedValidation() {
        BukkitCommandInstaller installer = installer();
        assertThatThrownBy(() -> installer.install(List.of(new InvalidCommand())))
                .isInstanceOf(ZeroException.class);

        assertThat(installer.install(List.of(new ActivationCommand()))).isPositive();
        assertThat(server.getCommandMap().getCommand("activation")).isNotNull();
        installer.uninstallAll();
    }

    @Test
    void registrationAfterShutdownIsRejected() {
        BukkitCommandInstaller installer = installer();
        installer.uninstallAll();

        assertThatThrownBy(() -> installer.register(new ActivationCommand()))
                .isInstanceOf(ZeroException.class)
                .satisfies(
                        failure ->
                                assertThat(((ZeroException) failure).code())
                                        .isEqualTo(ErrorCode.LATE_COMMAND_REGISTRATION));
        assertThatThrownBy(() -> installer.install(List.of(new ActivationCommand())))
                .isInstanceOf(ZeroException.class)
                .satisfies(
                        failure ->
                                assertThat(((ZeroException) failure).code())
                                        .isEqualTo(ErrorCode.LATE_COMMAND_REGISTRATION));
    }

    // ---------------------------------------------------------------- AUD-E2E-10

    @Test
    void consolePlayerOnlyRouteReceivesTheZero1104Receipt() {
        BukkitCommandInstaller installer = installer();
        installer.install(List.of(new PlayerOnlyCommand()));
        ConsoleCommandSenderMock console = (ConsoleCommandSenderMock) server.getConsoleSender();

        boolean handled =
                server.getCommandMap()
                        .getCommand("playeronly")
                        .execute(console, "playeronly", new String[] {"shop"});

        assertThat(handled).isTrue();
        assertThat(PlayerOnlyCommand.INVOKED).hasValue(0);
        assertThat(
                        PlainTextComponentSerializer.plainText()
                                .serialize(console.nextComponentMessage()))
                .contains("ZERO-1104");
        installer.uninstallAll();
    }

    private static String lastMessage(PlayerMock player) {
        return PlainTextComponentSerializer.plainText().serialize(player.nextComponentMessage());
    }

    static final class SpyPlayer extends PlayerMock {

        private final AtomicInteger updates = new AtomicInteger();

        SpyPlayer(ServerMock server, String name) {
            super(server, name);
        }

        @Override
        public void updateCommands() {
            updates.incrementAndGet();
            super.updateCommands();
        }
    }

    private static final class DirectScheduler implements Scheduler {

        @Override
        public TaskHandle runLater(Ticks delay, Runnable action) {
            action.run();
            return new Handle();
        }

        @Override
        public TaskHandle runRepeating(Ticks delay, Ticks period, Consumer<TaskHandle> action) {
            return new Handle();
        }

        @Override
        public TaskHandle runAsync(Runnable action) {
            action.run();
            return new Handle();
        }

        @Override
        public TaskHandle runAsyncRepeating(
                Ticks delay, Ticks period, Consumer<TaskHandle> action) {
            return new Handle();
        }

        @Override
        public TaskHandle sync(Runnable action) {
            action.run();
            return new Handle();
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

    @Command(name = "dupprobe")
    public static final class DuplicateArgCommand {

        @Subcommand("pair <x>")
        public void pair(@Arg("x") String first, @Arg("x") String second) {}
    }

    @Command(name = "parserprobe")
    public static final class CustomParserCommand {

        static final AtomicInteger INVOKED = new AtomicInteger();

        @Subcommand("pay <amount>")
        public void pay(@Arg("amount") Token amount) {
            INVOKED.incrementAndGet();
        }
    }

    record Token(String value) {}

    @Command(name = "durprobe")
    public static final class DurationProbeCommand {

        static final AtomicInteger INVOKED = new AtomicInteger();

        @Subcommand("wait <delay>")
        public void wait(@Arg("delay") Duration delay) {
            INVOKED.incrementAndGet();
        }
    }

    @Command(name = "numprobe")
    public static final class NumberProbeCommand {

        static final AtomicInteger INVOKED = new AtomicInteger();

        @Subcommand("double <value>")
        public void value(@Arg("value") double value) {
            INVOKED.incrementAndGet();
        }
    }

    @Command(name = "completeprobe")
    public static final class CompletionProbeCommand {

        static final AtomicInteger ACCEPTED = new AtomicInteger();

        enum Shade {
            RED {
                @Override
                public String toString() {
                    return "crimson";
                }
            },
            BLUE
        }

        @Subcommand("shade <shade>")
        public void shade(@Arg("shade") Shade shade) {
            ACCEPTED.set(1);
        }

        @Subcommand("tell <targets...>")
        public void tell(
                CommandSender sender,
                @Arg(value = "targets", suggest = "players") String[] targets) {
            ACCEPTED.set(targets.length);
        }
    }

    @Command(name = "playeronly")
    public static final class PlayerOnlyCommand {

        static final AtomicInteger INVOKED = new AtomicInteger();

        @Subcommand("shop")
        public void shop(@Sender Player player) {
            INVOKED.incrementAndGet();
        }
    }

    @Command(name = "activation")
    public static final class ActivationCommand {

        @Subcommand("run")
        public void run() {}
    }

    @Command(name = "invalid")
    public static final class InvalidCommand {}
}
