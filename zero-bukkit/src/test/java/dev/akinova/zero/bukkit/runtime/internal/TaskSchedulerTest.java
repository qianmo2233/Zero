package dev.akinova.zero.bukkit.runtime.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.akinova.zero.api.runtime.Ticks;
import dev.akinova.zero.kernel.runtime.spi.RuntimeBackend;
import dev.akinova.zero.kernel.runtime.spi.TaskHandle;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;

class TaskSchedulerTest {

    private final FakeBackend backend = new FakeBackend();
    private final TaskScheduler scheduler = new TaskScheduler(backend);

    @Test
    void runLaterDelegatesDelayAndThread() {
        scheduler.runLater(Ticks.of(5), () -> {});

        FakeTask task = backend.last();
        assertThat(task.delay).isEqualTo(5);
        assertThat(task.period).isZero();
        assertThat(task.async).isFalse();
    }

    @Test
    void runRepeatingPassesItsOwnHandle() {
        AtomicInteger runs = new AtomicInteger();
        TaskHandle handle =
                scheduler.runRepeating(
                        Ticks.of(1),
                        Ticks.of(20),
                        task -> {
                            runs.incrementAndGet();
                            task.cancel();
                        });

        backend.last().run();
        assertThat(runs).hasValue(1);
        assertThat(handle.isCancelled()).isTrue();
    }

    @Test
    void asyncTasksUseTheAsyncFlag() {
        scheduler.runAsync(() -> {});
        assertThat(backend.last().async).isTrue();

        scheduler.runAsyncRepeating(Ticks.of(1), Ticks.of(20), task -> {});
        assertThat(backend.last().async).isTrue();
    }

    @Test
    void syncSchedulesImmediatelyOnTheGlobalThread() {
        TaskHandle sync = scheduler.sync(() -> {});
        assertThat(sync).isNotNull();
        FakeTask task = backend.last();
        assertThat(task.delay).isZero();
        assertThat(task.async).isFalse();
    }

    @Test
    void closeCancelsOwnedTasksAndRejectsNewWork() {
        TaskHandle later = scheduler.runLater(Ticks.of(5), () -> {});
        TaskHandle repeating = scheduler.runAsyncRepeating(Ticks.of(1), Ticks.of(20), task -> {});
        scheduler.close();

        assertThat(later.isCancelled()).isTrue();
        assertThat(repeating.isCancelled()).isTrue();
        assertThatThrownBy(() -> scheduler.runLater(Ticks.of(1), () -> {}))
                .isInstanceOf(dev.akinova.zero.kernel.runtime.ZeroException.class);
    }

    @Test
    void cancelledTasksAreRemovedFromTheTrackingSet() throws ReflectiveOperationException {
        TaskHandle oneShot = scheduler.runLater(Ticks.of(100), () -> {});
        TaskHandle repeating = scheduler.runRepeating(Ticks.of(1), Ticks.of(20), task -> {});
        assertThat(trackedTaskCount()).isEqualTo(2);

        oneShot.cancel();
        repeating.cancel();

        assertThat(oneShot.isCancelled()).isTrue();
        assertThat(repeating.isCancelled()).isTrue();
        assertThat(trackedTaskCount()).isZero();
    }

    @Test
    void aScheduleRacingCloseIsCancelledAndNeverRuns() throws Exception {
        BlockingBackend blocking = new BlockingBackend();
        TaskScheduler racing = new TaskScheduler(blocking);
        AtomicInteger runs = new AtomicInteger();
        Thread scheduling =
                new Thread(
                        () -> racing.runLater(Ticks.of(1), runs::incrementAndGet),
                        "racing-schedule");
        scheduling.start();
        assertThat(blocking.entered.await(5, TimeUnit.SECONDS)).isTrue();

        racing.close();
        blocking.release.countDown();
        scheduling.join(5_000);

        assertThat(scheduling.isAlive()).isFalse();
        assertThat(blocking.action).isNotNull();
        blocking.action.run();
        assertThat(runs).hasValue(0);
    }

