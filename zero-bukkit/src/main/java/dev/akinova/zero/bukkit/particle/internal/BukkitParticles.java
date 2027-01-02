package dev.akinova.zero.bukkit.particle.internal;

import dev.akinova.zero.api.particle.*;
import dev.akinova.zero.api.runtime.execution.ExecutionService;
import dev.akinova.zero.api.runtime.execution.Executor;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import dev.akinova.zero.kernel.runtime.spi.TaskHandle;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

/** The platform adapter. One queue per plugin, including when two regions race on first use. */
public final class BukkitParticles implements Particles {
    private final ExecutionService execution;
    private final Extension extension;
    private final List<Request> pending = new ArrayList<>();
    private volatile boolean closed;
    private Engine engine;
    private TaskHandle initializing;

    private record Request(Consumer<Engine> ready, Consumer<Throwable> failed) {}

    public BukkitParticles(ExecutionService execution, Extension extension) {
        this.execution = Objects.requireNonNull(execution);
        this.extension = extension;
    }

    private void check() {
        if (closed) throw new ZeroException(ErrorCode.LIFECYCLE_CLOSED, "Particle service closed");
    }

    @Override
    public <H extends Playback> H play(Location center, Effect<H> effect) {
        check();
        Location copy = center.clone();
        copy.checkFinite();
        Objects.requireNonNull(copy.getWorld(), "Missing particle world");
        return effect.start(new Target(execution.region(copy), copy::clone, null));
    }

    @Override
    public <H extends Playback> H play(Entity entity, Effect<H> effect) {
        check();
        return effect.start(new Target(execution.entity(entity), entity::getLocation, entity));
    }

    private final class Target implements Effect.Context {
        private final Executor anchor;
        private final Supplier<Location> origin;

        private final Entity source;

        @Override
        public boolean isAnchor(Entity entity) {
            return entity == source;
        }

        Target(Executor anchor, Supplier<Location> origin, Entity source) {
            this.source = source;
            this.anchor = anchor;
            this.origin = origin;
        }

        @Override
        public Executor anchor() {
            return anchor;
        }

        @Override
        public Location origin() {
            return origin.get();
        }

        @Override
        public ExecutionService executors() {
            return execution;
        }

        @Override
        public void initialize(Consumer<Engine> ready, Consumer<Throwable> failed) {
            request(new Request(ready, failed));
        }

        @Override
        public Playback once(Shape shape) {
            Single ticket = new Single();
            ticket.handle =
                    anchor.submit(
                                    () -> {
                                        if (!ticket.begin()) return false;
                                        try {
                                            draw(origin(), shape);
                                            ticket.finish(null);
                                        } catch (RuntimeException e) {
                                            ticket.finish(e);
                                            throw e;
                                        }
                                        return true;
                                    })
                            .onError(ticket::finish)
                            .handle();
            return ticket;
        }

        @Override
        public void draw(Location anchor, Shape shape) {
            check();
            shape.validate();
            Location location = shape.hasCoordinates() ? shape.positionAt(anchor) : anchor;

            location.checkFinite();
            World world = Objects.requireNonNull(location.getWorld());
            var builder =
                    shape.particle()
                            .builder()
                            .location(location)
                            .force(shape.force())
                            .count(shape.count())
                            .speed(shape.speed());
            if (shape.hasCoordinates()) {
                Location delta = shape.deltaAt(anchor);
                delta.checkFinite();
                builder.offset(delta.getX(), delta.getY(), delta.getZ());
            } else builder.offset(shape.spread(), shape.spread(), shape.spread());
            if (!shape.viewers().isEmpty()) builder.receivers(shape.viewers());
            else if (shape.range() > 0) {
                int r = shape.range();
                if (!Bukkit.isOwnedByCurrentRegion(
                        world, location.getBlockX() >> 4, location.getBlockZ() >> 4, (r + 15) / 16))
                    throw new IllegalStateException(
                            "Particle viewer query exceeds the current region");
                builder.receivers(r, true);
            } else if (shape.selector().isPresent()) {
                String selector = shape.selector().orElseThrow();
                if (!selector.equals("@a")) {
                    List<Player> targets = select(anchor, selector);
                    if (targets.isEmpty()) return;
                    builder.receivers(targets);
                }
            }
            Object data = shape.dataAt(location);
            if (data != null) builder.data(data);
            double ox = location.getX(), oy = location.getY(), oz = location.getZ();
            shape.sample((x, y, z) -> builder.location(world, ox + x, oy + y, oz + z).spawn());
        }

