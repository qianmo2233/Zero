package dev.akinova.zero.kernel.runtime.fixtures;

final class RelativeResourceFixture {
    Object load() {
        return getClass().getResource("relative.yml");
    }
}
