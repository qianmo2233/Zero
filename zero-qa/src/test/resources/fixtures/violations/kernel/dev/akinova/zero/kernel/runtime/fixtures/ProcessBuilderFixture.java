package dev.akinova.zero.kernel.runtime.fixtures;

final class ProcessBuilderFixture {
    Process start() throws Exception {
        return new ProcessBuilder("id").start();
    }
}
