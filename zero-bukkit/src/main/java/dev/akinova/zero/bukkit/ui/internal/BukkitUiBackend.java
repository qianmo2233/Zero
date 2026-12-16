package dev.akinova.zero.bukkit.ui.internal;

import dev.akinova.zero.api.item.spi.ItemRenderer;
import dev.akinova.zero.api.runtime.Scheduler;
import dev.akinova.zero.api.text.Messages;
import dev.akinova.zero.api.ui.Button;
import dev.akinova.zero.api.ui.ClickKind;
import dev.akinova.zero.api.ui.Confirm;
import dev.akinova.zero.api.ui.Form;
import dev.akinova.zero.api.ui.Menu;
import dev.akinova.zero.api.ui.Notice;
import dev.akinova.zero.api.ui.spi.UiBackend;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import dev.akinova.zero.kernel.runtime.spi.RuntimeBackend;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.InventoryView;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Bukkit backend for the UI slice: chest menus for {@link Menu}, backend-neutral dialogs for {@link
 * Notice}, {@link Confirm} and {@link Form}, and one listener registered through the runtime port.
 * The dialog rendering is supplied by a {@link DialogPresenter}.
 *
 * <p>Safety guarantees: clicks and drags inside a Zero menu inventory are cancelled; a menu session
 * whose {@code InventoryOpenEvent} was vetoed is not recorded; {@link #shutdown()} closes open
 * inventories and runs each menu's close action before the listener is unregistered; and every
 * mutating call is rejected with {@code ZERO-5002} once the backend is closed.
 */
public final class BukkitUiBackend implements UiBackend, Listener {

    private static final String PREFIX = "[Zero] ";

    private final JavaPlugin plugin;
    private final RuntimeBackend backend;
    private final Scheduler scheduler;
    private final Messages messages;
    private final ItemRenderer itemRenderer;
    private final DialogPresenter dialogs;
    private final Map<UUID, MenuHolder> menus = new ConcurrentHashMap<>();
    private volatile boolean running = true;

    public BukkitUiBackend(
            JavaPlugin plugin,
            RuntimeBackend backend,
            Scheduler scheduler,
            Messages messages,
            ItemRenderer itemRenderer,
            DialogPresenter dialogs) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.backend = Objects.requireNonNull(backend, "backend");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.messages = Objects.requireNonNull(messages, "messages");
        this.itemRenderer = Objects.requireNonNull(itemRenderer, "itemRenderer");
        this.dialogs = Objects.requireNonNull(dialogs, "dialogs");
        backend.registerListener(this);
    }

    @Override
    public void open(Player player, Menu menu) {
        requireRunning("open");
        openInternal(player, menu, true);
    }

    private void openInternal(Player player, Menu menu, boolean notifyOld) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(menu, "menu");
        closeSession(player, notifyOld);
        MenuHolder holder = new MenuHolder(this, menu);
        Inventory inventory =
                Bukkit.createInventory(holder, menu.size(), messages.render(player, menu.title()));
        holder.inventory(inventory);
        for (int slot = 0; slot < menu.size(); slot++) {
            final int target = slot;
            menu.button(slot)
                    .ifPresent(
                            button ->
                                    inventory.setItem(
                                            target, itemRenderer.render(button.icon(), player)));
        }
        InventoryView view = player.openInventory(inventory);
        if (view == null
                || view.getTopInventory() == null
                || view.getTopInventory().getHolder() != holder) {
            // Another plugin or the server vetoed the InventoryOpenEvent; recording the session
            // would make isOpen/current lie and update() write to a detached inventory (AUD-UI-08).
            return;
        }
        menus.put(player.getUniqueId(), holder);
    }

    @Override
    public void update(Player player, Menu menu) {
        requireRunning("update");
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(menu, "menu");
        MenuHolder holder = menus.get(player.getUniqueId());
        if (holder == null || holder.menu().size() != menu.size()) {
            // A size change replaces the session, so the old menu's close action runs like open().
            openInternal(player, menu, holder != null);
            return;
        }
        holder.menu(menu);
        Inventory inventory = holder.getInventory();
        for (int slot = 0; slot < menu.size(); slot++) {
            Button button = menu.button(slot).orElse(null);
            if (button == null) {
                inventory.clear(slot);
            } else {
                inventory.setItem(slot, itemRenderer.render(button.icon(), player));
            }
        }
    }

    @Override
    public void close(Player player) {
        closeSession(player, true);
    }

    @Override
    public boolean isOpen(Player player) {
        Objects.requireNonNull(player, "player");
        return menus.containsKey(player.getUniqueId());
    }

    @Override
    public java.util.Optional<Menu> current(Player player) {
        Objects.requireNonNull(player, "player");
        MenuHolder holder = menus.get(player.getUniqueId());
        return holder == null ? java.util.Optional.empty() : java.util.Optional.of(holder.menu());
    }

    private void closeSession(Player player, boolean notifyClose) {
        Objects.requireNonNull(player, "player");
        MenuHolder holder = menus.remove(player.getUniqueId());
        if (holder != null && player.getOpenInventory() != null) {
            Inventory open = player.getOpenInventory().getTopInventory();
            if (open != null && open.getHolder() == holder) {
                player.closeInventory();
            }
        }
        dialogs.close(player);
        if (holder != null && notifyClose) {
            holder.notifyClose(player);
        }
    }

    @Override
    public void notice(Player player, Notice notice) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(notice, "notice");
        requireRunning("notice");
        dialogs.show(
                player, UiDialog.notice(Component.empty(), messages.render(player, notice.text())));
    }

    @Override
    public void confirm(Player player, Confirm confirm) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(confirm, "confirm");
        requireRunning("confirm");
        dialogs.show(
                player,
                UiDialog.confirm(
                        messages.render(player, confirm.title()),
                        messages.render(player, confirm.body()),
                        messages.render(player, confirm.confirmLabel()),
                        messages.render(player, confirm.cancelLabel()),
                        () -> {
                            if (!running) {
                                return;
                            }
                            runSafely(() -> confirm.onConfirm().accept(player), "confirmation");
                        },
                        () -> {
                            if (!running) {
                                return;
                            }
                            runSafely(() -> confirm.onCancel().accept(player), "cancellation");
                        }));
    }

    @Override
    public void form(Player player, Form form) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(form, "form");
        requireRunning("form");
        List<UiDialog.Field> fields = new ArrayList<>(form.fields().size());
        for (Form.Field field : form.fields()) {
            List<UiDialog.Option> options = List.of();
            if (field instanceof Form.ChoiceField choice) {
                List<UiDialog.Option> rendered = new ArrayList<>(choice.options().size());
                for (Form.Option option : choice.options()) {
                    rendered.add(
                            new UiDialog.Option(
                                    option.id(), messages.render(player, option.label())));
                }
                options = rendered;
            }
            fields.add(new UiDialog.Field(field, messages.render(player, field.label()), options));
        }
        dialogs.show(
                player,
                UiDialog.form(
                        messages.render(player, form.title()),
                        fields,
                        answers -> {
                            if (!running) {
                                return;
                            }
                            runSafely(() -> form.onSubmit().accept(answers), "form");
                        },
                        () -> {
                            if (!running) {
                                return;
                            }
                            runSafely(() -> form.onCancel().accept(player), "form cancellation");
                        },
                        () -> form(player, form)));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof MenuHolder holder)
                || holder.owner() != this) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)
                || event.getClickedInventory() == null
                || !event.getClickedInventory().equals(event.getInventory())) {
            return;
        }
        ClickKind kind = clickKind(event.getClick());
        holder.menu()
                .button(event.getSlot())
                .ifPresent(
                        button -> {
                            if (button.keepsOpen()) {
                                runSafely(() -> button.click(player, kind), "menu action");
                                if (player.getOpenInventory().getTopInventory().getHolder()
                                        == holder) {
                                    player.updateInventory();
                                }
                                return;
                            }
                            player.closeInventory();
                            runSafely(() -> button.click(player, kind), "menu action");
                        });
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        if (event.getInventory().getHolder() instanceof MenuHolder holder
                && holder.owner() == this
                && event.getPlayer() instanceof Player player
                && menus.remove(player.getUniqueId(), holder)) {
            holder.notifyClose(player);
        }
    }

    /**
     * Blocks drag interactions while a Zero menu view is open. Clicks are already cancelled;
     * without this handler a player could drag items into the menu inventory or pick up rendered
     * button icons (AUD-UI-01). The event is cancelled for the whole view, including drags that
     * target the player's own inventory, which keeps drag and click behaviour consistent.
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onInventoryDrag(InventoryDragEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (top == null
                || !(top.getHolder() instanceof MenuHolder holder)
                || holder.owner() != this) {
            return;
        }
        event.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        MenuHolder holder = menus.remove(event.getPlayer().getUniqueId());
        if (holder != null) {
            holder.notifyClose(event.getPlayer());
        }
        dialogs.close(event.getPlayer());
    }

    /**
     * Closes open menu inventories, runs their close actions exactly once, then unregisters the
     * listener. Idempotent; called by the composition root during shutdown.
     */
    public void shutdown() {
        if (!running) {
            return;
        }
        running = false;
        for (Map.Entry<UUID, MenuHolder> entry : List.copyOf(menus.entrySet())) {
            MenuHolder holder = entry.getValue();
            if (!menus.remove(entry.getKey(), holder)) {
                continue;
            }
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player == null) {
                continue;
            }
            InventoryView open = player.getOpenInventory();
            if (open != null
                    && open.getTopInventory() != null
                    && open.getTopInventory().getHolder() == holder) {
                player.closeInventory();
            }
            holder.notifyClose(player);
            dialogs.close(player);
        }
        backend.unregisterListener(this);
    }

    private void requireRunning(String operation) {
        if (!running) {
            throw new ZeroException(
                    ErrorCode.LIFECYCLE_CLOSED,
                    "cannot " + operation + ": the UI backend is closed");
        }
    }

    private static ClickKind clickKind(ClickType type) {
        return switch (type) {
            case LEFT -> ClickKind.LEFT;
            case RIGHT -> ClickKind.RIGHT;
            case SHIFT_LEFT -> ClickKind.SHIFT_LEFT;
            case SHIFT_RIGHT -> ClickKind.SHIFT_RIGHT;
            case MIDDLE -> ClickKind.MIDDLE;
            case DOUBLE_CLICK -> ClickKind.DOUBLE_CLICK;
            default -> ClickKind.OTHER;
        };
    }

    private void runSafely(Runnable action, String description) {
        try {
            action.run();
        } catch (RuntimeException failure) {
            plugin.getLogger()
                    .log(Level.WARNING, PREFIX + "UI " + description + " failed", failure);
        }
    }

    private static final class MenuHolder implements InventoryHolder {

        private final BukkitUiBackend owner;
        private Menu menu;
        private Inventory inventory;
        private boolean closeNotified;

        private MenuHolder(BukkitUiBackend owner, Menu menu) {
            this.owner = owner;
            this.menu = menu;
        }

        private BukkitUiBackend owner() {
            return owner;
        }

        private Menu menu() {
            return menu;
        }

        private void menu(Menu menu) {
            this.menu = menu;
        }

        private void inventory(Inventory inventory) {
            this.inventory = inventory;
        }

        private void notifyClose(Player player) {
            if (closeNotified) {
                return;
            }
            closeNotified = true;
            menu.onClose()
                    .ifPresent(
                            action -> owner.runSafely(() -> action.accept(player), "menu close"));
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
}
