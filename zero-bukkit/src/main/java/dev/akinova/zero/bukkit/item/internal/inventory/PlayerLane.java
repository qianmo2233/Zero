package dev.akinova.zero.bukkit.item.internal.inventory;

import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;

/** One login. Only player-thread steps of a transition can read or publish a layer stack. */
final class PlayerLane {
    final UUID id;
    final Player player;
    final BukkitScopedInventories service;
    private final Set<InventorySession> sessions = ConcurrentHashMap.newKeySet();
    private volatile Layers stack = Layers.empty();
    private volatile boolean offline;
    private boolean blocked;
    private volatile boolean transitioning;

    boolean transitioning() {
        return transitioning;
    }

    private String liveReceipt;

    PlayerLane(BukkitScopedInventories service, Player player) {
        this.service = service;
        this.player = player;
        id = player.getUniqueId();
    }

    UUID current() {
        return stack.current();
    }

    void detach(InventorySession session) {
        sessions.remove(session);
    }

    static ZeroException conflict(String message) {
        return new ZeroException(ErrorCode.INVENTORY_CONFLICT, message);
    }

    private static ZeroException changed(String message) {
        return new ZeroException(ErrorCode.INVENTORY_CHANGED, message);
    }

    private static ZeroException unsafe(String message) {
        return new ZeroException(ErrorCode.INVENTORY_RECOVERY, message);
    }

    private static Throwable reason(Throwable e) {
        while (e instanceof CompletionException && e.getCause() != null) e = e.getCause();
        return e;
    }

    void add(InventorySession session) {
        sessions.add(session);
        if (offline) {
            session.end(new CancellationException());
            return;
        }
        start(new Change(session, true, false))
                .whenComplete(
                        (_, error) -> {
                            if (error != null) {
                                Throwable why = reason(error);
                                session.end(
                                        why instanceof CancellationException && !offline
                                                ? null
                                                : why);
                            } else session.activated();
                        });
    }

    void remove(InventorySession session) {
        start(new Change(session, false, false))
                .whenComplete((_, error) -> session.end(error == null ? null : reason(error)));
    }

    CompletableFuture<Boolean> recover(boolean automatic) {
        if (automatic) transitioning = true;
        return start(new Change(null, false, automatic));
    }

    private CompletableFuture<Boolean> start(Change change) {
        return service.serial(id, change::execute);
    }

    private void checkLogin() {
        service.ensureOpen();
        if (offline || !player.isOnline()) throw new CancellationException("Player offline");
    }

    private <T> CompletableFuture<T> onPlayer(Supplier<T> step) {
        if (offline)
            return CompletableFuture.failedFuture(new CancellationException("Player disconnected"));
        return service.dispatch(
                player,
                () -> {
                    checkLogin();
                    return step.get();
                });
    }

    private static boolean empty(ItemStack item) {
        return item == null || item.isEmpty();
    }

    private void checkView() {
        InventoryType type = player.getOpenInventory().getType();
        if (!empty(player.getItemOnCursor())
                || type != InventoryType.CRAFTING
                        && type != InventoryType.CREATIVE
                        && type != InventoryType.PLAYER)
            throw changed("Finish the container interaction before switching");
        if (player.getOpenInventory().getTopInventory()
                instanceof org.bukkit.inventory.CraftingInventory crafting) {
            for (ItemStack item : crafting.getMatrix())
                if (!empty(item)) throw changed("Crafting grid is occupied");
        }
    }

    private final class Change {
        private final InventorySession session;
        private final boolean open;
        private final boolean automatic;
        private InventoryLease.Ticket ticket;
        private boolean restoring;
        private boolean damaged;

        Change(InventorySession session, boolean open, boolean automatic) {
            this.session = session;
            this.open = open;
            this.automatic = automatic;
        }

        private boolean recovery() {
            return session == null;
        }

        private void checkOpening() {
            if (open && session.closing())
                throw new CancellationException("Closed before activation");
        }

