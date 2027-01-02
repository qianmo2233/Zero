package dev.akinova.zero.bootstrap.internal;

import dev.akinova.zero.api.entry.Platform;
import dev.akinova.zero.api.item.ScopedInventory;
import dev.akinova.zero.api.item.ScopedInventory.Builder;
import dev.akinova.zero.api.runtime.execution.Execution;
import dev.akinova.zero.api.runtime.scope.ZeroScope;
import dev.akinova.zero.api.runtime.scope.internal.ScopeRuntime;
import dev.akinova.zero.kernel.runtime.internal.RegistrationLedger;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** Bind before component construction, so activation rollback also releases an injected store. */
record InventoryActivation(ScopedInventory.Backend delegate, ScopeRuntime scopes)
        implements ScopedInventory.Backend {
    static InventoryActivation install(
            JavaPlugin plugin,
            Platform platform,
            ZeroSettings settings,
            ScopeRuntime scopes,
            RegistrationLedger ledger) {
        if (!settings.inventories()) {
            if (settings.recoveryHandler() != null)
                throw new IllegalStateException("Recovery handler requires scopedInventories()");
            return null;
        }
        if (settings.inventoryStore() != null) {
            ledger.add(
                    "inventory storage",
                    () -> {
                        try {
                            settings.inventoryStore().close();
                        } catch (IOException ex) {
                            throw new UncheckedIOException(ex);
                        }
                    });
        }
        var backend =
                Objects.requireNonNull(
                        platform.scopedInventories(
                                plugin.getDataFolder().toPath().resolve("inventories"),
                                Optional.ofNullable(settings.inventoryStore()),
                                settings.recoveryHandler() == null
                                        ? failure -> {}
                                        : settings.recoveryHandler()));
        ledger.add("scoped inventories", backend::close);
        return new InventoryActivation(backend, scopes);
    }

    @Override
    public Builder inventory(Player player) {
        return new BoundBuilder(delegate.inventory(player), scopes);
    }

    @Override
    public Execution<Boolean> retryInventoryRecovery(Player player) {
        return delegate.retryInventoryRecovery(player);
    }

    @Override
    public void close() {
        delegate.close();
    }

    private record BoundBuilder(Builder builder, ScopeRuntime scopes) implements Builder {
        private Builder bind(Builder next) {
            return next == builder ? this : new BoundBuilder(next, scopes);
        }

        @Override
        public Builder temporary() {
            return bind(builder.temporary());
        }

        @Override
        public Builder persistent(String key) {
            return bind(builder.persistent(key));
        }

        @Override
        public Builder includeEnderChest() {
            return bind(builder.includeEnderChest());
        }

        @Override
        public Builder includeExperience() {
            return bind(builder.includeExperience());
        }

        @Override
        public Builder initial(Consumer<ScopedInventory.Loadout> initializer) {
            return bind(builder.initial(initializer));
        }

        @Override
        public ScopedInventory open(ZeroScope owner) {
            if (!scopes.owns(Objects.requireNonNull(owner)))
                throw new IllegalArgumentException("Scope belongs to a different Zero");
            return builder.open(owner);
        }
    }
}
