package dev.akinova.zero.api.particle;

import dev.akinova.zero.api.particle.ParticleCommand.Coordinates;
import java.util.List;
import java.util.Objects;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Vibration;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Immutable, reusable single draw in local coordinates. Samples and count per sample are separate.
 * Derive styles on the caller thread. Server-specific data must belong to the correct context.
 *
 * @since 0.13.0
 */
public final class Shape implements Effect<Playback> {
    /** Local geometry of a single draw. @since 0.13.0 */
    public enum Kind {
        POINT,
        LINE,
        RING,
        SPHERE
    }

    /** Allocation-free coordinate consumer called synchronously in sample order. @since 0.13.0 */
    @FunctionalInterface
    public interface Sample {
        void accept(double x, double y, double z);
    }

    private final Kind kind;
    private final Particle particle;
    private final int samples;
    private final double radius, dx, dy, dz;
    private final Style style;

    private record Style(
            int count,
            double spread,
            double speed,
            Object data,
            int range,
            List<Player> viewers,
            Coordinates position,
            Coordinates delta,
            boolean force,
            String selector) {}

    static Shape command(
            Particle particle,
            Object data,
            Coordinates position,
            Coordinates delta,
            double speed,
            int count,
            boolean force,
            String selector) {
        double spread = delta == null ? 0 : delta.x().value();
        var style =
                new Style(
                        count,
                        spread,
                        speed,
                        copy(data),
                        0,
                        List.of(),
                        position,
                        delta,
                        force,
                        selector);
        Shape shape = new Shape(Kind.POINT, particle, 1, 1, 0, 0, 0, style);
        shape.validate();
        return shape;
    }

    /** Whether this shape has an explicit command position. */
    public boolean hasCoordinates() {
        return style.position != null;
    }

    /** Resolve absolute, relative or local coordinates without changing the supplied anchor. */
    public Location positionAt(Location anchor) {
        return style.position == null ? anchor.clone() : style.position.resolve(anchor);
    }

    /** Resolve the three native delta components. Count zero treats them as direction. */
    public Location deltaAt(Location anchor) {
        return style.delta == null
                ? new Location(anchor.getWorld(), spread(), spread(), spread())
                : style.delta.resolve(anchor);
    }

    public boolean force() {
        return style.force;
    }

    /** Empty for normal builder draws and the default command audience. */
    public java.util.Optional<String> selector() {
        return java.util.Optional.ofNullable(style.selector);
    }

    /** Apply vanilla long distance rendering without changing the audience. */
    public Shape force(boolean value) {
        return with(
                new Style(
                        count(),
                        spread(),
                        speed(),
                        style.data,
                        range(),
                        viewers(),
                        style.position,
                        style.delta,
                        value,
                        style.selector));
    }

    static Shape of(Kind kind, Particle particle, int samples) {
        return new Shape(
                kind,
                Objects.requireNonNull(particle),
                samples,
                1,
                0,
                0,
                0,
                new Style(1, 0, 0, null, 0, List.of(), null, null, false, null));
    }

    private Shape(
            Kind kind,
            Particle particle,
            int samples,
            double radius,
            double dx,
            double dy,
            double dz,
            Style style) {
        this.kind = kind;
        this.particle = particle;
        this.samples = samples;
        this.radius = radius;
        this.dx = dx;
        this.dy = dy;
        this.dz = dz;
        this.style = style;
    }

    private Shape with(Style next) {
        return new Shape(kind, particle, samples, radius, dx, dy, dz, next);
    }

    public Shape asPoint() {
        return kind == Kind.POINT ? this : new Shape(Kind.POINT, particle, 1, 1, 0, 0, 0, style);
    }

    public Kind kind() {
        return kind;
    }

    public Particle particle() {
        return particle;
    }

    public int samples() {
        return samples;
    }

    public double radius() {
        return radius;
    }

    public int count() {
        return style.count;
    }

    public double spread() {
        return style.spread;
    }

    public double speed() {
        return style.speed;
    }

    public int range() {
        return style.range;
    }

    public List<Player> viewers() {
        return style.viewers;
    }

    public Object data() {
        return copy(style.data);
    }

    /** Rebind worldless destinations parsed from command text at draw time. */
    public Object dataAt(Location point) {
        if (style.data instanceof Particle.Trail trail && trail.getTarget().getWorld() == null) {
            Location target = trail.getTarget().clone();
            target.setWorld(point.getWorld());
            return new Particle.Trail(target, trail.getColor(), trail.getDuration());
        }
        if (style.data instanceof Vibration vibration
                && vibration.getDestination()
                        instanceof Vibration.Destination.BlockDestination block) {
            Location target = block.getLocation();
            if (target.getWorld() == null) target.setWorld(point.getWorld());
            return new Vibration(
                    new Vibration.Destination.BlockDestination(target), vibration.getArrivalTime());
        }
        return data();
    }

