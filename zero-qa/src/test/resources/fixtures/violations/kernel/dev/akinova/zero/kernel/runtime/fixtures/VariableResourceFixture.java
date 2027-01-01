package dev.akinova.zero.kernel.runtime.fixtures;

final class VariableResourceFixture {
    Object load(String path) {
        return getClass().getResource(path);
    }
}
