package dev.akinova.zero.testfixtures.steered;

import dev.akinova.zero.kernel.runtime.Component;
import dev.akinova.zero.kernel.runtime.Scheduled;

/** A component whose delay and period both come from providers. */
@Component
public final class FullySteeredScheduled {

    @Scheduled(periodKey = "steered.period", delayKey = "steered.delay")
    void tick() {}
}
