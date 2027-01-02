package dev.akinova.zero.particle;

import dev.akinova.zero.api.particle.*;
import java.util.*;
import java.util.function.*;
import org.bukkit.entity.Entity;

/**
 * Immutable effect tree. All operators derive a new value. Use pure per-frame callbacks. World
 * callbacks run on the affected entity executor. Ticks, blocks and radians are used.
 *
 * @since 0.13.0
 */
public final class Animation implements Effect<EditablePlayback> {
    enum Kind {
        DRAW,
        FRAME,
        PARALLEL,
        SEQUENCE,
        REPEAT,
        EMIT,
        TRAIL
    }

    final Kind kind;
    final Map<String, Animation> children;
    final Config config;
    private final int length;

    // No mutable configuration escapes. A derived node copies its own settings and shares children.
    static final class Config implements Cloneable {
        int duration,
                interval = 1,
                lifetime = 20,
                rate = 1,
                waitTicks = 3,
                fragments,
                trailLength = 10;
        double radius = 1,
                spin,
                tilt,
                roll,
                scale = 1,
                speed = 0.5,
                bounce = -1,
                gravity,
                strength = 1;
        Vec offset = Vec.ZERO;
        Shape shape;
        Painter painter;
        DoubleFunction<Vec> path;
        DoubleUnaryOperator ease = t -> t;
        LongFunction<Vec> velocity = i -> Vec.ZERO;
        Function<ParticleState, Vec> acceleration = b -> Vec.ZERO;
        UnaryOperator<ParticleState> update;
        BiFunction<ParticleState, Shape, Shape> appearance;
        Predicate<Entity> filter = e -> true;
        Consumer<ParticleHit> hit;
        Consumer<org.bukkit.Location> blockHit;
        boolean piercing;
        UnaryOperator<Shape> style;
        Consumer<Integer> event;
        Entity target;
        boolean projectile, blocks, entities, followYaw;
        CollisionFallback fallback = CollisionFallback.DISSIPATE;

        Config copy() {
            try {
                return (Config) super.clone();
            } catch (CloneNotSupportedException e) {
                throw new AssertionError(e);
            }
        }
    }

    Animation(Kind kind, Map<String, Animation> children, Config config) {
        this.kind = kind;
        this.children = Collections.unmodifiableMap(new LinkedHashMap<>(children));
        this.config = config;
        this.length = computeTicks();
    }

    public static Animation from(Effect<?> effect) {
        if (effect instanceof Animation a) return a;
        if (effect instanceof Shape shape) {
            shape.validate();
            return node(Kind.DRAW, c -> c.shape = shape);
        }
        throw new IllegalArgumentException(
                "Use a Shape, Animation or frame painter for composition");
    }

    static Animation node(Kind kind, Consumer<Config> edit) {
        Config c = new Config();
        edit.accept(c);
        return new Animation(kind, Map.of(), c);
    }

    Animation with(Consumer<Config> edit) {
        Config c = config.copy();
        edit.accept(c);
        return new Animation(kind, children, c);
    }

    private Animation motion(Consumer<Config> edit) {
        if (kind != Kind.EMIT) throw new IllegalStateException("Requires an emitter or projectile");
        return with(edit);
    }

    static int positive(int n) {
        if (n <= 0) throw new IllegalArgumentException("Expected positive value");
        return n;
    }

    static double finite(double n) {
        if (!Double.isFinite(n)) throw new IllegalArgumentException("Expected finite value");
        return n;
    }

    static double positive(double n) {
        if (finite(n) <= 0) throw new IllegalArgumentException("Expected positive value");
        return n;
    }

    @Override
    public EditablePlayback start(Effect.Context context) {
        return Session.start(this, context);
    }

    /** Immediate children with stable names, in evaluation order. */
    public Map<Part, Animation> parts() {
        Map<Part, Animation> result = new LinkedHashMap<>();
        children.forEach((k, v) -> result.put(new Part(k), v));
        return Collections.unmodifiableMap(result);
    }

    public Animation part(Part path) {
        Animation child = children.get(path.first());
        if (child == null) throw new IllegalArgumentException("No such part: " + path.path());
        return path.tail() == null ? child : child.part(path.tail());
    }

    /** Change a node without modifying its siblings or the original definition. */
    public Animation edit(Part path, UnaryOperator<Animation> change) {
        String key = path.first();
        Animation old = part(new Part(key));
        Animation next =
                path.tail() == null
                        ? Objects.requireNonNull(change.apply(old))
                        : old.edit(path.tail(), change);
        var copy = new LinkedHashMap<>(children);
        copy.put(key, next);
        return new Animation(kind, copy, config);
    }

