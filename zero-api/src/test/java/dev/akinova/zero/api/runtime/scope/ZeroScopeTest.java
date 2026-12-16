package dev.akinova.zero.api.runtime.scope;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.akinova.zero.api.runtime.Scheduler;
import dev.akinova.zero.api.runtime.Ticks;
import dev.akinova.zero.api.runtime.scope.ScopeTestSupport.CapturingHandler;
import dev.akinova.zero.api.runtime.scope.ScopeTestSupport.ProbeEvent;
import dev.akinova.zero.api.runtime.scope.ScopeTestSupport.RecordingRegistrar;
import dev.akinova.zero.api.runtime.scope.ScopeTestSupport.RecordingScheduler;
import dev.akinova.zero.api.runtime.scope.ScopeTestSupport.ScheduledTask;
import dev.akinova.zero.api.runtime.scope.internal.ScopeRuntime;
import dev.akinova.zero.api.runtime.signal.Signal;
import dev.akinova.zero.api.runtime.signal.SignalScope;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import dev.akinova.zero.kernel.runtime.spi.TaskHandle;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;
import org.bukkit.event.EventPriority;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Lifecycle, ownership, failure and thread contracts of a resource scope. */
class ZeroScopeTest {

    private final boolean[] global = {true};
    private final List<Throwable> signalFailures = new ArrayList<>();
    private final List<Object> boundCommands = new ArrayList<>();
    private final List<Object> unboundCommands = new ArrayList<>();

    private CapturingHandler logs;
    private RecordingRegistrar registrar;
    private RecordingScheduler scheduler;
    private SignalScope rootSignals;
    private ScopeRuntime runtime;

    @BeforeEach
    void setUp() {
        Logger logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        logs = new CapturingHandler();
        logger.addHandler(logs);
        registrar = new RecordingRegistrar();
        scheduler = new RecordingScheduler();
        rootSignals = SignalScope.create(() -> global[0], signalFailures::add);
        runtime =
                new ScopeRuntime(
                        () -> global[0],
                        logger,
                        scheduler,
                        () -> registrar,
                        () -> rootSignals,
                        command -> {
                            boundCommands.add(command);
                            return () -> unboundCommands.add(command);
                        });
    }

    @AfterEach
    void tearDown() {
        global[0] = true;
        runtime.closeAll();
        rootSignals.close();
    }

    @Test
    void parentClosesChildrenAndResourcesInReverseOrder() {
        ZeroScope parent = runtime.open("game");
        List<String> order = new ArrayList<>();
        parent.signals().onClose(() -> order.add("parent-signal"));
        parent.onClose(() -> order.add("parent-first"));
        parent.own("resource", value -> order.add(value));
        ZeroScope child = parent.child("match");
        child.onClose(() -> order.add("child-callback"));
        child.signals().onClose(() -> order.add("child-signal"));
        parent.onClose(() -> order.add("parent-last"));

        parent.close();

        assertThat(order)
                .containsExactly(
                        "child-callback",
                        "child-signal",
                        "parent-last",
                        "resource",
                        "parent-first",
                        "parent-signal");
        assertThat(parent.isClosed()).isTrue();
        assertThat(child.isClosed()).isTrue();
    }

    @Test
    void closingAChildLeavesTheParentAndItsSignalsAlive() {
        ZeroScope parent = runtime.open("game");
        Signal<Integer> parentScore = parent.signals().state(1);
        ZeroScope child = parent.child("match");
        Signal<Integer> childScore = child.signals().state(2);
        assertThat(child.signals()).isSameAs(child.signals());
        assertThat(child.signals()).isNotSameAs(parent.signals());

        child.close();

        assertThat(child.isClosed()).isTrue();
        assertThat(parent.isClosed()).isFalse();
        assertThat(parentScore.get()).isEqualTo(1);
        assertThatThrownBy(childScore::get)
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        failure -> assertThat(failure.code()).isEqualTo(ErrorCode.SIGNAL_DISPOSED));

