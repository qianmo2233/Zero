package dev.akinova.zero.bootstrap;

import dev.akinova.zero.api.runtime.scope.ZeroScope;
import dev.akinova.zero.kernel.runtime.Component;
import dev.akinova.zero.kernel.runtime.PlayerCache;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** A player cache whose values are scopes that must be closed on the global thread. */
@Component
public final class PlayerScopeCacheComponent {

    public static volatile PlayerScopeCacheComponent INSTANCE;

    @PlayerCache public final Map<UUID, ZeroScope> sessions = new ConcurrentHashMap<>();

    public PlayerScopeCacheComponent() {
        INSTANCE = this;
    }
}
