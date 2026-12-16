package dev.akinova.zero.kernel.runtime.fixtures;

final class ThreadLocalFixture {
    private final ThreadLocal<String> value = new ThreadLocal<>();
}
