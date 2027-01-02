package dev.akinova.zero.bootstrap;

import static org.assertj.core.api.Assertions.*;

import dev.akinova.zero.Zero;
import dev.akinova.zero.api.item.ScopedInventory;
import dev.akinova.zero.api.item.spi.InventoryStore;
import dev.akinova.zero.api.runtime.execution.Execution;
import dev.akinova.zero.platform.paper.PaperPlatform;
import dev.akinova.zero.testfixtures.demo.TestPlugin;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;
import org.bukkit.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.PluginDescriptionFile;
import org.junit.jupiter.api.*;
import org.mockbukkit.mockbukkit.*;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

class ScopedInventoryIntegrationTest {
    private ServerMock server;
    private TestPlugin plugin;
    private PlayerMock player;
    private Zero zero;
    private Store store;

    @BeforeEach
    void start() {
        server = MockBukkit.mock();
        server.addSimpleWorld("world");
        plugin =
                MockBukkit.loadWith(
                        TestPlugin.class,
                        new PluginDescriptionFile(
                                "InventoryTest", "1", TestPlugin.class.getName()));
        player = server.addPlayer("Sam");
        store = new Store();
        zero = Zero.builder(plugin, PaperPlatform.create(plugin)).scopedInventories(store).enable();
    }

    @AfterEach
    void stop() {
        try {
            zero.close();
        } finally {
            MockBukkit.unmock();
        }
    }

    void until(BooleanSupplier complete) {
        for (int i = 0; i < 400 && !complete.getAsBoolean(); i++) {
            server.getScheduler().performTicks(1);
            java.util.concurrent.locks.LockSupport.parkNanos(2_000_000);
        }
        assertThat(complete.getAsBoolean()).isTrue();
    }

    <T> T done(Execution<T> op) {
        var result = new AtomicReference<T>();
        var failure = new AtomicReference<Throwable>();
        op.then(result::set).onError(failure::set);
        until(() -> result.get() != null || failure.get() != null);
        assertThat(failure.get()).isNull();
        return result.get();
    }

    Throwable error(Execution<?> op) {
        var failure = new AtomicReference<Throwable>();
        op.onError(failure::set);
        until(() -> failure.get() != null);
        return failure.get();
    }

    @Test
    void independentComponentsAndOutOfOrderClose() {
        var inv = player.getInventory();
        inv.setItem(0, new ItemStack(Material.DIAMOND, 4));
        inv.setHeldItemSlot(2);
        inv.setHelmet(new ItemStack(Material.IRON_HELMET));
        inv.setItemInOffHand(new ItemStack(Material.SHIELD));
        player.getEnderChest().setItem(4, new ItemStack(Material.GOLD_BLOCK));
        player.setLevel(30);
        player.setExp(.6f);
        var dungeon = zero.scope("dungeon");
        var match = zero.scope("duel");
        var rpg =
                zero.inventory(player)
                        .persistent("rpg")
                        .includeExperience()
                        .includeEnderChest()
                        .initial(
                                kit ->
                                        kit.slot(1, new ItemStack(Material.APPLE, 2))
                                                .experience(5, .25f))
                        .open(dungeon);
        assertThat(done(rpg.ready())).isSameAs(rpg);
        assertThat(inv.getItem(1).getAmount()).isEqualTo(2);
        inv.setItem(1, new ItemStack(Material.APPLE, 1));
        assertThat(player.getEnderChest().getItem(4)).isNull();
        var duel =
                zero.inventory(player)
                        .temporary()
                        .initial(kit -> kit.slot(0, new ItemStack(Material.IRON_SWORD)))
                        .open(match);
        duel.ready().handle().cancel();
        done(duel.ready());
        assertThat(rpg.isCurrent()).isFalse();
        assertThat(duel.isCurrent()).isTrue();
        assertThat(player.getLevel()).isEqualTo(5);
        player.setLevel(6);
        dungeon.close();
        done(rpg.closed());
        assertThat(duel.isCurrent()).isTrue();
        assertThat(inv.getItem(0).getType()).isEqualTo(Material.IRON_SWORD);
        assertThat(player.getLevel()).isEqualTo(30);
        assertThat(player.getExp()).isEqualTo(.6f);
        assertThat(player.getEnderChest().getItem(4).getType()).isEqualTo(Material.GOLD_BLOCK);
        duel.close();
        duel.close();
        match.close();
        done(duel.closed());
        assertThat(inv.getItem(0).getAmount()).isEqualTo(4);
        assertThat(inv.getHeldItemSlot()).isEqualTo(2);
        assertThat(inv.getHelmet().getType()).isEqualTo(Material.IRON_HELMET);
        assertThat(inv.getItemInOffHand().getType()).isEqualTo(Material.SHIELD);
        var again =
                zero.inventory(player)
                        .persistent("rpg")
                        .includeExperience()
                        .includeEnderChest()
                        .initial(kit -> fail("must not reinitialize"))
                        .open(zero.scope());
        done(again.ready());
        assertThat(inv.getItem(1).getAmount()).isOne();
        assertThat(player.getLevel()).isEqualTo(6);
        again.close();
        done(again.closed());
    }