    public Animation replace(Part path, Effect<?> effect) {
        return edit(path, old -> from(effect));
    }

    public Animation disk(Effect<?> effect) {
        return replace(ZeroParticle.DISK, effect);
    }

    public Animation core(Effect<?> effect) {
        return replace(ZeroParticle.CORE, effect);
    }

    public Animation collapse(Effect<?> effect) {
        return replace(ZeroParticle.COLLAPSE, effect);
    }

    private void group() {
        if (kind != Kind.SEQUENCE && kind != Kind.PARALLEL)
            throw new IllegalStateException("Requires sequence or parallel");
    }

    public Animation add(Part name, Effect<?> effect) {
        group();
        if (name.tail() != null || children.containsKey(name.path()))
            throw new IllegalArgumentException("Expected new direct child");
        var copy = new LinkedHashMap<>(children);
        copy.put(name.path(), from(effect));
        return new Animation(kind, copy, config);
    }

    public Animation remove(Part path) {
        if (path.tail() != null) return edit(new Part(path.first()), a -> a.remove(path.tail()));
        group();
        part(path);
        var copy = new LinkedHashMap<>(children);
        copy.remove(path.path());
        return new Animation(kind, copy, config);
    }

    public Animation insertBefore(Part before, Effect<?> effect) {
        String id = "insert-" + UUID.randomUUID();
        return insertBefore(before, new Part(id), effect);
    }

    public Animation insertBefore(Part before, Part name, Effect<?> effect) {
        if (before.tail() != null)
            return edit(new Part(before.first()), a -> a.insertBefore(before.tail(), name, effect));
        group();
        part(before);
        if (name.tail() != null || children.containsKey(name.path()))
            throw new IllegalArgumentException("Expected new direct child");
        var copy = new LinkedHashMap<String, Animation>();
        children.forEach(
                (k, v) -> {
                    if (k.equals(before.path())) copy.put(name.path(), from(effect));
                    copy.put(k, v);
                });
        return new Animation(kind, copy, config);
    }

    public Animation moveBefore(Part name, Part before) {
        return remove(name).insertBefore(before, name, part(name));
    }

    /**
     * Total duration, including the last particle's lifetime. A repeat without a duration is
     * indefinite.
     */
    public int ticks() {
        return length;
    }

    private int computeTicks() {
        if (config.duration != 0) {
            return kind == Kind.EMIT && !config.projectile
                    ? Math.addExact(config.duration, config.lifetime - 1)
                    : config.duration;
        }
        return switch (kind) {
            case SEQUENCE ->
                    Math.max(
                            1,
                            children.values().stream()
                                    .mapToInt(Animation::ticks)
                                    .reduce(0, Math::addExact));
            case PARALLEL -> children.values().stream().mapToInt(Animation::ticks).max().orElse(1);
            case REPEAT -> Integer.MAX_VALUE;
            case EMIT -> config.lifetime;
            default -> 1;
        };
    }

    /** For emitters this is the emission period. Live particles drain afterwards. */
    public Animation durationTicks(int ticks) {
        return with(c -> c.duration = positive(ticks));
    }

    public Animation everyTicks(int ticks) {
        return with(c -> c.interval = positive(ticks));
    }

    public Animation radius(double radius) {
        if (kind == Kind.DRAW) return with(c -> c.shape = c.shape.radius(radius));
        return with(c -> c.radius = positive(radius));
    }

    public Animation scale(double factor) {
        return with(c -> c.scale = positive(factor));
    }

    public Animation offset(double x, double y, double z) {
        return with(c -> c.offset = new Vec(x, y, z));
    }

    public Animation rotate(double radiansPerTick) {
        return with(c -> c.spin = finite(radiansPerTick));
    }

    /** Orient local horizontal axes with the play anchor. Enabled by default on wings. */
    public Animation followYaw(boolean enabled) {
        return with(c -> c.followYaw = enabled);
    }

    public Animation tilt(double radians) {
        return with(c -> c.tilt = finite(radians));
    }

    public Animation roll(double radians) {
        return with(c -> c.roll = finite(radians));
    }

    public Animation easing(DoubleUnaryOperator ease) {
        return with(c -> c.ease = Objects.requireNonNull(ease));
    }

