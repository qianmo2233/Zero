/**
 * The selection API: lazy, typed queries over live server objects, plus live handles for one
 * object.
 *
 * <p>{@link dev.akinova.zero.api.runtime.selection.SelectionService} is the entry point. It is
 * obtained from {@link dev.akinova.zero.Zero#selection()} and is injected into components, so no
 * code needs a static factory. The service returns {@link
 * dev.akinova.zero.api.runtime.selection.LiveSelection} instances, which re-query on every terminal
 * operation on the server global thread. {@link
 * dev.akinova.zero.api.runtime.selection.Selection#snapshot()} freezes membership only. Elements
 * remain live server objects. Copy any values a worker needs before dispatching it.
 *
 * <p>{@link dev.akinova.zero.api.runtime.selection.PlayerHandle} and {@link
 * dev.akinova.zero.api.runtime.selection.EntityHandle} are separate from selections: they are live
 * references resolved by UUID on every access.
 *
 * <p>Audience: plugin authors. Lifecycle: owned by one {@code Zero} instance and valid while that
 * instance is running; nothing is registered or closed. Thread affinity: factory methods are safe
 * on any thread; live evaluations require the server global thread and throw a {@link
 * dev.akinova.zero.kernel.runtime.ZeroException} with {@code ZERO-5005} otherwise; snapshots and
 * single selections may be read on any thread. API status: experimental.
 *
 * @since 0.6.0
 */
package dev.akinova.zero.api.runtime.selection;
