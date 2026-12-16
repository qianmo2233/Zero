package dev.akinova.zero.kernel.runtime.fixtures;

import java.util.concurrent.CompletableFuture;

final class CompletableFutureAsyncFixture {
    CompletableFuture<String> start() {
        return CompletableFuture.supplyAsync(() -> "async");
    }
}
