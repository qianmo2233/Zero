package dev.akinova.zero.bukkit.item.internal.inventory;

import dev.akinova.zero.api.item.ScopedInventory;
import dev.akinova.zero.api.item.spi.InventoryStore;
import dev.akinova.zero.api.runtime.execution.Execution;
import dev.akinova.zero.api.runtime.execution.ExecutionService;
import dev.akinova.zero.api.runtime.scope.ZeroScope;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import dev.akinova.zero.kernel.runtime.spi.RuntimeBackend;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

/** One plugin's adapter. All player mutations are dispatched to the owning entity. */
public final class BukkitScopedInventories implements ScopedInventory.Backend, Listener {
    /** Supplied by the platform composition root to preserve execution ownership. */
    public interface Observer {
        <T> Execution<T> observe(CompletableFuture<T> future);
    }

    final JavaPlugin plugin;
    final RuntimeBackend runtime;
    final Observer observer;
    final InventoryLease lease;
    final Journal journal;
    private final ExecutionService execution;
    private final FileInventoryStore files;
    private final Consumer<ScopedInventory.RecoveryFailure> handler;
    private final Map<UUID, PlayerLane> lanes = new ConcurrentHashMap<>();
    private final Map<UUID, CompletableFuture<Void>> tails = new HashMap<>();
    private final Set<CompletableFuture<?>> pending = ConcurrentHashMap.newKeySet();
    private volatile boolean stopped;

    public BukkitScopedInventories(
            JavaPlugin plugin,
            RuntimeBackend runtime,
            ExecutionService execution,
            Observer observer,
            Path directory,
            Optional<InventoryStore> store,
            Consumer<ScopedInventory.RecoveryFailure> handler) {
        this.plugin = plugin;
        this.runtime = runtime;
        this.execution = execution;
        this.observer = observer;
        this.handler = handler;
        lease = new InventoryLease(plugin);
        files = store.isPresent() ? null : new FileInventoryStore(directory);
        journal = new Journal(store.orElse(files), lease.namespace());
        runtime.registerListener(this);
        try {
            for (Player online : plugin.getServer().getOnlinePlayers()) join(online);
        } catch (RuntimeException | Error failure) {
            close();
            throw failure;
        }
    }

    void requireGlobal() {
        if (!runtime.isGlobalThread())
            throw new ZeroException(
                    ErrorCode.LIFECYCLE_OFF_THREAD, "Open inventories on the global thread");
        ensureOpen();
    }

    void ensureOpen() {
        if (stopped)
            throw new ZeroException(ErrorCode.LIFECYCLE_CLOSED, "Scoped inventories closed");
    }

    @Override
    public ScopedInventory.Builder inventory(Player p) {
        ensureOpen();
        return new InventorySession.Request(this, p);
    }

    private PlayerLane lane(Player p) {
        ensureOpen();
        PlayerLane lane = lanes.computeIfAbsent(p.getUniqueId(), id -> new PlayerLane(this, p));
        if (lane.player != p)
            throw new ZeroException(ErrorCode.INVENTORY_CHANGED, "Different player login");
        return lane;
    }

    ScopedInventory open(Player player, ZeroScope scope, InventorySession.Request request) {
        if (!player.isOnline())
            throw new ZeroException(ErrorCode.INVENTORY_CHANGED, "Player offline");
        PlayerLane lane = lane(player);
        InventorySession session = new InventorySession(lane, request);
        session.bind(scope);
        lane.add(session);
        return session;
    }

    @Override
    public Execution<Boolean> retryInventoryRecovery(Player p) {
        requireGlobal();
        return observer.observe(lane(p).recover(false));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        join(event.getPlayer());
    }

    private void join(Player player) {
        PlayerLane previous = lanes.get(player.getUniqueId());
        if (previous != null && previous.player != player && lanes.remove(previous.id, previous))
            previous.shutdown();
        if (previous == null || previous.player != player || previous.current() == null)
            lane(player).recover(true);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        PlayerLane lane = lanes.get(player.getUniqueId());
        if (lane != null && lane.player == player && lanes.remove(lane.id, lane)) lane.quit();
    }

