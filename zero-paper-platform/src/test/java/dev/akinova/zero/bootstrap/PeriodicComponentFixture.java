package dev.akinova.zero.bootstrap;

import dev.akinova.zero.kernel.runtime.Component;
import dev.akinova.zero.kernel.runtime.Scheduled;

/** The common {@code @Scheduled(period = 20)} shape with the default zero initial delay. */
@Component
public final class PeriodicComponentFixture {

    @Scheduled(period = 20)
    void tick() {}
}