    public Animation along(DoubleFunction<Vec> path) {
        return with(c -> c.path = Objects.requireNonNull(path));
    }

    public Animation ratePerTick(int count) {
        return motion(c -> c.rate = positive(count));
    }

    public Animation lifetimeTicks(int ticks) {
        return motion(c -> c.lifetime = positive(ticks));
    }

    public Animation velocity(LongFunction<Vec> velocity) {
        return motion(c -> c.velocity = Objects.requireNonNull(velocity));
    }

    public Animation acceleration(Function<ParticleState, Vec> force) {
        return motion(c -> c.acceleration = Objects.requireNonNull(force));
    }

    /**
     * Adjust the proposed end position, next velocity or remaining life before each sweep. Age and
     * index are stable. Lifetime may be shortened up to the emitter's maximum. Setting lifetime to
     * zero retires this particle. The function must be pure for seeking.
     */
    public Animation update(UnaryOperator<ParticleState> step) {
        return motion(c -> c.update = Objects.requireNonNull(step));
    }

    /** Select a visual from this particle's state, independently of collision and simulation. */
    public Animation appearance(BiFunction<ParticleState, Shape, Shape> style) {
        return motion(c -> c.appearance = Objects.requireNonNull(style));
    }

    public Animation gravity(double g) {
        return motion(c -> c.gravity = finite(g));
    }

    public Animation strength(double strength) {
        return with(c -> c.strength = finite(strength));
    }

    public Animation trailLength(int samples) {
        if (kind != Kind.TRAIL) throw new IllegalStateException("Requires a trail");
        if (samples > 4096) throw new IllegalArgumentException("Maximum trail length is 4096");
        return with(c -> c.trailLength = positive(samples));
    }

    public Animation speed(double speed) {
        return motion(c -> c.speed = positive(speed));
    }

    public Animation seekTarget(Entity entity) {
        return motion(c -> c.target = Objects.requireNonNull(entity));
    }

    /**
     * Paint a single frame in local coordinates with no server, events, target reads or collisions.
     * Motion depending on the live world and trails cannot be reconstructed offline.
     */
    public void preview(int tick, BiConsumer<Vec, Shape> output) {
        if (tick < 0 || tick >= ticks())
            throw new IllegalArgumentException("Preview outside timeline");
        Scene.preview(this, tick, Objects.requireNonNull(output));
    }

    /** Derives a style override for this complete subtree, including preset layers. */
    public Animation style(UnaryOperator<Shape> style) {
        return with(c -> c.style = Objects.requireNonNull(style));
    }

    /** Continue past an entity. Overlap counts once until the particle exits that entity. */
    public Animation pierce() {
        return motion(c -> c.piercing = true);
    }

    /** Notify on the owning region. Zero restitution consumes the particle. */
    public Animation onBlockHit(double restitution, Consumer<org.bukkit.Location> callback) {
        return onBlockHit(restitution).with(c -> c.blockHit = Objects.requireNonNull(callback));
    }

    public Animation onBlockHit(double restitution) {
        if (finite(restitution) < 0 || restitution > 1)
            throw new IllegalArgumentException("Expected restitution in [0,1]");
        return motion(
                c -> {
                    c.blocks = true;
                    c.bounce = restitution;
                });
    }

    public Animation split(int fragments) {
        if (fragments < 2 || fragments > 64)
            throw new IllegalArgumentException("Expected 2 to 64 fragments");
        return motion(
                c -> {
                    c.blocks = true;
                    c.fragments = fragments;
                });
    }

    public Animation filter(Predicate<Entity> predicate) {
        return motion(c -> c.filter = Objects.requireNonNull(predicate));
    }

    public Animation onEntityHit(Effect<?> visual, Consumer<ParticleHit> handler) {
        Animation result =
                motion(
                        c -> {
                            c.entities = true;
                            c.hit = Objects.requireNonNull(handler);
                        });
        return new Animation(kind, Map.of("impact", from(visual)), result.config);
    }

    public Animation collisionFallback(int waitTicks, CollisionFallback fallback) {
        if (waitTicks < 0) throw new IllegalArgumentException("Negative collision timeout");
        return motion(
                c -> {
                    c.waitTicks = waitTicks;
                    c.fallback = Objects.requireNonNull(fallback);
                });
    }

    public Animation onStart(Consumer<Integer> event) {
        return with(c -> c.event = Objects.requireNonNull(event));
    }
}
