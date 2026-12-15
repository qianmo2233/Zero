package dev.akinova.zero.kernel.fixtures;

final class RelativeResourceFixture {
    Object load() {
        return getClass().getResource("relative.yml");
    }
}