    @Test
    void nestedSessionsCloseWithParentsAndBuilderCannotBeReused() {
        var scope = zero.scope();
        var request = zero.inventory(player).temporary();
        var parent = request.open(scope);
        assertThatThrownBy(() -> request.open(scope)).isInstanceOf(IllegalStateException.class);
        done(parent.ready());
        var child = zero.inventory(player).temporary().open(scope.child());
        done(child.ready());
        assertThat(child.isCurrent()).isTrue();
        scope.close();
        done(parent.closed());
        assertThat(child.isClosed()).isTrue();
        var aborted =
                zero.inventory(player)
                        .temporary()
                        .initial(_ -> fail("cancelled"))
                        .open(zero.scope());
        aborted.close();
        done(aborted.closed());
        assertThat(error(aborted.ready()))
                .isInstanceOf(java.util.concurrent.CancellationException.class);
        assertThatThrownBy(() -> zero.inventory(player).temporary().open(scope))
                .hasMessageContaining("5002");
        assertThatThrownBy(() -> zero.inventory(player).persistent(" "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> zero.inventory(player).temporary().persistent("no"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsAnotherInstanceAndDuplicateKeys() {
        var scope = zero.scope();
        var first = zero.inventory(player).persistent("world").open(scope);
        done(first.ready());
        var duplicate = zero.inventory(player).persistent("world").open(scope);
        assertThat(error(duplicate.ready())).hasMessageContaining("4302");
        var otherPlugin = MockBukkit.createMockPlugin("AnotherInstance");
        var other =
                Zero.builder(otherPlugin, PaperPlatform.create(otherPlugin))
                        .scopedInventories(new Store())
                        .enable();
        try {
            assertThatThrownBy(() -> other.inventory(player).temporary().open(scope))
                    .isInstanceOf(IllegalArgumentException.class);
            var rejected = other.inventory(player).temporary().open(other.scope());
            assertThat(error(rejected.ready())).hasMessageContaining("4301");
            assertThat(first.isCurrent()).isTrue();
            first.close();
            done(first.closed());
            var active = other.inventory(player).temporary().open(other.scope());
            done(active.ready());
            active.close();
            done(active.closed());
        } finally {
            other.close();
        }
        assertThat(done(zero.retryInventoryRecovery(player))).isFalse();
    }

    @Test
    void staleSnapshotDoesNotDuplicateMovedItems() {
        player.getInventory().setItem(2, new ItemStack(Material.DIAMOND_BLOCK));
        AtomicBoolean committed = new AtomicBoolean();
        store.afterWrite = () -> committed.set(true);
        var request = zero.inventory(player).temporary().open(zero.scope());
        until(committed::get);
        player.getInventory().clear();
        assertThat(error(request.ready())).hasMessageContaining("4303");
        assertThat(player.getInventory().getItem(2)).isNull();
        store.afterWrite = () -> {};
        var next = zero.inventory(player).temporary().open(zero.scope());
        done(next.ready());
        next.close();
        done(next.closed());
        assertThat(player.getInventory().getItem(2)).isNull();
    }

    @Test
    void activationAndLoadoutErrorsLeaveOriginalIntact() {
        var inv = player.getInventory();
        inv.setItem(0, new ItemStack(Material.GOLD_BLOCK));
        var scope = zero.scope();
        var failed =
                zero.inventory(player)
                        .temporary()
                        .initial(v -> v.enderSlot(0, new ItemStack(Material.STONE)))
                        .open(scope);
        assertThat(error(failed.ready())).isInstanceOf(IllegalStateException.class);
        assertThat(inv.getItem(0).getType()).isEqualTo(Material.GOLD_BLOCK);
        store.reject = true;
        var unavailable = zero.inventory(player).temporary().open(scope);
        assertThat(error(unavailable.ready())).hasMessageContaining("4304");
        assertThat(inv.getItem(0).getType()).isEqualTo(Material.GOLD_BLOCK);
        assertThat(player.isOnline()).isTrue();
        store.reject = false;
        var init = new AtomicReference<ScopedInventory.Loadout>();
        var session =
                zero.inventory(player)
                        .temporary()
                        .includeEnderChest()
                        .initial(
                                kit -> {
                                    init.set(kit);
                                    kit.enderSlot(0, new ItemStack(Material.DIAMOND))
                                            .helmet(new ItemStack(Material.DIAMOND_HELMET))
                                            .heldSlot(4);
                                })
                        .open(scope);
        done(session.ready());
        assertThatThrownBy(() -> init.get().heldSlot(0)).isInstanceOf(IllegalStateException.class);
        assertThat(inv.getHeldItemSlot()).isEqualTo(4);
        assertThat(inv.getHelmet().getType()).isEqualTo(Material.DIAMOND_HELMET);
        assertThat(player.getEnderChest().getItem(0).getType()).isEqualTo(Material.DIAMOND);
        session.close();
        done(session.closed());
        zero.close();
        assertThat(store.closes).isOne();
        var disabled = Zero.builder(plugin, PaperPlatform.create(plugin)).enable();
        try {
            assertThatThrownBy(() -> disabled.inventory(player))
                    .isInstanceOf(IllegalStateException.class);
        } finally {
            disabled.close();
        }
    }

    @Test
    void quitCheckpointPrecedesReconnectAndDoesNotSaveTemporarySword() {
        var inv = player.getInventory();
        inv.setItem(0, new ItemStack(Material.DIAMOND_BLOCK, 7));
        var rpg = zero.inventory(player).persistent("rpg").includeExperience().open(zero.scope());
        done(rpg.ready());
        inv.setItem(2, new ItemStack(Material.COOKED_BEEF, 9));
        var match =
                zero.inventory(player)
                        .temporary()
                        .initial(i -> i.slot(0, new ItemStack(Material.IRON_SWORD)))
                        .open(zero.scope());
        done(match.ready());
        player.setLevel(9);
        server.getPluginManager()
                .callEvent(
                        new org.bukkit.event.player.PlayerQuitEvent(
                                player, net.kyori.adventure.text.Component.empty(), null));
        assertThat(match.isClosed()).isTrue();
        assertThat(rpg.isClosed()).isTrue();
        server.getPluginManager()
                .callEvent(
                        new org.bukkit.event.player.PlayerJoinEvent(
                                player, net.kyori.adventure.text.Component.empty()));
        assertThat(done(zero.retryInventoryRecovery(player))).isFalse();
        assertThat(inv.getItem(0).getAmount()).isEqualTo(7);
        var reopened =
                zero.inventory(player).persistent("rpg").includeExperience().open(zero.scope());
        done(reopened.ready());
        assertThat(inv.getItem(0)).isNull();
        assertThat(inv.getItem(2).getAmount()).isEqualTo(9);
        assertThat(player.getLevel()).isEqualTo(9);
        reopened.close();
        done(reopened.closed());
    }

    @Test
    void damagedRecoveryCanBeTakenOverAndRetried() {
        var handler = new AtomicReference<ScopedInventory.RecoveryFailure>();
        zero.close();
        store = new Store();
        zero =
                Zero.builder(plugin, PaperPlatform.create(plugin))
                        .scopedInventories(store)
                        .onInventoryRecoveryFailure(
                                f -> {
                                    handler.set(f);
                                    f.takeOver();
                                })
                        .enable();
        player.getInventory().setItem(3, new ItemStack(Material.EMERALD_BLOCK));
        var active = zero.inventory(player).temporary().open(zero.scope());
        done(active.ready());
        var id = player.getUniqueId();
        var original = store.data.remove(id);
        active.close();
        assertThat(error(active.closed())).hasMessageContaining("4305");
        until(() -> handler.get() != null);
        assertThat(player.isOnline()).isTrue();
        assertThatThrownBy(() -> handler.get().takeOver())
                .isInstanceOf(IllegalStateException.class);
        assertThat(player.getInventory().getItem(3)).isNull();
        var refused = zero.inventory(player).temporary().open(zero.scope());
        assertThat(error(refused.ready())).hasMessageContaining("4305");
        store.data.put(id, original);
        assertThat(done(zero.retryInventoryRecovery(player))).isTrue();
        assertThat(player.getInventory().getItem(3).getType()).isEqualTo(Material.EMERALD_BLOCK);
        assertThat(done(zero.retryInventoryRecovery(player))).isFalse();
    }

    @Test
    void failureCallbackThrowingFallsBackToDisconnect() {
        zero.close();
        store = new Store();
        zero =
                Zero.builder(plugin, PaperPlatform.create(plugin))
                        .scopedInventories(store)
                        .onInventoryRecoveryFailure(
                                f -> {
                                    f.takeOver();
                                    throw new IllegalStateException("callback fault");
                                })
                        .enable();
        var active = zero.inventory(player).temporary().open(zero.scope());
        done(active.ready());
        store.reject = true;
        active.close();
        until(() -> !player.isOnline());
        assertThat(store.data).containsKey(player.getUniqueId());
    }

    @Test
    void unloadAndRestartWithFileStoreNeverReplaysRestoredItems() {
        zero.close();
        zero = Zero.builder(plugin, PaperPlatform.create(plugin)).scopedInventories().enable();
        var inv = player.getInventory();
        inv.setItem(0, new ItemStack(Material.DIAMOND, 2));
        var active = zero.inventory(player).persistent("main").open(zero.scope());
        done(active.ready());
        inv.setItem(9, new ItemStack(Material.BREAD, 6));
        zero.close();
        assertThat(inv.getItem(0).getAmount()).isEqualTo(2);
        inv.setItem(0, new ItemStack(Material.DIAMOND, 1));
        zero = Zero.builder(plugin, PaperPlatform.create(plugin)).scopedInventories().enable();
        assertThat(done(zero.retryInventoryRecovery(player))).isFalse();
        assertThat(inv.getItem(0).getAmount()).isOne();
        var again = zero.inventory(player).persistent("main").open(zero.scope());
        done(again.ready());
        assertThat(inv.getItem(9).getAmount()).isEqualTo(6);
        again.close();
        done(again.closed());
        assertThat(inv.getItem(0).getAmount()).isOne();
    }

    @Test
    void foliaAdapterCanBeEnabledAndClosesAnInjectedStore() {
        zero.close();
        var tracked = new Store();
        zero =
                Zero.builder(plugin, dev.akinova.zero.platform.folia.FoliaPlatform.create(plugin))
                        .scopedInventories(tracked)
                        .enable();
        var request = zero.inventory(player).temporary();
        var active = request.open(zero.scope());
        done(active.ready());
        active.close();
        done(active.closed());
        zero.close();
        zero.close();
        assertThat(tracked.closes).isOne();
    }

    @Test
    void callbackRequiresOptInAndStartupRollbackClosesStore() {
        zero.close();
        assertThatThrownBy(
                        () ->
                                Zero.builder(plugin, PaperPlatform.create(plugin))
                                        .onInventoryRecoveryFailure(_ -> {})
                                        .enable())
                .isInstanceOf(IllegalStateException.class);
        var tracked = new Store();
        assertThatThrownBy(
                        () ->
                                Zero.builder(plugin, PaperPlatform.create(plugin))
                                        .scopedInventories(tracked)
                                        .component(
                                                dev.akinova.zero.testfixtures.recipes.RecipeConflict
                                                        .class)
                                        .enable())
                .hasMessageContaining("duplicate");
        assertThat(tracked.closes).isOne();
    }

    @Test
    void noHandlerDisconnectsAndPreservesEvidence() {
        var active = zero.inventory(player).temporary().open(zero.scope());
        done(active.ready());
        store.reject = true;
        active.close();
        until(() -> !player.isOnline());
        assertThat(store.data).containsKey(player.getUniqueId());
    }

    @Test
    void staleActivationCannotApplyAfterCloseOrStealAnotherSession() {
        var scope = zero.scope();
        var inv = player.getInventory();
        inv.setItem(0, new ItemStack(Material.GOLD_INGOT));
        AtomicBoolean committed = new AtomicBoolean();
        store.afterWrite = () -> committed.set(true);
        var first =
                zero.inventory(player)
                        .temporary()
                        .initial(kit -> kit.slot(0, new ItemStack(Material.IRON_SWORD)))
                        .open(scope);
        until(committed::get);
        first.close();
        var second = zero.inventory(player).temporary().open(scope);
        done(second.ready());
        assertThat(first.isClosed()).isTrue();
        assertThat(second.isCurrent()).isTrue();
        assertThat(inv.getItem(0)).isNull();
        second.close();
        done(second.closed());
        assertThat(inv.getItem(0).getType()).isEqualTo(Material.GOLD_INGOT);
    }

    @Test
    void heldCursorIsNeverSilentlyTransferred() {
        player.setItemOnCursor(new ItemStack(Material.DIAMOND));
        var s = zero.inventory(player).temporary().open(zero.scope());
        assertThat(error(s.ready())).hasMessageContaining("4303");
        assertThat(player.getItemOnCursor().getType()).isEqualTo(Material.DIAMOND);
        assertThat(store.data).isEmpty();
    }

    @Test
    void samePluginSecondRuntimeDoesNotRecoverAnActiveLease() {
        var s = zero.inventory(player).temporary().open(zero.scope());
        done(s.ready());
        var other =
                Zero.builder(plugin, PaperPlatform.create(plugin))
                        .scopedInventories(new Store())
                        .enable();
        try {
            var refused = other.inventory(player).temporary().open(other.scope());
            assertThat(error(refused.ready())).hasMessageContaining("4301");
            assertThat(s.isCurrent()).isTrue();
            assertThat(player.isOnline()).isTrue();
        } finally {
            other.close();
        }
        s.close();
        done(s.closed());
    }

    @Test
    void disconnectKeepsLastChangesEvenWhenTheQuitWriteFails() {
        player.getInventory().setItem(7, new ItemStack(Material.STICK));
        var active = zero.inventory(player).persistent("lost-write").open(zero.scope());
        done(active.ready());
        player.getInventory().setItem(4, new ItemStack(Material.DIAMOND, 9));
        store.reject = true;
        server.getPluginManager()
                .callEvent(
                        new org.bukkit.event.player.PlayerQuitEvent(
                                player, net.kyori.adventure.text.Component.empty(), null));
        until(() -> store.rejections.get() >= 2);
        store.reject = false;
        server.getPluginManager()
                .callEvent(
                        new org.bukkit.event.player.PlayerJoinEvent(
                                player, net.kyori.adventure.text.Component.empty()));
        assertThat(done(zero.retryInventoryRecovery(player))).isFalse();
        assertThat(player.getInventory().getItem(7).getType()).isEqualTo(Material.STICK);
        var resumed = zero.inventory(player).persistent("lost-write").open(zero.scope());
        done(resumed.ready());
        assertThat(player.getInventory().getItem(4).getAmount()).isEqualTo(9);
        resumed.close();
        done(resumed.closed());
    }

    static class Store implements InventoryStore {
        final Map<UUID, Entry> data = new HashMap<>();
        int closes;
        volatile boolean reject;
        final AtomicInteger rejections = new AtomicInteger();
        volatile Runnable afterWrite = () -> {};

        @Override
        public synchronized Optional<Entry> read(UUID id) throws IOException {
            return Optional.ofNullable(data.get(id));
        }

        @Override
        public synchronized boolean compareAndSet(UUID id, long expected, Entry next)
                throws IOException {
            if (reject) {
                rejections.incrementAndGet();
                throw new IOException("write failed");
            }
            if (read(id).map(Entry::revision).orElse(0L) != expected) return false;
            data.put(id, next);
            afterWrite.run();
            return true;
        }

        public void close() {
            closes++;
        }
    }
}
