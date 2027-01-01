package dev.akinova.zero.kernel.runtime.fixtures;

final class ThreadFixture {
    void run() {
        new Thread(() -> {}).start();
    }
}
