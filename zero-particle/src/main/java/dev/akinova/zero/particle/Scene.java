package dev.akinova.zero.particle;

import dev.akinova.zero.api.particle.Shape;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.UnaryOperator;
import org.bukkit.Location;

/** Evaluates immutable nodes in local time. Mutable history belongs to this one session. */
final class Scene {
    private final Session session;
    private BiConsumer<Vec, Shape> output;

    static void preview(Animation tree, int tick, BiConsumer<Vec, Shape> output) {
        Scene scene = new Scene(null, ZeroParticle.DEFAULT_LIVE, ZeroParticle.DEFAULT_DRAWS);
        scene.output = output;
        scene.origin = new Location(null, 0, 0, 0);
        scene.seek(tree, tick);
        scene.step(tree, tick);
    }

    private boolean stopped() {
        return session != null && session.done();
    }

    private final int liveLimit, drawLimit;
    private final List<Mote> alive = new ArrayList<>();
    private final List<Mote> spawned = new ArrayList<>();
    private final Map<String, ArrayDeque<Vec>> trails = new HashMap<>();
    private final Map<String, Integer> restart = new HashMap<>();
    private final List<Impact> impacts = new ArrayList<>();
    private final Map<String, Integer> lastLocal = new HashMap<>();
    private final Map<String, Integer> lastFrame = new HashMap<>();

    private record Impact(Animation effect, String id, Vec origin, int start) {}

    private Location origin;
    private int rendered;
    private int now;
    private boolean silent;
    long unresolved;

    Scene(Session session, int liveLimit, int drawLimit) {
        this.session = session;
        this.liveLimit = liveLimit;
        this.drawLimit = drawLimit;
    }

    void begin(Location center) {
        if (origin != null && origin.getWorld() != center.getWorld()) clear();
        origin = center.clone();
        rendered = 0;
    }

    void clear() {
        alive.forEach(Mote::cancel);
        alive.clear();
        spawned.clear();
        impacts.clear();
        trails.clear();
        restart.clear();
        lastLocal.clear();
        lastFrame.clear();
    }

    boolean empty() {
        return alive.isEmpty() && impacts.isEmpty();
    }

    private void retire(String prefix) {
        session.invalidate(prefix);
        restart.keySet().removeIf(k -> k.equals(prefix) || k.startsWith(prefix + "/"));
        alive.removeIf(
                m -> {
                    if (!m.id.startsWith(prefix + "/")) return false;
                    m.cancel();
                    return true;
                });
        trails.keySet().removeIf(k -> k.startsWith(prefix + "/"));
        impacts.removeIf(i -> i.id.startsWith(prefix + "/"));
    }

    void reconcile(Animation old, Animation next) {
        changed("root", old, next);
    }

    private void changed(String id, Animation old, Animation next) {
        if (old == next) return;
        if (old.kind != next.kind || old.config != next.config) {
            retire(id);
            if (lastFrame.getOrDefault(id, -1) == now
                    && (old.kind != next.kind
                            || old.config.painter != next.config.painter
                            || old.config.shape != next.config.shape))
                restart.put(id, lastLocal.getOrDefault(id, -1) + 1);
            return;
        }
        for (var entry : old.children.entrySet()) {
            String child = id + "/" + entry.getKey();
            Animation after = next.children.get(entry.getKey());
            if (after == null) {
                retire(child);
                lastLocal.keySet().removeIf(k -> k.equals(child) || k.startsWith(child + "/"));
                lastFrame.keySet().removeIf(k -> k.equals(child) || k.startsWith(child + "/"));
            } else changed(child, entry.getValue(), after);
        }
    }

    static int history(Animation node) {
        int own =
                node.kind == Animation.Kind.EMIT && !node.config.projectile
                        ? node.config.lifetime
                        : 0;
        for (Animation child : node.children.values()) own = Math.max(own, history(child));
        return own;
    }

    static void validateSeek(Animation tree, int target) {
        if (target < 0 || target >= tree.ticks())
            throw new IllegalArgumentException("Seek outside timeline");
        if (Math.min(target, history(tree)) > 4096)
            throw new IllegalArgumentException("Seek reconstruction exceeds 4096 ticks");
    }

