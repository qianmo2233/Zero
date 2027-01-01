package dev.akinova.zero.bootstrap;

import dev.akinova.zero.kernel.runtime.Component;
import dev.akinova.zero.kernel.runtime.PostConstruct;

/** A subclass that re-annotates an inherited lifecycle callback; it must run exactly once. */
@Component
public final class OverridingLifecycleComponent extends BaseLifecycleComponent {

    @Override
    @PostConstruct
    void init() {
        RUNS.incrementAndGet();
    }
}