    @Test
    void aShimWhoseTaskStateIsUnimplementedDoesNotBreakRepeatingTasks() {
        ShimBackend shim = new ShimBackend();
        TaskScheduler tolerant = new TaskScheduler(shim);
        AtomicInteger runs = new AtomicInteger();

        TaskHandle handle =
                tolerant.runRepeating(Ticks.of(1), Ticks.of(1), task -> runs.incrementAndGet());
        shim.lastAction().run();
        shim.lastAction().run();
        tolerant.close();

        assertThat(runs).hasValue(2);
        assertThat(handle.isCancelled()).isTrue();
    }

    private int trackedTaskCount() throws ReflectiveOperationException {
        Field tasks = TaskScheduler.class.getDeclaredField("tasks");
        tasks.setAccessible(true);
        return ((Collection<?>) tasks.get(scheduler)).size();
    }

    @Test
    void repeatingPeriodMustBePositive() {
        assertThatThrownBy(() -> scheduler.runRepeating(Ticks.zero(), Ticks.zero(), task -> {}))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () -> scheduler.runAsyncRepeating(Ticks.zero(), Ticks.zero(), task -> {}))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static final class BlockingBackend implements RuntimeBackend {

        private final CountDownLatch entered = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);
        private volatile Runnable action;

        @Override
        public Logger logger() {
            return Logger.getLogger("test");
        }

        @Override
        public boolean isGlobalThread() {
            return true;
        }

        @Override
        public TaskHandle schedule(
                long delayTicks, long periodTicks, boolean async, Runnable scheduled) {
            action = scheduled;
            entered.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("test did not release the backend");
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(interrupted);
            }
            return new ShimTask();
        }

        @Override
        public void registerListener(Object listener) {}

        @Override
        public void unregisterListener(Object listener) {}
    }

    private static final class ShimBackend implements RuntimeBackend {

        private final List<Runnable> actions = new ArrayList<>();

        @Override
        public Logger logger() {
            return Logger.getLogger("test");
        }

        @Override
        public boolean isGlobalThread() {
            return true;
        }

        @Override
        public TaskHandle schedule(
                long delayTicks, long periodTicks, boolean async, Runnable action) {
            actions.add(action);
            return new ShimTask();
        }

        @Override
        public void registerListener(Object listener) {}

        @Override
        public void unregisterListener(Object listener) {}

        private Runnable lastAction() {
            return actions.get(actions.size() - 1);
        }
    }

    /** A shim whose cancellation state is unimplemented, like a partial test-server mock. */
    private static final class ShimTask implements TaskHandle {

        @Override
        public void cancel() {
            throw new UnsupportedOperationException("cancel");
        }

        @Override
        public boolean isCancelled() {
            throw new UnsupportedOperationException("isCancelled");
        }
    }

    private static final class FakeBackend implements RuntimeBackend {

        private final List<FakeTask> tasks = new ArrayList<>();

        @Override
        public Logger logger() {
            return Logger.getLogger("test");
        }

        @Override
        public boolean isGlobalThread() {
            return true;
        }

        @Override
        public TaskHandle schedule(
                long delayTicks, long periodTicks, boolean async, Runnable action) {
            FakeTask task = new FakeTask(delayTicks, periodTicks, async, action);
            tasks.add(task);
            return task;
        }

        @Override
        public void registerListener(Object listener) {}

        @Override
        public void unregisterListener(Object listener) {}

        private FakeTask last() {
            return tasks.get(tasks.size() - 1);
        }
    }

    private static final class FakeTask implements TaskHandle {

        private final long delay;
        private final long period;
        private final boolean async;
        private final Runnable action;
        private boolean cancelled;

        private FakeTask(long delay, long period, boolean async, Runnable action) {
            this.delay = delay;
            this.period = period;
            this.async = async;
            this.action = action;
        }

        private void run() {
            if (!cancelled) {
                action.run();
            }
        }

        @Override
        public void cancel() {
            cancelled = true;
        }

        @Override
        public boolean isCancelled() {
            return cancelled;
        }
    }
}
