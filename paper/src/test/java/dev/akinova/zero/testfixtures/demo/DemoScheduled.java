package dev.akinova.zero.testfixtures.demo;

import dev.akinova.zero.kernel.runtime.Component;
import dev.akinova.zero.kernel.runtime.Scheduled;
import java.util.concurrent.atomic.AtomicInteger;

@Component
public final class DemoScheduled {

    public static final AtomicInteger RUNS = new AtomicInteger();

    @Scheduled(delay = 0, period = 1)
    void tick() {
        RUNS.incrementAndGet();
    }
}
