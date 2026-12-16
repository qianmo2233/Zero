package dev.akinova.zero.kernel.runtime.fixtures;

final class InheritableThreadLocalFixture {
    private final InheritableThreadLocal<String> value = new InheritableThreadLocal<>();
}