    private boolean switching(org.bukkit.entity.HumanEntity p) {
        var lane = lanes.get(p.getUniqueId());
        return lane != null && lane.player == p && lane.transitioning();
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void click(org.bukkit.event.inventory.InventoryClickEvent e) {
        if (switching(e.getWhoClicked())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void drag(org.bukkit.event.inventory.InventoryDragEvent e) {
        if (switching(e.getWhoClicked())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void drop(org.bukkit.event.player.PlayerDropItemEvent e) {
        if (switching(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void pickup(org.bukkit.event.entity.EntityPickupItemEvent e) {
        if (e.getEntity() instanceof Player p && switching(p)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void interact(org.bukkit.event.player.PlayerInteractEvent e) {
        if (switching(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void swap(org.bukkit.event.player.PlayerSwapHandItemsEvent e) {
        if (switching(e.getPlayer())) e.setCancelled(true);
    }

    // A reconnect must follow any final write queued by the previous login, including on Folia.
    <T> CompletableFuture<T> serial(UUID id, Supplier<CompletableFuture<T>> work) {
        CompletableFuture<Void> done = new CompletableFuture<>();
        CompletableFuture<Void> tail;
        synchronized (tails) {
            if (stopped) return CompletableFuture.failedFuture(new CancellationException());
            tail = tails.put(id, done);
        }
        if (tail == null) tail = CompletableFuture.completedFuture(null);
        var result = tail.thenCompose(ignored -> work.get());
        result.whenComplete(
                (_, error) -> {
                    synchronized (tails) {
                        tails.remove(id, done);
                    }
                    done.complete(null);
                });
        return result;
    }

    <T> CompletableFuture<T> io(Supplier<T> action) {
        return dispatch(null, action);
    }

    <T> CompletableFuture<T> dispatch(Player p, Supplier<T> action) {
        CompletableFuture<T> future = new CompletableFuture<>();
        pending.add(future);
        future.whenComplete((_, ex) -> pending.remove(future));
        Runnable run =
                () -> {
                    if (future.isDone()) return;
                    try {
                        ensureOpen();
                        future.complete(action.get());
                    } catch (Throwable ex) {
                        future.completeExceptionally(ex);
                    }
                };
        try {
            ensureOpen();
            if (p == null) execution.async().execute(run);
            else if (p.getScheduler().run(plugin, task -> run.run(), () -> future.cancel(false))
                    == null) future.cancel(false);
        } catch (RuntimeException ex) {
            future.completeExceptionally(ex);
        }
        return future;
    }

    boolean otherRunning(String token) {
        for (var registration : PlayerQuitEvent.getHandlerList().getRegisteredListeners()) {
            if (registration.getListener() instanceof BukkitScopedInventories other
                    && !other.stopped
                    && token.equals(other.lease.instance())) return true;
        }
        return false;
    }

    void report(UUID id, Throwable error) {
        if (!(error instanceof CancellationException))
            runtime.logger().log(Level.WARNING, "[Zero] Inventory for " + id, error);
    }

    void failRecovery(Player player, Throwable error) {
        Failure failure = new Failure(player, error);
        runtime.logger()
                .log(
                        Level.SEVERE,
                        "[Zero] Inventory recovery "
                                + failure.recoveryId()
                                + " for "
                                + player.getUniqueId(),
                        error);
        try {
            handler.accept(failure);
        } catch (Throwable callback) {
            failure.claimed = false;
            report(player.getUniqueId(), callback);
        } finally {
            failure.active = false;
        }
        if (!failure.claimed && player.isOnline())
            player.kick(
                    Component.text(
                            "Inventory recovery failed. Please contact an administrator. Ref: "
                                    + failure.recoveryId()));
    }

    private static final class Failure implements ScopedInventory.RecoveryFailure {
        private final Player player;
        private final Throwable cause;
        private final UUID id = UUID.randomUUID();
        private final Thread thread = Thread.currentThread();
        private boolean active = true, claimed;

        Failure(Player player, Throwable cause) {
            this.player = player;
            this.cause = cause;
        }

        public Player player() {
            return player;
        }

        public UUID recoveryId() {
            return id;
        }

        public Throwable cause() {
            return cause;
        }

        public void takeOver() {
            if (thread != Thread.currentThread() || !active)
                throw new IllegalStateException("Recovery callback ended");
            claimed = true;
        }
    }

    @Override
    public void close() {
        if (stopped) return;
        stopped = true;
        try {
            runtime.unregisterListener(this);
            for (PlayerLane lane : lanes.values()) {
                try {
                    lane.disable(execution.entity(lane.player).isCurrent());
                } catch (RuntimeException ex) {
                    report(lane.id, ex);
                    lane.shutdown();
                }
            }
            lanes.clear();
            for (var future : List.copyOf(pending)) future.cancel(false);
        } finally {
            if (files != null)
                try {
                    files.close();
                } catch (IOException ex) {
                    throw new UncheckedIOException(ex);
                }
        }
    }
}
