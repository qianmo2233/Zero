---
title: "Resource scopes"
description: "Group listeners, tasks, commands, child scopes and cleanup into one owned lifetime."
---

A match or a player session registers several things at once: an event listener, a repeating
task, a command, some state and a value that needs closing. `ZeroScope` makes that group one
owner. Closing the scope removes all of them in a defined order, so a missed cleanup on one exit
path cannot leave a callback or command behind.

## 1. Own a group of registrations

Open a top-level scope from `zero.scope()` and close it when the group ends. Run scope creation
and close on the global thread.

```java
public final class Match {
    private final ZeroScope scope;
    private final Signal<Integer> score;

    public Match(Zero zero, UUID matchId) {
        this.scope = zero.scope("match-" + matchId);
        this.score = scope.signals().state(0);
        scope.listen(PlayerQuitEvent.class, event -> {
            if (participants.contains(event.getPlayer().getUniqueId())) {
                finish();
            }
        });
        scope.scheduler().runRepeating(Ticks.of(20), Ticks.of(20), task -> {
            if (expired()) {
                finish();
            }
        });
    }

    public void finish() {
        scope.close();
    }
}
```

`scope.close()` removes the listener, cancels the repeating task, disposes the scope's signal
graph and releases anything else owned by the scope. Calling it again, or from two exit paths,
does nothing after the first close. `Zero.close()` closes any top-level scope that is still open.

## 2. Nest a shorter lifetime

Create a child when one part of the session ends earlier than the rest:

```java
ZeroScope game = zero.scope("game");
ZeroScope round = game.child("round");
round.listen(PlayerJoinEvent.class, event -> { /* ... */ });

round.close(); // only the round ends; game and its other children keep running
```

Closing a parent closes all of its children first. A child may use the parent's resources, so
children always leave before the parent's listeners, commands and tasks. Names are only labels:
two scopes may share one, and a failure path looks like `game/round`.

## 3. Register what the scope should own

| Resource | Call | Notes |
| --- | --- | --- |
| Listener | `listen(Event.class, event -> ...)` | A normal-priority listener that stays registered until close. A handler failure is logged and the listener stays. |
| Listener with policy | `listen(Event.class, priority, ignoreCancelled, handler)` | Same, with an explicit server priority and cancelled-event policy. |
| Task | `scheduler().runLater(...)`, `runRepeating(...)`, `runAsync(...)` | Every task created through the view is cancelled on close. Queued callbacks that have not started are gated. |
| Command | `command(commandInstance)` | Binds one already-constructed `@Command` instance to the scope. |
| Closeable | `own(resource)` or `own(resource, release)` | Closes the value on scope close or when the returned registration is closed early. |
| Cleanup action | `onClose(() -> ...)` | Runs in reverse registration order. |
| Signals | `signals()` | Returns the `SignalScope` owned by this scope; dispose/close ordering is handled for you. |

Each call returns a handle or a task handle that can release that one item earlier. An individual
listener or generic registration may be closed from any thread; a command registration requires
the global thread. A released handle detaches and is not released a second time by the scope.

## 4. Commands are annotated instances

The scope does not add a second command syntax. Build a normal command class with `@Command` and
`@Subcommand` and pass an instance:

```java
ZeroScope session = zero.scope("session");
session.command(new SessionCommand(dependency));
```

The instance is compiled with the same arguments, permissions, cooldowns, help and messages as an
activation command. The scope owns the registration, not the object: construct dependencies
before passing it, because container member injection and `@PostConstruct` do not run here.
Mark the class `@Command(runtimeOnly = true)` when it lives in the default-scanned package: the
activation scan skips it, so it can only be registered through `scope.command(...)`. Declaring such
a class with `ZeroBuilder.command(...)` is rejected with a clear diagnostic.
Removing or closing the command leaves every other command root registered. The server's command
trees are refreshed for online players; on Folia, refresh may be best-effort, so a client may need
to reconnect if the platform reports that the tree could not be updated.

## 5. Failing cleanup and close order

Cleanup failures never stop the rest of the close:

```java
List<ZeroScope.Failure> failures = scope.closeWithFailures();
```

Each failure carries the scope path, the action and the cause. `scope.close()` logs each failure
with `ZERO-5007`; `closeWithFailures()` returns them without logging. Closing an individual
registration fails at that call instead, after the handle has detached.

Closing does not wait for a handler, command or asynchronous callback that already started, and
it does not interrupt it. Design those callbacks to tolerate a scope that is closed while they
finish. Closing after a previous close is a no-op; using a scope after close fails with
`ZERO-5002`.

## 6. Threads and Folia

Scope creation, child creation, `signals()`, `listen`, `command`, `own`, `onClose` and close require
the server global thread. Violations fail with `ZERO-5001`. `isClosed()` may be read anywhere.

The scheduler view keeps the normal `Scheduler` rule: schedule from the caller's thread and choose
the global or async operation by method. A task action runs on the context you asked for. Region
and entity work still belongs in `zero.executors()`; the scope scheduler does not pretend those
contexts are one thread.

On Folia, a region event or region command runs outside the global thread. Hand the close over
explicitly:

```java
zero.executors().global().execute(scope::close);
```

The scope remains active until that global task runs, so do not keep creating resources on another
thread in between.

## 7. Choose the right lifetime

- A listener, task or state that belongs to the whole plugin: a component or the root
  `SignalScope`.
- The next matching event only: `zero.listener(Event.class)`, not a scope listener.
- A group that ends together: `ZeroScope`, with an optional child for the shorter part.
- Work in a region or on an entity: `zero.executors()`, optionally attaching the execution's
  handle to a scope with `own(...)` if it should be cancelled with the group.

[API reference](../../api-reference/runtime.mdx#resource-scopes) · [Commands](./commands.md) ·
[Scheduling and listeners](./scheduling.md) · [Signals](./signals.md)
