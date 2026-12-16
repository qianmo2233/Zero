package dev.akinova.zero.bukkit.ui.internal;

import static org.assertj.core.api.Assertions.assertThat;

import dev.akinova.zero.api.text.Messages;
import dev.akinova.zero.api.ui.Button;
import dev.akinova.zero.api.ui.Confirm;
import dev.akinova.zero.api.ui.Form;
import dev.akinova.zero.api.ui.Menu;
import dev.akinova.zero.api.ui.Notice;
import dev.akinova.zero.bukkit.item.internal.MessagesItemRenderer;
import dev.akinova.zero.bukkit.runtime.internal.BukkitRuntimeBackend;
import dev.akinova.zero.bukkit.runtime.internal.TaskScheduler;
import dev.akinova.zero.bukkit.text.internal.AdventureTextBackend;
import dev.akinova.zero.kernel.text.Text;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;
import org.mockbukkit.mockbukkit.simulate.entity.PlayerSimulation;

class BukkitUiBackendTest {

    private ServerMock server;
    private PluginMock plugin;
    private BukkitUiBackend backend;
    private RecordingPresenter presenter;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        plugin = MockBukkit.createMockPlugin("ZeroUiTest");
        BukkitRuntimeBackend runtime = new BukkitRuntimeBackend(plugin);
        TaskScheduler scheduler = new TaskScheduler(runtime);
        Logger logger = Logger.getLogger("ui-backend-test");
        Messages messages =
                new Messages(
                        "ui-test",
                        new AdventureTextBackend(logger),
                        Locale.US,
                        Path.of("build", "missing-messages"));
        presenter = new RecordingPresenter();
        backend =
                new BukkitUiBackend(
                        plugin,
                        runtime,
                        scheduler,
                        messages,
                        new MessagesItemRenderer(messages),
                        presenter);
    }

    @AfterEach
    void tearDown() {
        backend.shutdown();
        MockBukkit.unmock();
    }

    @Test
    void twoBackendsDispatchOneMenuClickOnce() {
        PlayerMock player = server.addPlayer("Zoe");
        AtomicInteger clicks = new AtomicInteger();
        Menu menu =
                Menu.builder(Text.plain("Shared"), 1)
                        .button(
                                0,
                                Button.of(
                                        dev.akinova.zero.api.item.Items.builder(Material.STONE)
                                                .build(),
                                        ignored -> clicks.incrementAndGet()))
                        .build();
        BukkitRuntimeBackend runtime = new BukkitRuntimeBackend(plugin);
        TaskScheduler scheduler = new TaskScheduler(runtime);
        Logger logger = Logger.getLogger("ui-backend-test");
        Messages messages =
                new Messages(
                        "ui-test",
                        new AdventureTextBackend(logger),
                        Locale.US,
                        Path.of("build", "missing-messages"));
        BukkitUiBackend second =
                new BukkitUiBackend(
                        plugin,
                        runtime,
                        scheduler,
                        messages,
                        new MessagesItemRenderer(messages),
                        new RecordingPresenter());
        try {
            backend.open(player, menu);
            player.simulateInventoryClick(0);
            assertThat(clicks).hasValue(1);
        } finally {
            second.shutdown();
        }
    }

    @Test
    void menusOpenDispatchAndClose() {
        PlayerMock player = server.addPlayer("Mia");
        java.util.concurrent.atomic.AtomicBoolean clicked =
                new java.util.concurrent.atomic.AtomicBoolean();
        Menu menu =
                Menu.builder(Text.plain("Menu"), 3)
                        .button(
                                4,
                                Button.of(
                                        dev.akinova.zero.api.item.Items.builder(Material.STONE)
                                                .build(),
                                        ignored -> clicked.set(true)))
                        .build();
        backend.open(player, menu);
        assertThat(player.getOpenInventory().getTopInventory().getSize()).isEqualTo(27);
        player.simulateInventoryClick(4);
        assertThat(clicked).isTrue();
        backend.close(player);
    }

    @Test
    void noticeUsesADialog() {
        PlayerMock player = server.addPlayer("Ada");
        backend.notice(player, Notice.plain("Hello"));
        assertThat(presenter.shown).hasSize(1);
    }

    @Test
    void confirmationUsesADialog() {
        PlayerMock player = server.addPlayer("Grace");
        backend.confirm(
                player,
                Confirm.builder(Text.plain("Sure?"), Text.plain("Continue?"))
                        .onConfirm(value -> {})
                        .onCancel(value -> {})
                        .build());
        assertThat(presenter.shown).hasSize(1);
    }

    @Test
    void refreshingButtonsKeepTheMenuOpenAndRenderInPlace() {
        PlayerMock player = server.addPlayer("Rae");
        AtomicBoolean clicked = new AtomicBoolean();
        dev.akinova.zero.api.item.ItemSpec filled =
                dev.akinova.zero.api.item.Items.builder(Material.EMERALD).build();
        Menu menu =
                Menu.builder(Text.plain("Refresh"), 1)
                        .button(
                                0,
                                Button.refresh(
                                        dev.akinova.zero.api.item.Items.builder(Material.STONE)
                                                .build(),
                                        viewer -> {
                                            clicked.set(true);
                                            backend.update(
                                                    viewer,
                                                    Menu.builder(Text.plain("Refresh"), 1)
                                                            .button(1, Button.of(filled, p -> {}))
                                                            .build());
                                        }))
                        .build();
        backend.open(player, menu);
        player.simulateInventoryClick(0);

        assertThat(clicked).isTrue();
        assertThat(backend.isOpen(player)).isTrue();
        assertThat(backend.current(player).orElseThrow().button(1)).isPresent();
    }

    @Test
    void sessionsCanBeInspectedAndClosed() {
        PlayerMock player = server.addPlayer("Ivy");
        assertThat(backend.isOpen(player)).isFalse();
        assertThat(backend.current(player)).isEmpty();

        backend.open(player, Menu.builder(Text.plain("Menu"), 1).build());
        assertThat(backend.isOpen(player)).isTrue();
        assertThat(backend.current(player)).isPresent();

        backend.close(player);
        assertThat(backend.isOpen(player)).isFalse();
        assertThat(backend.current(player)).isEmpty();
    }

    @Test
    void formCancelRunsTheConfiguredAction() {
        PlayerMock player = server.addPlayer("Nina");
        AtomicBoolean cancelled = new AtomicBoolean();
        backend.form(
                player,
                Form.builder(Text.plain("Cancel"))
                        .text("name", Text.plain("Name"), false)
                        .onCancel(viewer -> cancelled.set(true))
                        .onSubmit(values -> {})
                        .build());

        presenter.shown.get(0).onCancel().run();
        assertThat(cancelled).isTrue();
    }

    @Test
    void formUsesADialog() {
        PlayerMock player = server.addPlayer("Linus");
        backend.form(
                player,
                Form.builder(Text.plain("Tell me"))
                        .text("name", Text.plain("Name"), true)
                        .onSubmit(values -> {})
                        .build());
        assertThat(presenter.shown).hasSize(1);
    }

    @Test
    void typedFormFieldsReachTheDialogModel() {
        PlayerMock player = server.addPlayer("Linus");
        backend.form(
                player,
                Form.builder(Text.plain("Configure"))
                        .toggle("enabled", Text.plain("Enabled"), true)
                        .number("amount", Text.plain("Amount"), 1, 64, 1, 8)
                        .choice(
                                "mode",
                                Text.plain("Mode"),
                                List.of(
                                        new Form.Option("buy", Text.plain("Buy")),
                                        new Form.Option("sell", Text.plain("Sell"))),
                                "buy")
                        .onSubmit(values -> {})
                        .build());

        List<UiDialog.Field> fields = presenter.shown.get(0).fields();
        assertThat(fields).hasSize(3);
        assertThat(fields.get(0).source()).isInstanceOf(Form.ToggleField.class);
        assertThat(fields.get(1).source()).isInstanceOf(Form.NumberField.class);
        assertThat(fields.get(2).source()).isInstanceOf(Form.ChoiceField.class);
        assertThat(fields.get(2).options()).hasSize(2);
        assertThat(fields.get(2).options().get(0).id()).isEqualTo("buy");
    }

    @Test
    void clicksCarryTheirKind() {
        PlayerMock player = server.addPlayer("Nora");
        java.util.concurrent.atomic.AtomicReference<dev.akinova.zero.api.ui.ClickKind> seen =
                new java.util.concurrent.atomic.AtomicReference<>();
        Menu menu =
                Menu.builder(Text.plain("Kinds"), 1)
                        .button(
                                0,
                                Button.of(
                                        dev.akinova.zero.api.item.Items.builder(Material.STONE)
                                                .build(),
                                        (viewer, kind) -> seen.set(kind)))
                        .build();
        backend.open(player, menu);

        new PlayerSimulation(player)
                .simulateInventoryClick(player.getOpenInventory(), ClickType.RIGHT, 0);

        assertThat(seen).hasValue(dev.akinova.zero.api.ui.ClickKind.RIGHT);
    }

    @Test
    void menuCloseActionRunsOnceAndOnlyForARealClose() {
        PlayerMock player = server.addPlayer("Pia");
        AtomicInteger closed = new AtomicInteger();
        Menu menu =
                Menu.builder(Text.plain("Close"), 1)
                        .button(
                                0,
                                Button.of(
                                        dev.akinova.zero.api.item.Items.builder(Material.STONE)
                                                .build(),
                                        ignored -> {}))
                        .onClose(viewer -> closed.incrementAndGet())
                        .build();

        backend.open(player, menu);
        backend.update(player, menu);
        assertThat(closed).hasValue(0);

        player.closeInventory();
        assertThat(closed).hasValue(1);

        backend.close(player);
        backend.close(player);
        assertThat(closed).hasValue(1);
    }

    @Test
    void updateRendersInPlace() {
        PlayerMock player = server.addPlayer("Owen");
        Menu first =
                Menu.builder(Text.plain("First"), 1)
                        .button(
                                0,
                                Button.of(
                                        dev.akinova.zero.api.item.Items.builder(Material.STONE)
                                                .build(),
                                        ignored -> {}))
                        .build();
        Menu second =
                Menu.builder(Text.plain("Second"), 1)
                        .button(
                                0,
                                Button.of(
                                        dev.akinova.zero.api.item.Items.builder(Material.DIAMOND)
                                                .build(),
                                        ignored -> {}))
                        .build();
        backend.open(player, first);

        backend.update(player, second);

        assertThat(player.getOpenInventory().getTopInventory().getItem(0).getType())
                .isEqualTo(Material.DIAMOND);
    }

    // AUD-UI-01 (P1): drag events over a Zero menu view are cancelled like clicks.
    @Test
    void inventoryDragsAreCancelledWhileAMenuIsOpen() {
        PlayerMock player = server.addPlayer("Dana");
        Menu menu =
                Menu.builder(Text.plain("Drag"), 2)
                        .button(
                                0,
                                Button.of(
                                        dev.akinova.zero.api.item.Items.builder(Material.STONE)
                                                .build(),
                                        ignored -> {}))
                        .build();
        backend.open(player, menu);
        InventoryView view = player.getOpenInventory();

        InventoryDragEvent drag =
                new InventoryDragEvent(
                        view,
                        null,
                        new ItemStack(Material.STONE),
                        false,
                        Map.of(
                                0, new ItemStack(Material.STONE),
                                1, new ItemStack(Material.STONE)));
        server.getPluginManager().callEvent(drag);

        assertThat(drag.isCancelled()).isTrue();
    }

    // AUD-UI-01: drags in the player's own inventory are blocked too while a menu is open, and
    // drags with no Zero menu view stay untouched.
    @Test
    void dragsOutsideAZeroMenuAreNotCancelled() {
        PlayerMock player = server.addPlayer("Drew");
        InventoryDragEvent drag =
                new InventoryDragEvent(
                        player.getOpenInventory(),
                        null,
                        new ItemStack(Material.STONE),
                        false,
                        Map.of(0, new ItemStack(Material.STONE)));

        server.getPluginManager().callEvent(drag);

        assertThat(drag.isCancelled()).isFalse();
    }

    // AUD-UI-02: shutdown closes the inventory and runs each menu's close action exactly once.
    @Test
    void shutdownClosesMenusAndRunsTheCloseAction() {
        PlayerMock player = server.addPlayer("Sia");
        AtomicInteger closes = new AtomicInteger();
        Menu menu =
                Menu.builder(Text.plain("Shutdown"), 1)
                        .button(
                                0,
                                Button.of(
                                        dev.akinova.zero.api.item.Items.builder(Material.STONE)
                                                .build(),
                                        ignored -> {}))
                        .onClose(viewer -> closes.incrementAndGet())
                        .build();
        backend.open(player, menu);
        InventoryHolder holder = player.getOpenInventory().getTopInventory().getHolder();
        org.bukkit.inventory.Inventory menuInventory = player.getOpenInventory().getTopInventory();

        backend.shutdown();

        assertThat(closes).hasValue(1);
        assertThat(holder).isNotNull();
        assertThat(player.getOpenInventory().getTopInventory()).isNotSameAs(menuInventory);
        assertThat(backend.isOpen(player)).isFalse();
        assertThat(backend.current(player)).isEmpty();
        // Idempotent: a second shutdown neither throws nor fires the close action again.
        backend.shutdown();
        assertThat(closes).hasValue(1);
    }

    // AUD-E2E-05: a facade that survives shutdown cannot open unmanaged sessions any more.
    @Test
    void closedBackendRejectsNewInteractions() {
        PlayerMock player = server.addPlayer("Cleo");
        backend.shutdown();
        Menu menu = Menu.builder(Text.plain("Late"), 1).build();

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> backend.open(player, menu))
                .isInstanceOf(dev.akinova.zero.kernel.runtime.ZeroException.class)
                .hasMessageContaining("ZERO-5002");
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> backend.notice(player, Notice.plain("late")))
                .isInstanceOf(dev.akinova.zero.kernel.runtime.ZeroException.class);
        assertThat(backend.isOpen(player)).isFalse();
        // Closing an already closed backend stays a safe no-op.
        backend.close(player);
    }

    // AUD-UI-03: a size-changing update replaces the session, so the old close action runs.
    @Test
    void sizeChangingUpdateRunsTheOldCloseActionOnce() {
        PlayerMock player = server.addPlayer("Nia");
        AtomicInteger oldCloses = new AtomicInteger();
        AtomicInteger newCloses = new AtomicInteger();
        Menu oneRow =
                Menu.builder(Text.plain("One"), 1)
                        .onClose(viewer -> oldCloses.incrementAndGet())
                        .build();
        Menu twoRows =
                Menu.builder(Text.plain("Two"), 2)
                        .onClose(viewer -> newCloses.incrementAndGet())
                        .build();
        backend.open(player, oneRow);

        backend.update(player, twoRows);

        assertThat(oldCloses).hasValue(1);
        assertThat(newCloses).hasValue(0);
        assertThat(player.getOpenInventory().getTopInventory().getSize()).isEqualTo(18);
        backend.close(player);
        assertThat(newCloses).hasValue(1);
    }

    // AUD-UI-08: a vetoed InventoryOpenEvent must not leave a phantom session behind.
    @Test
    void cancelledInventoryOpenDoesNotRecordASession() {
        PlayerMock player = server.addPlayer("Vito");
        Listener veto =
                new Listener() {
                    @EventHandler
                    public void onOpen(InventoryOpenEvent event) {
                        event.setCancelled(true);
                    }
                };
        server.getPluginManager().registerEvents(veto, plugin);

        backend.open(player, Menu.builder(Text.plain("Vetoed"), 1).build());

        assertThat(backend.isOpen(player)).isFalse();
        assertThat(backend.current(player)).isEmpty();
    }

    private static final class RecordingPresenter implements DialogPresenter {

        private final List<UiDialog> shown = new ArrayList<>();

        @Override
        public void show(Player player, UiDialog dialog) {
            shown.add(dialog);
        }

        @Override
        public void close(Player player) {}
    }
}
