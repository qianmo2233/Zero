package dev.akinova.zero.kernel.runtime.fixtures;

final class TrySetAccessibleFixture {
    boolean attempt() throws Exception {
        return Object.class.getDeclaredMethod("toString").trySetAccessible();
    }
}
