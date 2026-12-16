package dev.akinova.zero.bootstrap;

import dev.akinova.zero.kernel.runtime.PostConstruct;
import java.util.concurrent.atomic.AtomicInteger;

/** Superclass lifecycle callback that a component subclass re-annotates. */
public class BaseLifecycleComponent {

    public static final AtomicInteger RUNS = new AtomicInteger();

    @PostConstruct
    void init() {
        RUNS.incrementAndGet();
    }
}
