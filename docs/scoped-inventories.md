# Scoped player inventories

Use this experimental API when a player needs different equipment for a match or a persistent
game mode. Enable it once on the plugin's existing builder. The plugin decides when a scene starts.
No world, teleport or region listener opens a gameplay session for you.

```java
// In the plugin's startup configuration
builder.scopedInventories();
```

## Enter a game

Open on the global thread with a scope belonging to the same Zero instance. On Folia, hand the
request to `zero.executors().global().execute(...)` from an entity handler. Initial contents are
prepared on the player thread. Copy the inputs you need before handing them to a callback.

```java
var game = zero.scope("dungeon");
var rpg = zero.inventory(player)
        .persistent("rpg")
        .includeExperience()
        .includeEnderChest()
        .initial(kit -> kit.slot(0, new ItemStack(Material.IRON_SWORD)))
        .open(game);

rpg.ready().thenOn(player, session -> {
    if (session.isCurrent()) startDungeon(player);
}).onError(this::reportFailure);
```

The plugin supplies `startDungeon` and `reportFailure`. A named inventory runs the initializer
only on first creation. Keep the optional components stable for each key. An active key cannot
be opened twice for the same player. Blank keys and keys longer than 256 characters are invalid.
A temporary layer starts blank every time. Its initializer can equip the player without changing
the previous layer. Input stacks are copied. Do not retain the loadout after initialization.

```java
// Later, when the player accepts a duel
var match = zero.scope("duel");
var duel = zero.inventory(player)
        .temporary()
        .initial(kit -> kit.offHand(new ItemStack(Material.SHIELD)))
        .open(match);
duel.closed().thenOn(player, ended -> refreshHud(player))
        .onError(this::reportFailure);

// In the player's exit path
duel.close();

// Once the entire match ends, also release the remaining resources
match.close();
```

Use a shared match scope to close all its sessions at once. If a duel must end with the dungeon,
use `game.child("duel")`. Independent scopes may close in either order. If `game` closes first
in this example, the shield remains active and the original experience and ender chest return
immediately. Closing the duel then restores the original carried inventory. Resolve rewards against
the current scene after closure. Cancelling a result observer does not cancel the underlying cleanup.

## Storage and recovery

The default store takes an exclusive directory lock and atomically replaces one record per player.
Provide `builder.scopedInventories(myStore)` instead to inject an `InventoryStore`. The store is
owned by this activation. Use a separate stable namespace per plugin. Calls may overlap across
players. Keep all JDBC or network work off tick threads. A store must support durable conditional
writes and consistent reads. Use revision 0 only for an absent record. A timeout is indeterminate.
Zero reads back the operation ID, revision and payload before deciding whether to retry.

The recovery record and each player's persistent data container (PDC) carry matching receipts.
A reconnect restores the original components and ends all sessions. The plugin can explicitly
reenter a game afterwards. On abrupt shutdown the last confirmed persistent state can be older
than the most recent gameplay. If the receipts cannot be reconciled, keep both the player data
and inventory files for investigation. Do not delete markers or grant replacement items blindly.

```java
builder.onInventoryRecoveryFailure(failure -> {
    if (isolate(failure.player())) {
        failure.takeOver();
    }
});
```

The optional handler runs on the player thread. Implement `isolate` before taking over.
The default is disconnect, including when the handler throws. Takeover leaves the player blocked
from new sessions. After fixing the storage problem, call `zero.retryInventoryRecovery(player)`
on the global thread. It resolves to true for recovery and false when there was nothing to do.

During a transition Zero rejects an occupied cursor or crafting grid and temporarily blocks
clicks, drags, pickups, drops, hand swaps and item use. The component snapshots are compared
again before applying the new contents. A stale snapshot fails the request.

On quit, Zero records the changed named inventories in the player's PDC before queueing the
last store write. On plugin shutdown, an online player whose owning thread is available can
receive their original items immediately. A receipt-bound handoff lets the next activation
commit outstanding changes without replacing those items again. If the shutting-down thread
does not own the player, cleanup relies on the durable recovery record on the next activation.
Keep the plugin enabled at login. In particular, do not use a live plugin unload as a scene exit.

Only plugins following the same protocol honor the shared ownership marker. The API does not arbitrate
across servers. Control normal in-game transfers, external containers, drops, trading and death
in your gameplay plugin. Restore and close all sessions before a planned plugin unload, and wait for
`closed()` in normal gameplay while the scheduler is still running.


## Real-server acceptance checks

Use isolated test worlds and test players. Record the initial slot contents, selected slot,
experience and ender chest. Use tagged items that are easy to count. Run the following on Paper
and Folia with two independently packaged plugins.

1. Enter a persistent dungeon, consume an item, open an independent temporary duel, then end
   the dungeon first. Check the duel gear stays equipped and only the dungeon's optional components
   revert. Reopen the dungeon and verify the consumption was saved.
2. Race the two plugins for one player. Confirm just one succeeds. Transfer the player between
   regions during a write and confirm no stale task changes the new player's inventory.
3. Quit and reconnect with nested scopes. In a disposable server copy, interrupt the process before
   and after a snapshot write and before and after the player save. Compare the player receipts
   and the matching store record. There must be one restoration or a diagnosed recovery block.
4. Test failed storage writes, a mismatched receipt, takeover, a throwing handler and repeated
   retries. Verify that a retry cannot overwrite a later successful recovery.

The local bundle check verifies packaging. It does not exercise a server's save ordering.