        private boolean begin() {
            checkOpening();
            if (recovery()) {
                if (stack.active()) throw conflict("Cannot recover a live inventory");
                if (!service.lease.marked(player) && !blocked) return false;
            } else {
                if (blocked) throw unsafe("Awaiting inventory recovery");
                if (!open && stack.layers().stream().noneMatch(l -> l.id().equals(session.id)))
                    return false;
                if (open
                        && session.key != null
                        && stack.layers().stream().anyMatch(l -> session.key.equals(l.key())))
                    throw conflict("Persistent inventory already open");
            }
            ticket = service.lease.claim(player, recovery(), service::otherRunning);
            if (recovery()) transitioning = true;
            if (!recovery()
                    && (ticket.active() != stack.active()
                            || stack.active() && !ticket.receipt().equals(liveReceipt)))
                throw unsafe("Inventory is still awaiting recovery");
            if (!empty(player.getItemOnCursor())) throw changed("Cursor is occupied");
            var type = player.getOpenInventory().getType();
            if (type != InventoryType.CRAFTING
                    && type != InventoryType.PLAYER
                    && type != InventoryType.CREATIVE) player.closeInventory();
            return true;
        }

        CompletableFuture<Boolean> execute() {
            return onPlayer(this::begin)
                    .thenCompose(this::load)
                    .exceptionallyCompose(this::failed)
                    .whenComplete((ignored, error) -> transitioning = false);
        }

        private CompletableFuture<Boolean> load(boolean proceed) {
            if (!proceed) return CompletableFuture.completedFuture(false);
            return service.io(() -> service.journal.read(id, ticket))
                    .thenCompose(row -> onPlayer(() -> prepare(row)))
                    .thenCompose(this::commit);
        }

        private CompletableFuture<Boolean> commit(Plan plan) {
            if (plan == null) return CompletableFuture.completedFuture(false);
            return service.io(
                            () -> {
                                if (offline) throw new CancellationException();
                                checkOpening();
                                service.journal.commit(id, plan.revision, plan.before, plan.after);
                                return plan;
                            })
                    .thenCompose(saved -> onPlayer(() -> apply(saved)));
        }

        private CompletableFuture<Boolean> failed(Throwable failure) {
            Throwable cause = reason(failure);
            if (offline) return CompletableFuture.failedFuture(cause);
            return onPlayer(
                    () -> {
                        handle(cause);
                        if (automatic
                                && cause instanceof ZeroException z
                                && z.code() == ErrorCode.INVENTORY_OCCUPIED) return false;
                        throw new CompletionException(cause);
                    });
        }

        private void checkOwnership() {
            checkLogin();
            if (!service.lease.matches(player, ticket)) throw unsafe("Inventory ownership changed");
            checkOpening();
            checkView();
        }

        private Plan prepare(Journal.Version row) {
            checkOwnership();
            var previous = row.state();
            if (ticket.active() != (previous.root() != null))
                throw unsafe("Unexpected inventory state");
            if (recovery() && !ticket.active() && ticket.exit() != null) {
                var clean = new Journal.State(UUID.randomUUID().toString(), null, previous.named());
                return new Plan(row.revision(), previous, clean, Layers.empty(), null, null);
            }
            if (recovery() && !ticket.active()) {
                service.lease.releaseReservation(player, ticket);
                blocked = false;
                return null;
            }
            restoring = recovery();
            boolean chest =
                    restoring
                            ? previous.root().ender() != null
                            : stack.chest() || open && session.chest;
            boolean xp =
                    restoring
                            ? previous.root().xp() != null
                            : stack.experience() || open && session.xp;
            Snapshot initial = open ? session.initial(player, previous) : null;
            checkOwnership();
            transitioning = true;
            Snapshot live = Snapshot.capture(player, chest, xp);
            Layers old = stack.sample(live);
            Layers next;
            Snapshot target;
            if (restoring) {
                next = Layers.empty();
                target = previous.root();
            } else if (open) {
                next = old.push(new Layers.Layer(session.id, session.key, initial), live);
                target = live.overlay(initial);
            } else {
                next = old.remove(session.id);
                target = next.visible(old.root());
            }
            Journal.State before = previous.saved(old);
            Journal.State after =
                    new Journal.State(
                            UUID.randomUUID().toString(), next.root(), next.save(before.named()));
            return new Plan(row.revision(), before, after, next, live, target);
        }

