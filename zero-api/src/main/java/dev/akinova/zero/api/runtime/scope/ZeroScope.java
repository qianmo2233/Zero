package dev.akinova.zero.api.runtime.scope;

import dev.akinova.zero.api.runtime.Scheduler;
import dev.akinova.zero.api.runtime.signal.SignalScope;
import java.util.List;
import java.util.function.Consumer;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;

/**
 * A lifetime owner for registrations and resources: listeners, scheduled tasks, commands, generic
 * closeable values, cleanup callbacks and child scopes.
 *
 * <p>A scope is opened from {@code Zero.scope()} or as a {@link #child() child} of another scope.
 * Resources registered through it belong to it: {@link #close()} removes its listeners and
 * commands, cancels its tasks, releases its resources and closes its children first. No
 * registration survives a completed close. A resource handle can also be closed individually; it
 * then detaches from the scope and is not released a second time.
 *
 * <p>A scope is a tree. Closing a child does not affect its parent or siblings; closing a parent
 * closes every descendant. Closing marks the whole subtree closed before any cleanup runs, so a
 * callback cannot attach new resources while the tree is being dismantled. Resources are released
 * in reverse registration order, children before the resources of their parent, and the scope-owned
 * {@link SignalScope} last. A failing cleanup is recorded and does not stop the rest.
 *
 * <p>Closing does not wait for work that is already running: event handlers, commands and
 * asynchronous callbacks that started before close may finish. Queued task callbacks that have not
 * started are suppressed. There is no blocking join and no interrupt.
 *
 * <p>Thread affinity: opening a scope, creating a child, calling {@link #signals()}, {@link
 * #listen}, {@link #command}, {@link #own}, {@link #onClose}, {@link #close()} and {@link
 * #closeWithFailures()} require the server global thread. The {@link Scheduler} returned by {@link
 * #scheduler()} follows the scheduler's caller-thread contract for scheduling calls and runs work
 * on the requested thread. Exceptions: the server global thread for commands, async threads for
 * async tasks. On Folia, a region-thread callback must hand a close to the global context
 * explicitly. Reading {@link #isClosed()} and closing an individual {@link Registration} follow the
 * contract of the operation that created the registration.
 *
 * <p>Audience: plugin authors.
 *
 * <p>Lifecycle: created while the owning {@code Zero} instance is active. Top-level scopes are
 * owned by that instance and closed when it closes; a child is owned by its parent. A closed scope
 * cannot be reopened. Using a closed scope fails with {@code ZERO-5002}; use on the wrong thread
 * fails with {@code ZERO-5001}.
 *
 * <p>API status: experimental
 *
 * @since 0.10.0
 */
public interface ZeroScope extends AutoCloseable {

    /**
     * Creates a child scope owned by this scope.
     *
     * <p>Thread affinity: the server global thread.
     *
     * @return the child scope
     * @throws dev.akinova.zero.kernel.runtime.ZeroException with {@code ZERO-5001} off the global
     *     thread or {@code ZERO-5002} when this scope is closed
     */
    ZeroScope child();

    /**
     * Creates a named child scope. Names are diagnostic labels: they need not be unique and are not
     * used for lookup. A child's failure path is its parent's path followed by this name.
     *
     * <p>Thread affinity: the server global thread.
     *
     * @param name the child label
     * @return the child scope
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank
     * @throws dev.akinova.zero.kernel.runtime.ZeroException with {@code ZERO-5001} off the global
     *     thread or {@code ZERO-5002} when this scope is closed
     */
    ZeroScope child(String name);

    /**
     * Whether this scope is closed or its close has begun. Safe from any thread.
     *
     * @return {@code true} once the scope is marked closed
     */
    boolean isClosed();

    /**
     * Returns the signal scope owned by this scope, creating it on first use. It is a descendant of
     * the enclosing scope's signal scope, so signals may depend on ancestor signals. Closing this
     * resource scope disposes that signal scope after the other resources. Closing the returned
     * signal scope directly is allowed but does not reopen it; later calls return the closed scope.
     *
     * <p>Thread affinity: the server global thread.
     *
     * @return the owned signal scope
     * @throws dev.akinova.zero.kernel.runtime.ZeroException with {@code ZERO-5001} off the global
     *     thread or {@code ZERO-5002} when this scope is closed
     */
    SignalScope signals();

