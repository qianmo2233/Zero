package dev.akinova.zero.bootstrap;

import dev.akinova.zero.kernel.runtime.Component;
import dev.akinova.zero.kernel.runtime.PreDestroy;
import java.util.concurrent.atomic.AtomicInteger;

/** Observes that the component cleanup ran during a shutdown-thread close. */
@Component
public final class ShutdownRecorderComponent {

    public static final AtomicInteger PRE_DESTROY = new AtomicInteger();

    @PreDestroy
    void close() {
        PRE_DESTROY.incrementAndGet();
    }
}