        private boolean apply(Plan plan) {
            checkOwnership();
            if (plan.live == null) {
                service.lease.applied(player, ticket, plan.after.receipt(), false);
                blocked = false;
                return true;
            }
            Snapshot live = plan.live;
            if (!live.equals(Snapshot.capture(player, live.ender() != null, live.xp() != null)))
                throw changed("Player inventory changed during save");
            try {
                plan.target.apply(player, live);
                checkLogin();
                service.lease.applied(player, ticket, plan.after.receipt(), plan.next.active());
            } catch (Throwable failure) {
                damaged = true;
                try {
                    if (!offline && service.lease.matches(player, ticket)) {
                        live.apply(player, null);
                        damaged = false;
                    }
                } catch (Throwable rollback) {
                    failure.addSuppressed(rollback);
                }
                throw failure;
            }
            liveReceipt = plan.after.receipt();
            stack = plan.next;
            blocked = false;
            return true;
        }

        private void handle(Throwable cause) {
            if (cause instanceof ZeroException ex && ex.code() == ErrorCode.INVENTORY_OCCUPIED) {
                if (!automatic) service.report(id, cause);
                return;
            }
            boolean risk =
                    damaged
                            || restoring
                            || (!open && !recovery() && stack.active())
                            || ticket != null
                                    && (ticket.active() || ticket.exit() != null)
                                    && recovery()
                            || cause instanceof ZeroException z
                                    && z.code() == ErrorCode.INVENTORY_RECOVERY
                                    && (ticket == null || ticket.active());
            if (risk) {
                if (blocked && !recovery()) return;
                blocked = true;
                stack = Layers.empty();
                for (var s : List.copyOf(sessions)) s.end(cause);
                service.failRecovery(player, cause);
            } else {
                if (ticket != null) service.lease.releaseReservation(player, ticket);
                service.report(id, cause);
            }
        }
    }

    private record Plan(
            long revision,
            Journal.State before,
            Journal.State after,
            Layers next,
            Snapshot live,
            Snapshot target) {}

    void quit() {
        offline = true;
        try {
            Layers old = stack;
            if (old.active()) {
                String token = liveReceipt;
                Layers captured =
                        old.sample(Snapshot.capture(player, old.chest(), old.experience()));
                // A shutdown may cancel the worker after this event but before the CAS.
                // Retain only the named layers with the player until the next confirmed restore.
                if (old.layers().stream().anyMatch(layer -> layer.key() != null)) {
                    try {
                        service.lease.checkpoint(player, token, Journal.handoff(token, captured));
                    } catch (java.io.IOException failure) {
                        service.report(id, failure);
                    }
                }
                service.serial(
                                id,
                                () ->
                                        service.io(
                                                () -> {
                                                    Journal.Version row =
                                                            service.journal.read(id, token);
                                                    Journal.State saved =
                                                            row.state().saved(captured);
                                                    service.journal.commit(
                                                            id, row.revision(), row.state(), saved);
                                                    return true;
                                                }))
                        .whenComplete(
                                (_, error) -> {
                                    if (error != null) service.report(id, reason(error));
                                });
            }
        } catch (RuntimeException ex) {
            service.report(id, ex);
        } finally {
            shutdown();
        }
    }

    void disable(boolean ownsPlayer) {
        try {
            if (!ownsPlayer || offline || !player.isOnline() || blocked) return;
            if (!stack.active()) {
                if (service.lease.marked(player)) service.lease.releaseOwnReservation(player);
                return;
            }
            checkView();
            var ticket = service.lease.claim(player, false, service::otherRunning);
            if (!ticket.active() || !ticket.receipt().equals(liveReceipt))
                throw unsafe("Exit ownership mismatch");
            Snapshot live = Snapshot.capture(player, stack.chest(), stack.experience());
            byte[] exit = Journal.handoff(liveReceipt, stack.sample(live));
            stack.root().apply(player, live);
            service.lease.handoff(player, liveReceipt, exit);
        } catch (java.io.IOException | RuntimeException failure) {
            service.failRecovery(player, failure);
        } finally {
            shutdown();
        }
    }

    void shutdown() {
        offline = true;
        stack = Layers.empty();
        for (var s : List.copyOf(sessions))
            s.end(new CancellationException("Inventory ended with login"));
    }
}
