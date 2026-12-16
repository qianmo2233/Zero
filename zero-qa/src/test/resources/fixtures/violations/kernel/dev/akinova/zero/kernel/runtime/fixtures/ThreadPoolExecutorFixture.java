package dev.akinova.zero.kernel.runtime.fixtures;

import java.util.concurrent.ThreadPoolExecutor;

final class ThreadPoolExecutorFixture {
    Object create() {
        return new ThreadPoolExecutor(1, 1, 0L, null, null);
    }
}