    void seek(Animation tree, int target) {
        clear();
        // Rebuild at most the active lifetime window. Do not replay world reads or plugin events.
        int window = history(tree);
        validateSeek(tree, target);
        silent = true;
        try {
            for (int i = Math.max(0, target - window + 1); i < target; i++) step(tree, i);
        } finally {
            silent = false;
            seekWorld = true;
        }
    }

    void step(Animation root, int tick) {
        now = tick;
        Vec center = absolute(origin);
        evaluate(
                root,
                tick,
                "root",
                "",
                center,
                UnaryOperator.identity(),
                1,
                UnaryOperator.identity());
        seekWorld = false;
        for (var it = impacts.iterator(); it.hasNext(); ) {
            Impact hit = it.next();
            int age = tick - hit.start;
            evaluate(
                    hit.effect,
                    age,
                    hit.id,
                    "",
                    hit.origin,
                    UnaryOperator.identity(),
                    1,
                    UnaryOperator.identity());
            if (age + 1 >= hit.effect.ticks()) {
                it.remove();
                lastLocal.keySet().removeIf(k -> k.startsWith(hit.id));
                lastFrame.keySet().removeIf(k -> k.startsWith(hit.id));
            }
        }
        alive.addAll(spawned);
        spawned.clear();
        for (var it = alive.iterator(); it.hasNext(); ) {
            Mote mote = it.next();
            if (!mote.advance(this, silent)) {
                mote.cancel();
                it.remove();
            }
        }
        alive.addAll(spawned);
        spawned.clear();
    }

    private void evaluate(
            Animation node,
            int local,
            String id,
            String loop,
            Vec base,
            UnaryOperator<Vec> parent,
            double strength,
            UnaryOperator<Shape> inherited) {
        if (local < 0) return;
        int length = node.ticks();
        if (local >= length && !restart.containsKey(id)) return;
        if (!silent && output == null) {
            lastLocal.put(id, local);
            lastFrame.put(id, now);
        }
        int t = local - restart.getOrDefault(id, 0);
        if (t < 0 || t >= length) return;
        var c = node.config;
        if (t == 0
                && !silent
                && c.event != null
                && session != null
                && session.dispatch(id + loop + "#start")) c.event.accept(now);
        if (stopped()) return;
        int duration = node.kind == Animation.Kind.EMIT && c.duration > 0 ? c.duration : length;
        double progress =
                c.ease.applyAsDouble(Math.min(1.0, t / (double) Math.max(1, duration - 1)));
        double yaw = c.spin * t + (c.followYaw ? Math.toRadians(origin.getYaw()) : 0);
        Vec at = base.add(parent.apply(c.offset));
        if (c.path != null)
            at =
                    at.add(
                            parent.apply(
                                    c.path.apply(progress)
                                            .scale(c.radius * c.scale)
                                            .rotateX(c.tilt)
                                            .rotateZ(c.roll)
                                            .rotateY(yaw)));
        final Vec anchor = at;
        UnaryOperator<Vec> transform =
                v ->
                        parent.apply(
                                v.scale(c.scale * c.radius)
                                        .rotateX(c.tilt)
                                        .rotateZ(c.roll)
                                        .rotateY(yaw));
        double force = strength * c.strength;
        UnaryOperator<Shape> style =
                c.style == null ? inherited : shape -> inherited.apply(c.style.apply(shape));
        switch (node.kind) {
            case PARALLEL, SEQUENCE -> {
                int start = 0;
                for (var entry : node.children.entrySet()) {
                    evaluate(
                            entry.getValue(),
                            t - start,
                            id + "/" + entry.getKey(),
                            loop,
                            anchor,
                            transform,
                            force,
                            style);
                    if (node.kind == Animation.Kind.SEQUENCE) {
                        start += entry.getValue().ticks();
                        if (start > t) break;
                    }
                }
            }
            case REPEAT -> {
                Animation child = node.children.get("part0");
                int first =
                        (int) Math.max(0L, ((long) t - child.ticks() + c.interval) / c.interval);
                int last = t / c.interval;
                if ((long) last - first > liveLimit)
                    throw new IllegalStateException("Too many overlapping loops");
                for (int n = first; n <= last; n++)
                    evaluate(
                            child,
                            t - n * c.interval,
                            id + "/part0",
                            loop + "@" + n,
                            anchor,
                            transform,
                            force,
                            style);
            }
            case DRAW -> {
                if (!silent && t % c.interval == 0) {
                    Shape dot = style.apply(c.shape.asPoint());
                    c.shape.sample(
                            (x, y, z) -> draw(anchor.add(transform.apply(new Vec(x, y, z))), dot));
                }
            }
            case FRAME -> {
                if (!silent && t % c.interval == 0)
                    c.painter.paint(
                            t,
                            progress,
                            (v, shape) -> draw(anchor.add(transform.apply(v)), style.apply(shape)));
            }
            case TRAIL -> {
                if (silent || output != null) return;
                var trail = trails.computeIfAbsent(id + "/trail", key -> new ArrayDeque<>());
                trail.addLast(anchor);
                while (trail.size() > c.trailLength) trail.removeFirst();
                for (Vec point : trail) draw(point, style.apply(c.shape));
            }
            case EMIT -> {
                if ((silent || output != null)
                        && (c.projectile || c.blocks || c.entities || c.target != null)) return;
                boolean restartWorld = seekWorld && c.projectile && t > 0;
                if (c.projectile ? t != 0 && !restartWorld : t >= duration || t % c.interval != 0)
                    return;
                checkLimit(c.rate);
                for (int i = 0; i < c.rate; i++) {
                    long index = (long) (c.projectile ? 0 : t) * c.rate + i;
                    Vec velocity = transform.apply(c.velocity.apply(index));
                    if (c.projectile) velocity = velocity.unit().scale(c.speed);
                    spawned.add(
                            new Mote(
                                    node,
                                    id + "/" + loop + "#" + index,
                                    anchor,
                                    velocity,
                                    index,
                                    force,
                                    style.apply(c.shape),
                                    base));
                }
            }
        }
    }