    /**
     * Returns a scheduler view for this scope. It has the same operations as {@code
     * Zero.scheduler()}; every task created through it is owned by this scope and cancelled when
     * the scope closes. A task accepted while the scope is open never invokes its action after the
     * scope has closed. Calling a method of the view after close fails with {@code ZERO-5002}.
     *
     * <p>Thread affinity: obtaining the view and scheduling through it follow {@link Scheduler}'s
     * caller-thread contract. A task's action runs on the thread the scheduler assigns.
     *
     * @return a scheduler view bound to this scope
     * @throws dev.akinova.zero.kernel.runtime.ZeroException with {@code ZERO-5002} when this scope
     *     is closed
     */
    Scheduler scheduler();

    /**
     * Registers one listener that lives until the scope closes or the returned registration is
     * closed. The listener uses priority {@link EventPriority#NORMAL}, processes cancelled events
     * and does not remove itself.
     *
     * <p>A handler exception is logged and ignored; the listener remains registered, matching the
     * temporary-listener contract. Use {@code Zero.listener(Class)} for a one-shot or expiring
     * listener.
     *
     * <p>Thread affinity: registration requires the server global thread; the handler runs on the
     * event thread, which may be asynchronous. Closing the returned registration may run on any
     * thread.
     *
     * @param eventType the concrete event class to listen for
     * @param handler the handler
     * @param <E> the event type
     * @return a registration that removes this listener
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code eventType} is not a server event class
     * @throws dev.akinova.zero.kernel.runtime.ZeroException with {@code ZERO-5001} off the global
     *     thread or {@code ZERO-5002} when this scope is closed
     */
    <E extends Event> Registration listen(Class<E> eventType, Consumer<? super E> handler);

    /**
     * Registers one listener with an explicit priority and cancelled-event policy.
     *
     * <p>Thread affinity and failure behaviour are the same as {@link #listen(Class, Consumer)}.
     *
     * @param eventType the concrete event class to listen for
     * @param priority the event priority
     * @param ignoreCancelled whether an already cancelled event skips the handler
     * @param handler the handler
     * @param <E> the event type
     * @return a registration that removes this listener
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code eventType} is not a server event class
     * @throws dev.akinova.zero.kernel.runtime.ZeroException with {@code ZERO-5001} off the global
     *     thread or {@code ZERO-5002} when this scope is closed
     */
    <E extends Event> Registration listen(
            Class<E> eventType,
            EventPriority priority,
            boolean ignoreCancelled,
            Consumer<? super E> handler);

    /**
     * Registers one annotated command instance until the scope closes or the returned registration
     * is closed. The instance must carry {@code @Command}; its routes are compiled and installed
     * exactly like an activation-time command, and its root and aliases join the same command
     * namespace. Removing the command does not affect other command roots.
     *
     * <p>The scope owns the registration, not the object. Construct the instance and satisfy its
     * dependencies before calling this method; no container injection or {@code @PostConstruct}
     * runs. The instance must not already be installed.
     *
     * <p>Online players receive a command-tree refresh after the command map changes. Closing or
     * removing a command does not interrupt an invocation that already started.
     *
     * <p>Thread affinity: registration and closing the returned registration require the server
     * global thread. Command handlers run on the thread defined by their annotations and by the
     * server's command dispatch.
     *
     * @param commandInstance an annotated command instance
     * @return a registration that removes this command
     * @throws NullPointerException if {@code commandInstance} is {@code null}
     * @throws dev.akinova.zero.kernel.runtime.ZeroException if the declaration is invalid, a root
     *     conflicts, the global-thread rule is violated or the scope is closed
     */
    Registration command(Object commandInstance);

