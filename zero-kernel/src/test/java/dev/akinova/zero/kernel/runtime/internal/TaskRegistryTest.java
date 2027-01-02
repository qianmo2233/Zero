package dev.akinova.zero.kernel.runtime.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import dev.akinova.zero.kernel.runtime.spi.TaskHandle;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class TaskRegistryTest {

    @Test
    void oneOwnerClosingCannotCancelAnotherOwnersTasks() {
        var scheduler = new TaskRegistry("scheduler");
        var executions = new TaskRegistry("execution service");
        var finished =
                scheduler.register(
                        () -> {
                            throw new AssertionError("natural completion");
                        });
        var pending = scheduler.register(null);
        var other = executions.register(null);
        assertThat(scheduler.size()).isEqualTo(2);
        finished.finish();
        finished.cancel();
        assertThat(scheduler.size()).isOne();
        scheduler.close();
        scheduler.close();
        assertThat(pending.isCancelled()).isTrue();
        assertThat(other.isCancelled()).isFalse();
        assertThat(scheduler.size()).isZero();
        assertThatThrownBy(() -> scheduler.register(null))
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.LIFECYCLE_CLOSED));
        other.cancel();
        assertThat(executions.size()).isZero();
    }

    @Test
    void delegateArrivingAfterCloseIsCancelledExactlyOnce() {
        var owner = new TaskRegistry("test");
        var callbacks = new AtomicInteger();
        var task = owner.register(callbacks::incrementAndGet);
        var delegate = new Delegate();
        owner.close();
        task.attach(delegate);
        task.cancel();
        task.finish();
        assertThat(callbacks).hasValue(1);
        assertThat(delegate.cancellations).hasValue(1);
    }

    @Test
    void unsupportedHandlesAndFailingHooksCannotStopCleanup() {
        var owner = new TaskRegistry("test");
        var task =
                owner.register(
                        () -> {
                            throw new IllegalStateException();
                        });
        task.attach(
                new TaskHandle() {
                    public void cancel() {
                        throw new UnsupportedOperationException();
                    }

                    public boolean isCancelled() {
                        throw new UnsupportedOperationException();
                    }
                });
        assertThat(task.isCancelled()).isFalse();
        var other = owner.register(null);
        other.attach(null);
        owner.close();
        assertThat(task.isCancelled()).isTrue();
        assertThat(other.isCancelled()).isTrue();
    }

    @Test
    void cancellationAndRetirementRaceWithCloseAndCompletion() throws Exception {
        try (var workers = Executors.newFixedThreadPool(3)) {
            for (int i = 0; i < 100; i++) {
                var owner = new TaskRegistry("test");
                var calls = new AtomicInteger();
                var task = owner.register(calls::incrementAndGet);
                var delegate = new Delegate();
                task.attach(delegate);
                boolean finish = i % 2 == 0;
                var gate = new CyclicBarrier(3);
                var first =
                        workers.submit(
                                () -> {
                                    gate.await(5, TimeUnit.SECONDS);
                                    task.cancel();
                                    return null;
                                });
                var second =
                        workers.submit(
                                () -> {
                                    gate.await(5, TimeUnit.SECONDS);
                                    owner.close();
                                    return null;
                                });
                var third =
                        workers.submit(
                                () -> {
                                    gate.await(5, TimeUnit.SECONDS);
                                    if (finish) task.finish();
                                    else task.cancel();
                                    return null;
                                });
                first.get(5, TimeUnit.SECONDS);
                second.get(5, TimeUnit.SECONDS);
                third.get(5, TimeUnit.SECONDS);
                assertThat(owner.size()).isZero();
                assertThat(calls).hasValue(task.isCancelled() ? 1 : 0);
                assertThat(delegate.cancellations).hasValue(calls.get());
                if (!finish) assertThat(calls).hasValue(1);
            }
        }
    }

    private static final class Delegate implements TaskHandle {
        private final AtomicInteger cancellations = new AtomicInteger();

        public void cancel() {
            cancellations.incrementAndGet();
        }

        public boolean isCancelled() {
            return cancellations.get() > 0;
        }
    }
}
