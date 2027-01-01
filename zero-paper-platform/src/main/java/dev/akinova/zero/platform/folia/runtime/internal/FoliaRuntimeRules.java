package dev.akinova.zero.platform.folia.runtime.internal;

import org.bukkit.Server;

/**
 * Folia scheduling and thread rules that the runtime port applies at the platform boundary.
 *
 * <p>{@code GlobalRegionScheduler.runAtFixedRate} rejects a non-positive initial delay. The runtime
 * port expresses "start on the next tick" as delay zero, so the Folia adapter normalises zero to
 * one tick. Folia's async scheduler accepts zero and is left unchanged.
 *
 * <p>During server shutdown Folia disables plugins on a dedicated shutdown thread instead of the
 * global tick thread. {@link Server#isStopping()} is the dedicated server probe for that context:
 * cleanup is allowed there, while an explicit off-thread close during normal operation is still
 * rejected.
 *
 * <p>Folia also enables plugins on the server startup thread, which is not the global tick thread
 * and is not stopping. {@link FoliaRuntimeBackend} captures that thread when the platform is
 * constructed during {@code onEnable} and accepts it as an activation context only; region and
 * async threads stay rejected. {@link Server#isPrimaryThread()} is not used because Folia region
 * tick threads also report {@code true} there.
 *
 * <p>Implementation package. It is public so the Folia platform adapter and its tests can use it;
 * it is not part of the public contract.
 *
 * @since 0.10.0
 */
public final class FoliaRuntimeRules {

    /** One tick is the smallest positive initial delay Folia accepts for a repeating task. */
    public static final long MINIMUM_REPEATING_DELAY_TICKS = 1L;

    private FoliaRuntimeRules() {}

    /**
     * Returns whether the calling thread may perform global-thread work: the global tick thread, or
     * any thread while the server is stopping.
     *
     * @param server the running server
     * @return {@code true} on the global tick thread or during server shutdown
     */
    public static boolean isGlobalOrShutdownThread(Server server) {
        if (server.isGlobalTickThread()) {
            return true;
        }
        try {
            return server.isStopping();
        } catch (RuntimeException unsupported) {
            // Test servers may leave isStopping() unimplemented; only the global tick thread
            // counts.
            return false;
        }
    }

    /**
     * Normalises the initial delay of a global repeating task to Folia's accepted range.
     *
     * @param delayTicks the requested delay in ticks; zero or negative means "next tick"
     * @return a positive delay in ticks
     */
    public static long repeatingInitialDelay(long delayTicks) {
        return delayTicks <= 0 ? MINIMUM_REPEATING_DELAY_TICKS : delayTicks;
    }
}
