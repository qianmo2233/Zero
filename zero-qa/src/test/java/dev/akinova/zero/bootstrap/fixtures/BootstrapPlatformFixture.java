package dev.akinova.zero.bootstrap.fixtures;

import dev.akinova.zero.platform.paper.PaperPlatform;

/** Negative fixture: the composition root must not import an implementation module. */
public final class BootstrapPlatformFixture {

    public Class<?> implementation() {
        return PaperPlatform.class;
    }
}
