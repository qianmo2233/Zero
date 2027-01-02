package dev.akinova.zero.bukkit.item.internal.inventory;

import dev.akinova.zero.api.item.ScopedInventory;
import dev.akinova.zero.api.runtime.execution.Execution;
import dev.akinova.zero.api.runtime.scope.ZeroScope;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.bukkit.entity.Player;

final class InventorySession implements ScopedInventory {
    private final CompletableFuture<ScopedInventory> ready = new CompletableFuture<>();
    private final CompletableFuture<ScopedInventory> closed = new CompletableFuture<>();
    private final AtomicBoolean closing = new AtomicBoolean();
    private final PlayerLane lane;
    private ZeroScope.Registration registration;
    final UUID id = UUID.randomUUID();
    final String key;
    final boolean chest, xp;
    private Consumer<Loadout> init;

    InventorySession(PlayerLane lane, Request request) {
        this.lane = lane;
        key = request.key;
        chest = request.chest;
        xp = request.xp;
        init = request.init;
    }

    void bind(ZeroScope scope) {
        registration = scope.own(this);
    }

    Snapshot initial(Player p, Journal.State state) {
        Snapshot existing = key == null ? null : state.named().get(key);
        if (existing != null) {
            if ((existing.ender() != null) != chest || (existing.xp() != null) != xp)
                throw PlayerLane.conflict("Persistent layout differs");
            return existing;
        }
        return new Snapshot.Initial(p, chest, xp).build(init);
    }

    boolean closing() {
        return closing.get();
    }

    void activated() {
        init = null;
        ready.complete(this);
    }

    void end(Throwable failure) {
        closing.set(true);
        init = null;
        lane.detach(this);
        registration.close();
        if (failure == null) {
            ready.cancel(false);
            closed.complete(this);
        } else {
            ready.completeExceptionally(failure);
            closed.completeExceptionally(failure);
        }
    }

    @Override
    public UUID playerId() {
        return lane.id;
    }

    @Override
    public Optional<String> key() {
        return Optional.ofNullable(key);
    }

    @Override
    public boolean isClosed() {
        return closed.isDone();
    }

    @Override
    public boolean isCurrent() {
        return !closing() && id.equals(lane.current());
    }

    @Override
    public Execution<ScopedInventory> ready() {
        return lane.service.observer.observe(ready);
    }

    @Override
    public Execution<ScopedInventory> closed() {
        return lane.service.observer.observe(closed);
    }

    @Override
    public void close() {
        if (closing.compareAndSet(false, true)) lane.remove(this);
    }

    static final class Request implements Builder {
        private final BukkitScopedInventories backend;
        private final Player player;
        private boolean used, selected, xp, chest;
        private String key;
        private Consumer<Loadout> init = kit -> {};

        Request(BukkitScopedInventories backend, Player player) {
            this.backend = backend;
            this.player = Objects.requireNonNull(player);
        }

        private void check() {
            if (used) throw new IllegalStateException("Already opened");
        }

        @Override
        public Builder temporary() {
            check();
            if (selected) throw new IllegalStateException("Choose only one inventory mode");
            selected = true;
            return this;
        }

        @Override
        public Builder persistent(String name) {
            if (name.isBlank() || name.length() > 256)
                throw new IllegalArgumentException("Invalid inventory key");
            temporary();
            key = name;
            return this;
        }

        @Override
        public Builder includeEnderChest() {
            check();
            chest = true;
            return this;
        }

        @Override
        public Builder includeExperience() {
            check();
            xp = true;
            return this;
        }

        @Override
        public Builder initial(Consumer<Loadout> action) {
            check();
            init = Objects.requireNonNull(action);
            return this;
        }

        @Override
        public ScopedInventory open(ZeroScope owner) {
            check();
            if (!selected) throw new IllegalStateException("Choose temporary() or persistent(key)");
            backend.requireGlobal();
            used = true;
            return backend.open(player, Objects.requireNonNull(owner), this);
        }
    }
}