    private static Object copy(Object value) {
        return switch (value) {
            case ItemStack item -> item.clone();
            case BlockData block -> block.clone();
            case Particle.Trail trail ->
                    new Particle.Trail(
                            trail.getTarget().clone(), trail.getColor(), trail.getDuration());
            case null, default -> value;
        };
    }

    public Shape end(double x, double y, double z) {
        if (kind != Kind.LINE || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z))
            throw new IllegalArgumentException("Expected a finite line endpoint");
        return new Shape(kind, particle, samples, radius, x, y, z, style);
    }

    public Shape radius(double value) {
        if ((kind != Kind.RING && kind != Kind.SPHERE) || !Double.isFinite(value) || value <= 0)
            throw new IllegalArgumentException("Expected a positive ring or sphere radius");
        return new Shape(kind, particle, samples, value, dx, dy, dz, style);
    }

    public Shape samples(int value) {
        if (kind == Kind.POINT || value < 2 || value > 65536)
            throw new IllegalArgumentException("Use 2 to 65536 samples for a line, ring or sphere");
        return new Shape(kind, particle, value, radius, dx, dy, dz, style);
    }

    public Shape count(int value) {
        if (value < 0 || value > 65536)
            throw new IllegalArgumentException("Count must be 0 to 65536");
        return with(
                new Style(
                        value,
                        spread(),
                        speed(),
                        style.data,
                        range(),
                        viewers(),
                        style.position,
                        style.delta,
                        force(),
                        style.selector));
    }

    public Shape spread(double value) {
        if (!Double.isFinite(value) || value < 0)
            throw new IllegalArgumentException("Invalid spread");
        return with(
                new Style(
                        count(),
                        value,
                        speed(),
                        style.data,
                        range(),
                        viewers(),
                        style.position,
                        null,
                        force(),
                        style.selector));
    }

    public Shape speed(double value) {
        if (!Double.isFinite(value) || value < 0)
            throw new IllegalArgumentException("Invalid speed");
        return with(
                new Style(
                        count(),
                        spread(),
                        value,
                        style.data,
                        range(),
                        viewers(),
                        style.position,
                        style.delta,
                        force(),
                        style.selector));
    }

    public Shape color(Color color) {
        Objects.requireNonNull(color);
        return data(particle == Particle.DUST ? new Particle.DustOptions(color, 1f) : color);
    }

    public Shape data(Object data) {
        if (!particle.getDataType().isInstance(data))
            throw new IllegalArgumentException("Wrong data for " + particle);
        return with(
                new Style(
                        count(),
                        spread(),
                        speed(),
                        copy(data),
                        range(),
                        viewers(),
                        style.position,
                        style.delta,
                        force(),
                        style.selector));
    }

    /** Select nearby viewers at the drawing origin. Replaces an explicit audience. */
    public Shape range(int blocks) {
        if (blocks <= 0 || blocks > 4096)
            throw new IllegalArgumentException("Range must be positive");
        return with(
                new Style(
                        count(),
                        spread(),
                        speed(),
                        style.data,
                        blocks,
                        List.of(),
                        style.position,
                        style.delta,
                        force(),
                        null));
    }

    /** Select explicit recipients. Replaces distance selection. */
    public Shape viewers(Player... players) {
        if (players.length == 0) throw new IllegalArgumentException("Empty audience");
        return with(
                new Style(
                        count(),
                        spread(),
                        speed(),
                        style.data,
                        0,
                        List.of(players),
                        style.position,
                        style.delta,
                        force(),
                        null));
    }

    public void validate() {
        if (particle.getDataType() != Void.class && style.data == null)
            throw new IllegalArgumentException("Missing data for " + particle);
        if ((long) samples * Math.max(1, count()) > 65536)
            throw new IllegalArgumentException("Too many particles in one draw");
    }

    @Override
    public Playback start(Effect.Context context) {
        validate();
        return context.once(this);
    }

    /** Closed rings omit the duplicate endpoint. Spheres use a Fibonacci lattice. */
    public void sample(Sample out) {
        for (int i = 0; i < samples; i++) {
            switch (kind) {
                case POINT -> out.accept(0, 0, 0);
                case LINE -> {
                    double t = (double) i / (samples - 1);
                    out.accept(dx * t, dy * t, dz * t);
                }
                case RING -> {
                    double angle = Math.TAU * i / samples;
                    out.accept(radius * Math.cos(angle), 0, radius * Math.sin(angle));
                }
                case SPHERE -> {
                    double y = 1.0 - (2.0 * i + 1) / samples;
                    double r = radius * Math.sqrt(1 - y * y);
                    double angle = i * Math.PI * (3 - Math.sqrt(5));
                    out.accept(r * Math.cos(angle), radius * y, r * Math.sin(angle));
                }
            }
        }
    }
}
