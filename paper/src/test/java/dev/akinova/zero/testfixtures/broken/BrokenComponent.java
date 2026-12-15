package dev.akinova.zero.testfixtures.broken;

import dev.akinova.zero.kernel.runtime.Component;

@Component
public final class BrokenComponent {

    public BrokenComponent(MissingDependency missing) {}
}
