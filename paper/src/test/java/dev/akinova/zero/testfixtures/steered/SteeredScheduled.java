package dev.akinova.zero.testfixtures.steered;

import dev.akinova.zero.kernel.runtime.Component;
import dev.akinova.zero.kernel.runtime.Scheduled;

/** A component whose period comes from a provider registered through the builder. */
@Component
public final class SteeredScheduled {

    @Scheduled(periodKey = "steered.period")
    void tick() {}
}
