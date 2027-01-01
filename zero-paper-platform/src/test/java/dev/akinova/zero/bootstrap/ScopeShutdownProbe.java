package dev.akinova.zero.bootstrap;

import dev.akinova.zero.kernel.runtime.Component;
import dev.akinova.zero.kernel.runtime.PreDestroy;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** A top-level component used to observe the order of shutdown callbacks. */
@Component
public final class ScopeShutdownProbe {

    static final List<String> EVENTS = new CopyOnWriteArrayList<>();

    @PreDestroy
    void close() {
        EVENTS.add("component");
    }
}
