package dev.akinova.zero.api.command;

import dev.akinova.zero.kernel.runtime.FixtureCycleA;

/** Negative fixture: the other half of a slice dependency cycle. */
public final class FixtureCycleB {
    public FixtureCycleA back() {
        return new FixtureCycleA();
    }
}
