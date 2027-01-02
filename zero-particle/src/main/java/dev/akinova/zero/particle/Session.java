package dev.akinova.zero.particle;

import dev.akinova.zero.api.particle.Effect;
import dev.akinova.zero.api.particle.Particles;
import dev.akinova.zero.kernel.runtime.spi.TaskHandle;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.UnaryOperator;
import org.bukkit.Location;

/** Serialized control operations. A scheduled step never waits for another region. */
final class Session implements EditablePlayback {
    final Effect.Context context;
    private ParticleEngine engine;
    private Scene scene;
    private Animation definition;
    private int tick;
    private boolean seeking;
    private double rate = 1, credit;
    private State state = State.PENDING;
    private TaskHandle next;
    private Throwable problem;
    private ReplayPolicy policy = ReplayPolicy.DEDUPLICATE;
    private final Set<String> dispatched = new HashSet<>();
    private final Set<Delivery> deliveries = new HashSet<>();

    private record Delivery(String key, long token) {}

    private long counter;

    void invalidate(String path) {
        deliveries.removeIf(d -> d.key.startsWith(path + "/"));
    }

    private boolean stepping;
    private final ArrayDeque<Runnable> edits = new ArrayDeque<>();

    static Session start(Animation animation, Effect.Context context) {
        Session s = new Session(animation, context);
        context.initialize(s::ready, s::fail);
        return s;
    }

    private Session(Animation animation, Effect.Context context) {
        this.context = context;
        this.definition = animation;
        animation.ticks();
    }

    private synchronized void ready(Particles.Engine extension) {
        if (done()) return;
        if (!(extension instanceof ParticleEngine owner))
            throw new IllegalStateException("Incompatible Zero Particle engine");
        engine = owner;
        engine.add(this);
        scene = new Scene(this, engine.liveLimit, engine.drawLimit);
        if (state != State.PAUSED) state = State.RUNNING;
        if (state == State.RUNNING) schedule();
    }

    private void schedule() {
        next =
                context.anchor()
                        .submit(
                                () -> {
                                    advance();
                                    return true;
                                })
                        .onError(this::fail)
                        .handle();
    }

    private synchronized void advance() {
        if (done()) return;
        next = null;
        try {
            if (state == State.RUNNING) {
                Location at = context.origin();
                scene.begin(at);
                credit += rate;
                while (credit >= 1 && state == State.RUNNING) {
                    credit--;
                    stepping = true;
                    try {
                        if (seeking) {
                            scene.seek(definition, tick);
                            seeking = false;
                        }
                        scene.step(definition, tick);
                        if (tick < Integer.MAX_VALUE) tick++;
                    } finally {
                        stepping = false;
                    }
                    while (!edits.isEmpty() && !done()) edits.removeFirst().run();
                    if (!done() && tick >= definition.ticks() && scene.empty()) {
                        finish(State.FINISHED);
                        return;
                    }
                }
            }
            if (state == State.RUNNING) schedule();
        } catch (RuntimeException | Error failure) {
            fail(failure);
            throw failure;
        }
    }

    @Override
    public synchronized int tick() {
        return tick;
    }

    @Override
    public synchronized Animation definition() {
        return definition;
    }

    @Override
    public synchronized State state() {
        return state;
    }

    @Override
    public synchronized long unresolved() {
        return scene == null ? 0 : scene.unresolved;
    }

    @Override
    public synchronized Optional<Throwable> failure() {
        return Optional.ofNullable(problem);
    }

    private void requireLive() {
        if (done()) throw new IllegalStateException("Playback has ended");
    }

    @Override
    public synchronized void pause() {
        requireLive();
        state = State.PAUSED;
    }

    @Override
    public synchronized void resume() {
        requireLive();
        state = engine == null ? State.PENDING : State.RUNNING;
        if (state == State.RUNNING && next == null && !stepping) schedule();
    }

    @Override
    public synchronized void speed(double factor) {
        requireLive();
        if (Animation.positive(factor) > 16)
            throw new IllegalArgumentException("Maximum playback speed is 16");
        rate = factor;
    }

    @Override
    public synchronized void edit(UnaryOperator<Animation> change) {
        requireLive();
        Animation updated = Objects.requireNonNull(change.apply(definition));
        updated.ticks();
        mutate(
                () -> {
                    if (scene != null) scene.reconcile(definition, updated);
                    definition = updated;
                });
    }

    @Override
    public synchronized void seekTicks(int target, ReplayPolicy mode) {
        requireLive();
        Scene.validateSeek(definition, target);
        Objects.requireNonNull(mode);
        mutate(
                () -> {
                    deliveries.clear();
                    tick = target;
                    credit = 0;
                    policy = mode;
                    seeking = true;
                    if (scene != null) scene.clear();
                });
    }

    private void mutate(Runnable edit) {
        if (stepping) edits.addLast(edit);
        else edit.run();
    }

    boolean dispatch(String key) {
        if (policy == ReplayPolicy.PREVIEW || state == State.STOPPED || state == State.FAILED)
            return false;
        if (policy == ReplayPolicy.RETRIGGER) return true;
        if (dispatched.contains(key)) return false;
        if (dispatched.size() >= engine.eventLimit)
            throw new IllegalStateException("Event history budget exhausted");
        return dispatched.add(key);
    }

    void onHit(String key, Animation.Config config, ParticleHit hit) {
        enqueue(key, context.executors().entity(hit.entity()), () -> config.hit.accept(hit));
    }

    void onBlock(String key, Animation.Config config, Location at) {
        enqueue(key, context.executors().region(at), () -> config.blockHit.accept(at));
    }

    private void enqueue(
            String key, dev.akinova.zero.api.runtime.execution.Executor owner, Runnable callback) {
        if (policy == ReplayPolicy.PREVIEW || done()) return;
        Delivery notification = new Delivery(key, counter++);
        deliveries.add(notification);
        owner.submit(
                        () -> {
                            synchronized (this) {
                                if (!deliveries.remove(notification) || !dispatch(key))
                                    return false;
                            }
                            callback.run();
                            return true;
                        })
                .onError(
                        failure -> {
                            synchronized (this) {
                                deliveries.remove(notification);
                            }
                        });
    }

    private synchronized void fail(Throwable failure) {
        if (done()) return;
        if (failure instanceof CancellationException) {
            finish(State.STOPPED);
            return;
        }
        problem = failure;
        finish(State.FAILED);
    }

    @Override
    public synchronized void stop() {
        if (!done()) finish(State.STOPPED);
    }

    private void finish(State end) {
        state = end;
        if (end != State.FINISHED) deliveries.clear();
        if (next != null) next.cancel();
        next = null;
        edits.clear();
        if (engine != null) engine.remove(this);
        if (scene != null && !stepping) scene.clear();
    }
}