    /**
     * Transfers ownership of a closeable value to this scope. It is closed when the scope closes or
     * when the returned registration is closed, whichever happens first. A checked exception from
     * {@link AutoCloseable#close()} is wrapped in {@code ZERO-5007}.
     *
     * <p>Thread affinity: registration requires the server global thread. A scope close runs the
     * close on the global thread; closing the returned registration runs it on the caller's thread.
     *
     * @param resource the value whose close is owned by this scope
     * @return a registration that releases the value
     * @throws NullPointerException if {@code resource} is {@code null}
     * @throws dev.akinova.zero.kernel.runtime.ZeroException with {@code ZERO-5001} off the global
     *     thread or {@code ZERO-5002} when this scope is closed
     */
    Registration own(AutoCloseable resource);

    /**
     * Transfers ownership of a value to this scope with an explicit release action. The release
     * runs once, either on close of the scope or on close of the returned registration.
     *
     * <p>Thread affinity: registration requires the server global thread. A scope close runs the
     * release on the global thread; closing the returned registration runs it on the caller's
     * thread, so the caller must satisfy the resource's thread requirements.
     *
     * @param resource the value to release
     * @param release the action that releases it
     * @param <T> the value type
     * @return a registration that releases the value
     * @throws NullPointerException if an argument is {@code null}
     * @throws dev.akinova.zero.kernel.runtime.ZeroException with {@code ZERO-5001} off the global
     *     thread or {@code ZERO-5002} when this scope is closed
     */
    <T> Registration own(T resource, Consumer<? super T> release);

    /**
     * Registers a cleanup action that runs when the scope closes or the returned registration is
     * closed. Actions run in reverse registration order with the other resources.
     *
     * <p>Thread affinity: registration requires the server global thread. A scope close runs the
     * action on the global thread; closing the returned registration runs it on the caller's
     * thread.
     *
     * @param action the cleanup action
     * @return a registration that removes the cleanup action
     * @throws NullPointerException if {@code action} is {@code null}
     * @throws dev.akinova.zero.kernel.runtime.ZeroException with {@code ZERO-5001} off the global
     *     thread or {@code ZERO-5002} when this scope is closed
     */
    Registration onClose(Runnable action);

    /**
     * Closes this scope and its children, then records every cleanup failure as a warning carrying
     * {@code ZERO-5007}. Cleanup continues after a failure. Closing an already closed scope has no
     * effect. Top-level scopes are also closed by {@code Zero.close()}.
     *
     * <p>Thread affinity: the server global thread. The call fails with {@code ZERO-5001} before
     * changing state when it runs elsewhere.
     */
    @Override
    void close();

    /**
     * Closes this scope like {@link #close()} and returns the cleanup failures instead of logging
     * them. An already closed scope returns an empty list. Failures from child scopes and the owned
     * signal scope are included in close order.
     *
     * <p>Thread affinity: the server global thread. A scope close that begins on the wrong thread
     * fails with {@code ZERO-5001} before changing state.
     *
     * @return the cleanup failures in the order they happened
     */
    List<Failure> closeWithFailures();

    /**
     * A handle that removes one resource from a scope. Closing it is idempotent and detaches the
     * resource so a later scope close does not release it again.
     *
     * <p>Thread affinity: the contract of the operation that created the registration. Listener and
     * generic resource registrations may be closed on any thread; a command registration requires
     * the global thread.
     *
     * @since 0.10.0
     */
    interface Registration extends AutoCloseable {

        /**
         * Removes the resource. Idempotent; a second call has no effect.
         *
         * <p>Thread affinity: the contract of the operation that created the registration. A
         * release failure propagates to the caller.
         */
        @Override
        void close();

        /**
         * Whether this registration was released or detached. Safe from any thread.
         *
         * @return {@code true} after the first close
         */
        boolean isClosed();
    }

    /**
     * One cleanup failure collected by {@link #closeWithFailures()}.
     *
     * @param scope the diagnostic path of the scope that owned the resource
     * @param action a description of the resource or cleanup action
     * @param cause the failure
     * @since 0.10.0
     */
    record Failure(String scope, String action, Throwable cause) {}
}
