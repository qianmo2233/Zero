package dev.akinova.zero.particle;

/**
 * Immutable local coordinates in blocks. Pure math, safe on any thread.
 *
 * @since 0.13.0
 */
public record Vec(double x, double y, double z) {
    public static final Vec ZERO = new Vec(0, 0, 0);

    public Vec {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z))
            throw new IllegalArgumentException("Non-finite coordinates");
    }

    public Vec add(Vec v) {
        return new Vec(x + v.x, y + v.y, z + v.z);
    }

    public Vec subtract(Vec v) {
        return new Vec(x - v.x, y - v.y, z - v.z);
    }

    public Vec scale(double k) {
        return new Vec(x * k, y * k, z * k);
    }

    public double length() {
        return Math.hypot(Math.hypot(x, y), z);
    }

    public Vec unit() {
        double l = length();
        return l == 0 ? ZERO : scale(1 / l);
    }

    public double dot(Vec v) {
        return x * v.x + y * v.y + z * v.z;
    }

    public Vec rotateY(double angle) {
        double c = Math.cos(angle), s = Math.sin(angle);
        return new Vec(x * c - z * s, y, x * s + z * c);
    }

    public Vec rotateX(double angle) {
        double c = Math.cos(angle), s = Math.sin(angle);
        return new Vec(x, y * c - z * s, y * s + z * c);
    }

    public Vec rotateZ(double angle) {
        double c = Math.cos(angle), s = Math.sin(angle);
        return new Vec(x * c - y * s, x * s + y * c, z);
    }

    public Vec lerp(Vec other, double fraction) {
        return add(other.subtract(this).scale(fraction));
    }
}