    private boolean seekWorld;

    void draw(Vec worldPoint, Shape shape) {
        if (silent || stopped()) return;
        shape.validate();
        int cost = shape.samples() * Math.max(1, shape.count());
        if (cost > drawLimit - rendered) return;
        rendered += cost;
        if (output != null) output.accept(worldPoint, shape);
        else session.context.draw(location(worldPoint), shape);
    }

    private void checkLimit(int amount) {
        if (amount > liveLimit - alive.size() - spawned.size())
            throw new IllegalStateException("Live particle budget exhausted");
    }

    void split(Mote parent, int count) {
        checkLimit(count);
        for (int i = 0; i < count; i++) {
            double a = i * Math.TAU / count;
            Vec velocity =
                    new Vec(Math.cos(a), 0.35, Math.sin(a)).scale(parent.velocity.length() * 0.6);
            var child =
                    new Mote(
                            parent.node,
                            parent.id + "/split" + i,
                            parent.pos,
                            velocity,
                            i,
                            parent.strength,
                            parent.shape,
                            parent.center);
            child.fragment = true;
            child.age = parent.age + 1;
            child.lifetime = parent.lifetime;
            spawned.add(child);
        }
    }

    void block(Mote mote, Vec point) {
        if (mote.node.config.blockHit != null)
            session.onBlock(
                    mote.id + "/block/" + mote.blockCount++, mote.node.config, location(point));
    }

    void impact(Mote mote, org.bukkit.entity.Entity target, UUID uuid) {
        String key = mote.id + "/hit/" + uuid + "/" + mote.contactCount++;
        Animation effect = mote.node.children.get("impact");
        if (effect != null) impacts.add(new Impact(effect, key, mote.pos, now + 1));
        session.onHit(key, mote.node.config, new ParticleHit(target, location(mote.pos), now));
    }

    Location location(Vec v) {
        return new Location(
                origin.getWorld(), v.x(), v.y(), v.z(), origin.getYaw(), origin.getPitch());
    }

    static Vec absolute(Location point) {
        return new Vec(point.getX(), point.getY(), point.getZ());
    }

    EffectAccess access() {
        return new EffectAccess(session.context, origin.getWorld());
    }
}
