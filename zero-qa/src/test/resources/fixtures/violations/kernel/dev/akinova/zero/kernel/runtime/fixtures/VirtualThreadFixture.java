package dev.akinova.zero.kernel.runtime.fixtures;

final class VirtualThreadFixture {
    void run() {
        Thread.ofVirtual().start(() -> {});
    }
}
