package dev.akinova.zero.api.runtime.signal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.akinova.zero.api.runtime.signal.internal.SignalScopeImpl;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Regression coverage for the signal audit findings: dispatch rounds, failed-effect subscriptions,
 * creation-order dispatch, disposal retention and close-time cleanup semantics.
 */
class SignalRobustnessTest {

    private final List<Throwable> failures = new ArrayList<>();
    private SignalScope scope;

    @BeforeEach
    void createScope() {
        scope = SignalScope.create(() -> true, failures::add);
    }

    @AfterEach
    void closeScope() {
        scope.close();
    }

    @Test
    void oneWriteCanDispatchMoreThanHundredEffectsInOneRound() {
        Signal<Integer> root = scope.state(0);
        AtomicInteger runs = new AtomicInteger();
        for (int index = 0; index < 101; index++) {
            scope.effect(
                    ref -> {
                        ref.watch(root);
                        runs.incrementAndGet();
                    });
        }
        assertThat(runs).hasValue(101);
        runs.set(0);

        root.set(1);

        assertThat(failures).isEmpty();
        assertThat(runs).hasValue(101);
    }

    @Test
    void aFailingEffectKeepsItsPreviousSubscriptionsAndRecovers() {
        Signal<Integer> left = scope.state(0);
        Signal<Integer> right = scope.state(0);
        AtomicBoolean explode = new AtomicBoolean();
        AtomicInteger runs = new AtomicInteger();
        scope.effect(
                ref -> {
                    if (explode.get()) {
                        throw new IllegalStateException("transient failure");
                    }
                    ref.watch(left);
                    ref.watch(right);
                    runs.incrementAndGet();
                });

        explode.set(true);
        left.set(1);
        assertThat(failures).hasSize(1);
        assertThat(runs).hasValue(1);

        explode.set(false);
        // right was not read by the failed run; the previous subscription must survive.
        right.set(1);

        assertThat(runs).hasValue(2);
        assertThat(failures).hasSize(1);
    }

    @Test
    void effectsDispatchInCreationOrderAfterDynamicSubscription() {
        Signal<Boolean> subscribe = scope.state(false);
        Signal<Integer> price = scope.state(0);
        List<String> order = new ArrayList<>();
        scope.effect(
                ref -> {
                    if (ref.watch(subscribe)) {
                        ref.watch(price);
                        order.add("first");
                    }
                });
        scope.effect(
                ref -> {
                    ref.watch(price);
                    order.add("second");
                });

        subscribe.set(true);
        order.clear();
        price.set(1);

        assertThat(order).containsExactly("first", "second");
    }

    @Test
    void aScopeCanBeClosedFromInsideItsOwnEffect() {
        Signal<Integer> value = scope.state(0);
        AtomicInteger runs = new AtomicInteger();
        scope.effect(
                ref -> {
                    int current = ref.watch(value);
                    runs.incrementAndGet();
                    if (current == 1) {
                        scope.close();
                    }
                });
        assertThat(runs).hasValue(1);
        SignalScopeImpl signals = (SignalScopeImpl) scope;

        value.set(1);

        assertThat(signals.isClosed()).isTrue();
        assertThat(runs).hasValue(2);
        assertThatThrownBy(() -> value.set(2))
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        failure -> assertThat(failure.code()).isEqualTo(ErrorCode.SIGNAL_DISPOSED));
    }

    @Test
    void closeCleanupCanWriteOwnStateAndDisposeASiblingSubscription() {
        Signal<Integer> mirror = scope.state(1);
        AtomicReference<Subscription> sibling = new AtomicReference<>();
        sibling.set(
                scope.effect(
                        ref -> {
                            ref.watch(mirror);
                        }));
        AtomicInteger observedByCleanup = new AtomicInteger();
        scope.effect(
                ref -> {
                    ref.watch(mirror);
                    ref.onDispose(
                            () -> {
                                sibling.get().dispose();
                                mirror.set(99);
                                observedByCleanup.set(mirror.peek());
                            });
                });

        List<SignalScope.Failure> cleanupFailures = scope.closeWithFailures();

        assertThat(cleanupFailures).isEmpty();
        assertThat(sibling.get().isDisposed()).isTrue();
        assertThat(observedByCleanup).hasValue(99);
    }

    @Test
    void disposingAnAlreadyDisposedSubscriptionAfterCloseIsANoOp() {
        Signal<Integer> value = scope.state(0);
        Subscription subscription = scope.effect(ref -> ref.watch(value));
        subscription.dispose();
        scope.close();

        assertThatCode(subscription::dispose).doesNotThrowAnyException();
    }

    @Test
    void disposedEffectsAreRemovedFromTheOwnedNodeList() throws ReflectiveOperationException {
        Signal<Integer> value = scope.state(0);
        for (int index = 0; index < 20; index++) {
            scope.effect(ref -> ref.watch(value)).dispose();
        }

        assertThat(retainedNodes()).isEqualTo(1);
    }

    @Test
    void failedFirstRunIsRemovedFromTheOwnedNodeList() throws ReflectiveOperationException {
        Signal<Integer> value = scope.state(0);
        for (int index = 0; index < 10; index++) {
            assertThatThrownBy(
                            () ->
                                    scope.effect(
                                            ref -> {
                                                ref.watch(value);
                                                throw new IllegalStateException("first run");
                                            }))
                    .isInstanceOf(ZeroException.class);
        }

        assertThat(retainedNodes()).isEqualTo(1);
    }

    @Test
    void closingInsideABatchTakesEffectWhenTheBatchEnds() {
        Signal<Integer> value = scope.state(0);
        scope.batch(
                () -> {
                    value.set(1);
                    scope.close();
                });

        assertThat(scope.isClosed()).isTrue();
        assertThatThrownBy(value::get)
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        failure -> assertThat(failure.code()).isEqualTo(ErrorCode.SIGNAL_DISPOSED));
    }

    private int retainedNodes() throws ReflectiveOperationException {
        Field nodes = SignalScopeImpl.class.getDeclaredField("nodes");
        nodes.setAccessible(true);
        return ((java.util.Collection<?>) nodes.get(scope)).size();
    }
}