        parent.close();
        assertThatThrownBy(parentScore::get)
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        failure -> assertThat(failure.code()).isEqualTo(ErrorCode.SIGNAL_DISPOSED));
    }

    @Test
    void runtimeClosesTopLevelScopesInReverseCreationOrder() {
        ZeroScope first = runtime.open("first");
        ZeroScope second = runtime.open();
        List<String> order = new ArrayList<>();
        first.onClose(() -> order.add("first"));
        second.onClose(() -> order.add("second"));

        assertThat(runtime.closeAll()).isEmpty();

        assertThat(order).containsExactly("second", "first");
        assertThat(first.isClosed()).isTrue();
        assertThat(second.isClosed()).isTrue();
        assertThat(runtime.closeAll()).isEmpty();
        assertThatThrownBy(runtime::open)
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        failure ->
                                assertThat(failure.code()).isEqualTo(ErrorCode.LIFECYCLE_CLOSED));
    }

    @Test
    void individualReleaseDetachesAndRunsOnce() {
        ZeroScope scope = runtime.open("owned");
        AtomicInteger releases = new AtomicInteger();
        ZeroScope.Registration registration =
                scope.own("value", value -> releases.incrementAndGet());

        registration.close();
        registration.close();
        assertThat(registration.isClosed()).isTrue();
        assertThat(releases).hasValue(1);

        scope.close();
        assertThat(releases).hasValue(1);
    }

    @Test
    void failuresAreIsolatedCollectedAndCarryTheirScopePath() {
        ZeroScope parent = runtime.open("game");
        ZeroScope child = parent.child("match");
        List<String> released = new ArrayList<>();
        child.onClose(
                () -> {
                    throw new IllegalStateException("child failed");
                });
        parent.onClose(
                () -> {
                    throw new IllegalArgumentException("parent failed");
                });
        parent.onClose(() -> released.add("still runs"));

        List<ZeroScope.Failure> failures = parent.closeWithFailures();

        assertThat(released).containsExactly("still runs");
        assertThat(failures).hasSize(2);
        assertThat(failures.get(0).scope()).isEqualTo("game/match");
        assertThat(failures.get(0).cause()).isInstanceOf(IllegalStateException.class);
        assertThat(failures.get(1).scope()).isEqualTo("game");
        assertThat(failures.get(1).cause()).isInstanceOf(IllegalArgumentException.class);
        assertThat(parent.isClosed()).isTrue();
        assertThat(child.isClosed()).isTrue();
    }

    @Test
    void closeLogsCleanupFailuresWithTheScopeCode() {
        ZeroScope scope = runtime.open("logging");
        scope.onClose(
                () -> {
                    throw new IllegalStateException("boom");
                });

        scope.close();

        assertThat(logs.records).hasSize(1);
        assertThat(logs.records.get(0).getLevel().getName()).isEqualTo("WARNING");
        assertThat(logs.records.get(0).getMessage())
                .contains("ZERO-5007")
                .contains("logging")
                .contains("close callback #1");
        assertThat(logs.records.get(0).getThrown()).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aCheckedAutoCloseableFailureIsWrappedAndStillDetaches() {
        ZeroScope scope = runtime.open("checked");
        AutoCloseable broken =
                () -> {
                    throw new Exception("checked failure");
                };
        ZeroScope.Registration registration = scope.own(broken);

        assertThatThrownBy(registration::close)
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        failure -> {
                            assertThat(failure.code()).isEqualTo(ErrorCode.SCOPE_CLEANUP_FAILED);
                            assertThat(failure.getCause()).isInstanceOf(Exception.class);
                        });
        assertThat(registration.isClosed()).isTrue();
        assertThat(scope.closeWithFailures()).isEmpty();
    }

    @Test
    void scopeOperationsAndCloseRequireTheGlobalThread() {
        ZeroScope scope = runtime.open("threaded");
        AtomicInteger releases = new AtomicInteger();
        scope.own("value", value -> releases.incrementAndGet());
        global[0] = false;

        assertThatThrownBy(scope::close)
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        failure ->
                                assertThat(failure.code())
                                        .isEqualTo(ErrorCode.LIFECYCLE_OFF_THREAD));
        assertThatThrownBy(runtime::open)
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        failure ->
                                assertThat(failure.code())
                                        .isEqualTo(ErrorCode.LIFECYCLE_OFF_THREAD));
        assertThat(scope.isClosed()).isFalse();
        assertThat(releases).hasValue(0);

        global[0] = true;
        scope.close();
        assertThat(releases).hasValue(1);
    }

    @Test
    void aClosedScopeRejectsNewWork() {
        ZeroScope scope = runtime.open("closed");
        scope.close();
        AutoCloseable resource = () -> {};

        assertCode(() -> scope.child("child"), ErrorCode.LIFECYCLE_CLOSED);
        assertCode(scope::child, ErrorCode.LIFECYCLE_CLOSED);
        assertCode(scope::signals, ErrorCode.LIFECYCLE_CLOSED);
        assertCode(scope::scheduler, ErrorCode.LIFECYCLE_CLOSED);
        assertCode(() -> scope.listen(ProbeEvent.class, event -> {}), ErrorCode.LIFECYCLE_CLOSED);
        assertCode(() -> scope.command(new Object()), ErrorCode.LIFECYCLE_CLOSED);
        assertCode(() -> scope.own(resource), ErrorCode.LIFECYCLE_CLOSED);
        assertCode(() -> scope.own("value", value -> {}), ErrorCode.LIFECYCLE_CLOSED);
        assertCode(() -> scope.onClose(() -> {}), ErrorCode.LIFECYCLE_CLOSED);
        assertThatCode(scope::close).doesNotThrowAnyException();
        assertThat(scope.isClosed()).isTrue();
    }

    @Test
    void listenersUseThePortAndDoNotOutliveTheScope() {
        ZeroScope scope = runtime.open("events");
        AtomicInteger handled = new AtomicInteger();
        ZeroScope.Registration registration =
                scope.listen(
                        ProbeEvent.class,
                        EventPriority.HIGH,
                        true,
                        event -> handled.incrementAndGet());
        RecordingRegistrar.Binding binding = registrar.bindings.get(0);
        assertThat(binding.eventType).isEqualTo(ProbeEvent.class);
        assertThat(binding.priority).isEqualTo(EventPriority.HIGH);
        assertThat(binding.ignoreCancelled).isTrue();

        registrar.dispatch(new ProbeEvent());
        assertThat(handled).hasValue(1);

        scope.close();
        assertThat(binding.unregisterCalls).isEqualTo(1);
        assertThat(registration.isClosed()).isTrue();
        assertThat(registrar.bindings.get(0).active).isFalse();

        binding.deliver(new ProbeEvent());
        assertThat(handled).hasValue(1);
    }

    @Test
    void listenerCloseIsIdempotentAndHandlerFailuresKeepItRegistered() {
        ZeroScope scope = runtime.open("events");
        scope.listen(
                ProbeEvent.class,
                event -> {
                    throw new IllegalStateException("handler failed");
                });
        RecordingRegistrar.Binding defaultBinding = registrar.bindings.get(0);
        assertThat(defaultBinding.priority).isEqualTo(EventPriority.NORMAL);
        assertThat(defaultBinding.ignoreCancelled).isFalse();

        registrar.dispatch(new ProbeEvent());
        assertThat(defaultBinding.active).isTrue();
        assertThat(logs.records)
                .anySatisfy(
                        record -> {
                            assertThat(record.getMessage())
                                    .contains("scoped listener handler failed");
                            assertThat(record.getThrown())
                                    .isInstanceOf(IllegalStateException.class);
                        });

        ZeroScope.Registration registration = scope.listen(ProbeEvent.class, event -> {});
        RecordingRegistrar.Binding explicit = registrar.bindings.get(1);
        registration.close();
        registration.close();
        scope.close();
        assertThat(explicit.unregisterCalls).isEqualTo(1);
    }

    @Test
    void commandRegistrationIsRemovedByItsHandleOrTheScope() {
        Object first = new Object();
        Object second = new Object();
        ZeroScope one = runtime.open("commands");
        ZeroScope.Registration registration = one.command(first);
        assertThat(boundCommands).containsExactly(first);
        assertThat(unboundCommands).isEmpty();

        global[0] = false;
        assertThatThrownBy(registration::close)
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        failure ->
                                assertThat(failure.code())
                                        .isEqualTo(ErrorCode.LIFECYCLE_OFF_THREAD));
        assertThat(registration.isClosed()).isFalse();
        assertThat(unboundCommands).isEmpty();

        global[0] = true;
        registration.close();
        assertThat(unboundCommands).containsExactly(first);
        assertThat(registration.isClosed()).isTrue();
        one.close();
        assertThat(unboundCommands).containsExactly(first);

        ZeroScope two = runtime.open("commands");
        two.command(second);
        two.close();
        assertThat(unboundCommands).containsExactly(first, second);
    }

    @Test
    void theRuntimeOwnsTopLevelVisibilityAndTaskLifetime() {
        ZeroScope scope = runtime.open("tasks");
        Scheduler view = scope.scheduler();
        AtomicInteger once = new AtomicInteger();
        AtomicInteger repeated = new AtomicInteger();
        AtomicReference<TaskHandle> repeatingHandle = new AtomicReference<>();
        TaskHandle oneShot = view.runLater(Ticks.of(1), once::incrementAndGet);
        view.runRepeating(
                Ticks.of(1),
                Ticks.of(2),
                handle -> {
                    repeatingHandle.set(handle);
                    repeated.incrementAndGet();
                });
        TaskHandle asyncOnce = view.runAsync(once::incrementAndGet);
        view.runAsyncRepeating(Ticks.of(1), Ticks.of(2), handle -> repeated.incrementAndGet());
        TaskHandle synced = view.sync(once::incrementAndGet);
        assertThat(scheduler.tasks).hasSize(5);

        ScheduledTask one = scheduler.tasks.get(0);
        ScheduledTask repeat = scheduler.tasks.get(1);
        one.fire();
        repeat.fire();
        assertThat(once).hasValue(1);
        assertThat(repeated).hasValue(1);
        assertThat(oneShot.isCancelled()).isTrue();
        assertThat(repeatingHandle.get()).isNotNull();

        scope.close();
        assertThat(asyncOnce.isCancelled()).isTrue();
        assertThat(synced.isCancelled()).isTrue();
        assertThat(scheduler.tasks.get(2).cancelCalls).isEqualTo(1);
        assertThat(scheduler.tasks.get(3).cancelCalls).isEqualTo(1);
        assertThat(scheduler.tasks.get(4).cancelCalls).isEqualTo(1);
        assertThat(repeat.cancelCalls).isEqualTo(1);

        one.fire();
        repeat.fire();
        scheduler.tasks.get(2).fire();
        scheduler.tasks.get(3).fire();
        scheduler.tasks.get(4).fire();
        assertThat(once).hasValue(1);
        assertThat(repeated).hasValue(1);

        assertCode(() -> view.runLater(Ticks.of(1), () -> {}), ErrorCode.LIFECYCLE_CLOSED);
    }

    @Test
    void aRepeatingHandleCancelsItselfAndStopsFutureCallbacks() {
        ZeroScope scope = runtime.open("tasks");
        AtomicInteger runs = new AtomicInteger();
        AtomicReference<TaskHandle> handle = new AtomicReference<>();
        scope.scheduler()
                .runRepeating(
                        Ticks.of(1),
                        Ticks.of(1),
                        current -> {
                            handle.set(current);
                            runs.incrementAndGet();
                        });
        ScheduledTask task = scheduler.tasks.get(0);

        task.fire();
        handle.get().cancel();
        task.fire();

        assertThat(runs).hasValue(1);
        assertThat(handle.get().isCancelled()).isTrue();
        assertThat(task.cancelCalls).isEqualTo(1);
        scope.close();
        assertThat(task.cancelCalls).isEqualTo(1);
    }

    @Test
    void closeIsReentrantAndForbidsNewWorkFromACleanupCallback() {
        ZeroScope scope = runtime.open("reentrant");
        List<Throwable> rejected = new ArrayList<>();
        AtomicInteger released = new AtomicInteger();
        scope.onClose(
                () -> {
                    assertThatCode(scope::close).doesNotThrowAnyException();
                    try {
                        scope.onClose(() -> {});
                    } catch (Throwable failure) {
                        rejected.add(failure);
                    }
                });
        scope.own("value", value -> released.incrementAndGet());

        scope.close();

        assertThat(released).hasValue(1);
        assertThat(rejected).hasSize(1);
        assertThat(rejected.get(0)).isInstanceOf(ZeroException.class);
        assertThat(((ZeroException) rejected.get(0)).code()).isEqualTo(ErrorCode.LIFECYCLE_CLOSED);
    }

    @Test
    void aClosingParentForbidsNewWorkOnItsChildren() {
        ZeroScope parent = runtime.open("parent");
        ZeroScope child = parent.child("child");
        List<Throwable> rejected = new ArrayList<>();
        parent.onClose(
                () -> {
                    try {
                        child.onClose(() -> {});
                    } catch (Throwable failure) {
                        rejected.add(failure);
                    }
                });

        parent.close();

        assertThat(rejected).hasSize(1);
        assertThat(rejected.get(0)).isInstanceOf(ZeroException.class);
        assertThat(((ZeroException) rejected.get(0)).code()).isEqualTo(ErrorCode.LIFECYCLE_CLOSED);
        assertThat(child.isClosed()).isTrue();
    }

    @Test
    void signalCleanupFailuresArePartOfTheScopeFailures() {
        ZeroScope scope = runtime.open("signals");
        scope.signals()
                .onClose(
                        () -> {
                            throw new IllegalStateException("signal cleanup");
                        });

        List<ZeroScope.Failure> failures = scope.closeWithFailures();

        assertThat(failures).hasSize(1);
        assertThat(failures.get(0).scope()).isEqualTo("signals");
        assertThat(failures.get(0).action()).contains("signal scope");
        assertThat(failures.get(0).cause()).isInstanceOf(IllegalStateException.class);
    }

    private static void assertCode(
            org.assertj.core.api.ThrowableAssert.ThrowingCallable action, ErrorCode code) {
        assertThatThrownBy(action)
                .isInstanceOfSatisfying(
                        ZeroException.class, failure -> assertThat(failure.code()).isEqualTo(code));
    }
}
