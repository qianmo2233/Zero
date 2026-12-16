/**
 * Resource scopes for listeners, scheduled tasks, commands, closeable values and child scopes.
 *
 * <p>{@link dev.akinova.zero.api.runtime.scope.ZeroScope} is a lifetime owner obtained from {@code
 * Zero.scope()} or as a child of another scope. Register a listener, a task, a command or a
 * closeable resource once; closing the scope removes all of them in reverse order after closing its
 * children. Closing a child does not affect its parent. This complements the container, which
 * manages plugin-lifetime components, and the signal scope, which manages observable state.
 *
 * <p>Audience: plugin authors.
 *
 * <p>Lifecycle: a top-level scope is owned by {@code Zero} and closed when it closes; a child is
 * owned by its parent. Closing a scope is final, and no registration survives a completed close.
 *
 * <p>Thread affinity: scope structure, registrations and closing require the server global thread;
 * task scheduling follows {@code Scheduler}, and callbacks run on their event, command or task
 * thread. The {@code SignalScope} owned by a scope follows the signal API's global-thread rule.
 * Folia callers hand a close to the global context explicitly instead of blocking a region thread.
 *
 * <p>API status: experimental
 *
 * @since 0.10.0
 */
package dev.akinova.zero.api.runtime.scope;
