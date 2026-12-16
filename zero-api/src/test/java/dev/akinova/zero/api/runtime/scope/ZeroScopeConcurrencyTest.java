package dev.akinova.zero.api.runtime.scope;

import static org.assertj.core.api.Assertions.assertThat;

import dev.akinova.zero.api.runtime.Scheduler;
import dev.akinova.zero.api.runtime.Ticks;
import dev.akinova.zero.api.runtime.scope.internal.ScopeRuntime;
import dev.akinova.zero.api.runtime.signal.SignalScope;
import dev.akinova.zero.kernel.runtime.spi.TaskHandle;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;

/** Close and task registration may originate on different threads. */
class ZeroScopeConcurrencyTest {

    @Test
    void aTaskRegisteredWhileCloseIsInFlightIsCancelledWithoutStarting() throws Exception {
        CountDownLatch scheduling = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        BlockingScheduler scheduler = new BlockingScheduler(scheduling, release);
        Logger logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        SignalScope rootSignals = SignalScope.create(() -> true, failure -> {});
        ScopeRuntime runtime =
                new ScopeRuntime(
                        () -> true,
                        logger,
                        scheduler,
                        () -> {
                            throw new AssertionError("no listener expected");
                        },
                        () -> rootSignals,
                        command -> () -> {});
        try {
            ZeroScope scope = runtime.open("race");
            AtomicInteger runs = new AtomicInteger();
            AtomicReference<TaskHandle> returned = new AtomicReference<>();
            AtomicReference<Throwable> failure = new AtomicReference<>();
            Thread thread =
                    new Thread(
                            () -> {
                                try {
                                    returned.set(
                                            scope.scheduler()
                                                    .runLater(
                                                            Ticks.of(1),
                                                            () -> runs.incrementAndGet()));
                                } catch (Throwable thrown) {
                                    failure.set(thrown);
                                }
                            },
                            "scope-task-race");
            thread.start();
            assertThat(scheduling.await(5, TimeUnit.SECONDS)).isTrue();

            scope.close();
            assertThat(scope.isClosed()).isTrue();

            release.countDown();
            thread.join(5_000);
            assertThat(thread.isAlive()).isFalse();
            assertThat(failure.get()).isNull();
            assertThat(runs).hasValue(0);
            assertThat(returned.get()).isNotNull();
            assertThat(returned.get().isCancelled()).isTrue();
            assertThat(scheduler.cancels).hasValue(1);

            scheduler.lateCallback.run();
            assertThat(runs).hasValue(0);
        } finally {
            release.countDown();
            runtime.closeAll();
            rootSignals.close();
        }
    }

    private static final class BlockingScheduler implements Scheduler {

        private final CountDownLatch scheduling;
        private final CountDownLatch release;
        private final AtomicInteger cancels = new AtomicInteger();
        private volatile Runnable lateCallback = () -> {};

        private BlockingScheduler(CountDownLatch scheduling, CountDownLatch release) {
            this.scheduling = scheduling;
            this.release = release;
        }

        @Override
        public TaskHandle runLater(Ticks delay, Runnable action) {
            lateCallback = action;
            scheduling.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("test did not release the scheduler");
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(interrupted);
            }
            return new Handle(cancels);
        }

        @Override
        public TaskHandle runRepeating(Ticks delay, Ticks period, Consumer<TaskHandle> action) {
            throw new UnsupportedOperationException();
        }

        @Override
        public TaskHandle runAsync(Runnable action) {
            throw new UnsupportedOperationException();
        }

        @Override
        public TaskHandle runAsyncRepeating(
                Ticks delay, Ticks period, Consumer<TaskHandle> action) {
            throw new UnsupportedOperationException();
        }

        @Override
        public TaskHandle sync(Runnable action) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class Handle implements TaskHandle {

        private final AtomicInteger cancels;
        private boolean cancelled;

        private Handle(AtomicInteger cancels) {
            this.cancels = cancels;
        }

        @Override
        public void cancel() {
            cancelled = true;
            cancels.incrementAndGet();
        }

        @Override
        public boolean isCancelled() {
            return cancelled;
        }
    }
}
