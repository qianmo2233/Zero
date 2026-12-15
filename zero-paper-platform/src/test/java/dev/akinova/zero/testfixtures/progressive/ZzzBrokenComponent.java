package dev.akinova.zero.testfixtures.progressive;

import dev.akinova.zero.kernel.runtime.Component;

/** Fails activation because its dependency is not a component. */
@Component
public final class ZzzBrokenComponent {

    public ZzzBrokenComponent(MissingDependency missing) {}
}