        private List<Player> select(Location anchor, String selector) {
            if (selector.equals("@s"))
                return source instanceof Player player ? List.of(player) : List.of();
            if (!selector.startsWith("@")) {
                Player named =
                        selector.indexOf('-') >= 0
                                ? Bukkit.getPlayer(UUID.fromString(selector))
                                : Bukkit.getPlayerExact(selector);
                return named == null ? List.of() : List.of(named);
            }
            if (source != null) {
                return Bukkit.selectEntities(source, selector).stream()
                        .filter(Player.class::isInstance)
                        .map(Player.class::cast)
                        .toList();
            }
            if (selector.equals("@p") || selector.equals("@r")) {
                var players =
                        Objects.requireNonNull(anchor.getWorld()).getPlayers().stream()
                                .filter(Bukkit::isOwnedByCurrentRegion)
                                .toList();
                if (players.isEmpty()) return List.of();
                if (selector.equals("@r"))
                    return List.of(
                            players.get(
                                    java.util.concurrent.ThreadLocalRandom.current()
                                            .nextInt(players.size())));
                return players.stream()
                        .min(
                                Comparator.comparingDouble(
                                        p -> p.getLocation().distanceSquared(anchor)))
                        .stream()
                        .toList();
            }
            if (selector.matches("@[ap]\\[distance=\\.\\.[0-9]+\\]")) {
                int radius =
                        Integer.parseInt(
                                selector.substring(
                                        "@a[distance=..".length(), selector.length() - 1));
                World world = Objects.requireNonNull(anchor.getWorld());
                if (radius > 4096
                        || !Bukkit.isOwnedByCurrentRegion(
                                world,
                                anchor.getBlockX() >> 4,
                                anchor.getBlockZ() >> 4,
                                (radius + 15) / 16))
                    throw new IllegalArgumentException("Particle selector exceeds owning region");
                var players =
                        world.getNearbyPlayers(anchor, radius).stream()
                                .filter(
                                        player ->
                                                player.getLocation().distanceSquared(anchor)
                                                        <= (double) radius * radius);
                return selector.startsWith("@p")
                        ? players
                                .min(
                                        Comparator.comparingDouble(
                                                p -> p.getLocation().distanceSquared(anchor)))
                                .stream()
                                .toList()
                        : players.toList();
            }
            throw new IllegalArgumentException(
                    "Filtered viewer selectors require an entity anchor");
        }
    }

    private void request(Request request) {
        Engine current;
        synchronized (this) {
            check();
            if (extension == null)
                throw new IllegalStateException(
                        "Register builder.particleExtension(ZeroParticle.extension()) before playing animations");
            current = engine;
            if (current == null) {
                if (initializing == null) initializing = execution.global().execute(this::open);
                pending.add(request);
                return;
            }
        }
        deliver(request, current);
    }

    private void deliver(Request request, Engine current) {
        try {
            check();
            request.ready.accept(current);
        } catch (RuntimeException error) {
            request.failed.accept(error);
        }
    }

    private void open() {
        Engine created = null;
        Throwable problem = null;
        try {
            created = Objects.requireNonNull(extension.open(), "Missing particle engine");
        } catch (RuntimeException | Error failure) {
            problem = failure;
        }
        List<Request> batch;
        boolean discard;
        synchronized (this) {
            discard = closed;
            if (!discard) engine = created;
            batch = List.copyOf(pending);
            pending.clear();
            initializing = null;
        }
        if (discard && created != null) created.close();
        for (Request request : batch) {
            if (problem != null) request.failed.accept(problem);
            else deliver(request, created);
        }
        if (problem instanceof Error error) throw error;
    }

    @Override
    public void close() {
        Engine current;
        List<Request> batch;
        TaskHandle init;
        synchronized (this) {
            if (closed) return;
            closed = true;
            current = engine;
            engine = null;
            init = initializing;
            initializing = null;
            batch = List.copyOf(pending);
            pending.clear();
        }
        if (init != null) init.cancel();
        for (Request request : batch)
            request.failed.accept(new CancellationException("Particle service closed"));
        if (current != null) current.close();
    }

    private static final class Single implements Playback {
        private volatile TaskHandle handle;
        private volatile State state = State.PENDING;
        private volatile Throwable problem;

        @Override
        public State state() {
            return state;
        }

        @Override
        public Optional<Throwable> failure() {
            return Optional.ofNullable(problem);
        }

        synchronized boolean begin() {
            if (done()) return false;
            state = State.RUNNING;
            return true;
        }

        synchronized void finish(Throwable cause) {
            if (done()) return;
            if (cause instanceof CancellationException) {
                state = State.STOPPED;
                return;
            }
            problem = cause;
            state = cause == null ? State.FINISHED : State.FAILED;
        }

        @Override
        public void stop() {
            synchronized (this) {
                if (done()) return;
                state = State.STOPPED;
            }
            handle.cancel();
        }
    }
}
