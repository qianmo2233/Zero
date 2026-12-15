package dev.akinova.zero.kernel.fixtures;

final class ThreadFixture {
    void run() {
        new Thread(() -> {}).start();
    }
}
