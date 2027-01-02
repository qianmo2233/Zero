package dev.akinova.zero.api.item;

import dev.akinova.zero.api.runtime.execution.Execution;
import dev.akinova.zero.api.runtime.scope.ZeroScope;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * A single layer of a player's inventory. Open through {@code zero.inventory(player)} on the global
 * thread. The scope owns the layer until explicit close, disconnect or scope shutdown. Removing a
 * covered layer never reinstates it later. Ender storage and experience each follow their own
 * nearest participating layer.
 *
 * <p>Handle methods are safe from any thread. Observe on the global context, or use {@code
 * thenOn(player, ...)} to act on a live player. Cancelling an observation only detaches that
 * observation. A successful ready result describes the first activation, not current state.
 *
 * @since 0.12.0
 */
public interface ScopedInventory extends AutoCloseable {
    UUID playerId();

    /** Empty for temporary sessions. */
    Optional<String> key();

    /** Whether this layer currently owns the carried items and is not closing. */
    boolean isCurrent();

    /** True after terminal cleanup, including a failed or cancelled opening. */
    boolean isClosed();

    /** Completes only after applying the initial or restored contents. */
    Execution<ScopedInventory> ready();

    /** Completes after removal, or fails if recovery is still required. */
    Execution<ScopedInventory> closed();

    /** Requests removal exactly once. Never blocks on disk or on the player's region. */
    @Override
    void close();

    /**
     * One-shot builder. Choose exactly one mode. Use on the global thread.
     *
     * @since 0.12.0
     */
    interface Builder {
        Builder temporary();

        Builder persistent(String key);

        Builder includeEnderChest();

        Builder includeExperience();

        /** Called on the owning player thread, only for new contents. */
        Builder initial(Consumer<Loadout> initializer);

        ScopedInventory open(ZeroScope owner);
    }

    /**
     * Blank, short-lived initial contents. Inputs are copied. Slots 0..35 include the hotbar.
     *
     * @since 0.12.0
     */
    interface Loadout {
        Loadout slot(int index, ItemStack item);

        Loadout helmet(ItemStack item);

        Loadout chestplate(ItemStack item);

        Loadout leggings(ItemStack item);

        Loadout boots(ItemStack item);

        Loadout offHand(ItemStack item);

        Loadout heldSlot(int index);

        Loadout enderSlot(int index, ItemStack item);

        /** Nonnegative level and fractional progress in [0,1). */
        Loadout experience(int level, float progress);
    }

    /**
     * Valid during the recovery callback on the player's owning thread.
     *
     * @since 0.12.0
     */
    interface RecoveryFailure {
        Player player();

        UUID recoveryId();

        Throwable cause();

        /** Accept responsibility for isolating the player. Does not release the recovery lock. */
        void takeOver();
    }

    /**
     * Platform adapter owned by one runtime. Created and closed on the global thread.
     *
     * @since 0.12.0
     */
    interface Backend extends AutoCloseable {
        Builder inventory(Player player);

        /** True if a pending recovery completed. False if no recovery was pending. */
        Execution<Boolean> retryInventoryRecovery(Player player);

        @Override
        void close();
    }
}
