package dev.akinova.zero.api.fixtures;

import dev.akinova.zero.kernel.runtime.internal.FixtureInternal;

/** Negative fixture: another slice must not import kernel.runtime.internal. */
public final class ApiInternalLeakFixture {
    public final FixtureInternal internal = new FixtureInternal();
}
