package dev.akinova.zero.kernel.runtime;

import dev.akinova.zero.api.command.FixtureCycleB;

/** Negative fixture: one half of a slice dependency cycle. */
public final class FixtureCycleA {
    public FixtureCycleB next() {
        return new FixtureCycleB();
    }
}
