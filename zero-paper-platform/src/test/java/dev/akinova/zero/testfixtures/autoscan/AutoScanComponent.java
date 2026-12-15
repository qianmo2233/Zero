package dev.akinova.zero.testfixtures.autoscan;

import dev.akinova.zero.kernel.runtime.Component;
import dev.akinova.zero.kernel.runtime.PostConstruct;
import dev.akinova.zero.kernel.runtime.PreDestroy;
import java.util.concurrent.atomic.AtomicInteger;

/** A component that only the default package scan can discover. */
@Component
public final class AutoScanComponent {

    public static final AtomicInteger INITIALISED = new AtomicInteger();
    public static final AtomicInteger DESTROYED = new AtomicInteger();

    @PostConstruct
    void init() {
        INITIALISED.incrementAndGet();
    }

    @PreDestroy
    void destroy() {
        DESTROYED.incrementAndGet();
    }
}
