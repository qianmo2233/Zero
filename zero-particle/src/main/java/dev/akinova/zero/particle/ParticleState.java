package dev.akinova.zero.particle;

/**
 * Relative state at the start of one integration step. Safe to retain.
 *
 * @since 0.13.0
 */
public record ParticleState(Vec position, Vec velocity, int age, int lifetime, long index) {
    public ParticleState {
        java.util.Objects.requireNonNull(position);
        java.util.Objects.requireNonNull(velocity);
        if (age < 0 || lifetime < 0) throw new IllegalArgumentException("Negative particle time");
    }

    public ParticleState position(Vec next) {
        return new ParticleState(next, velocity, age, lifetime, index);
    }

    public ParticleState velocity(Vec next) {
        return new ParticleState(position, next, age, lifetime, index);
    }

    public ParticleState lifetime(int ticks) {
        return new ParticleState(position, velocity, age, ticks, index);
    }

    public double x() {
        return position.x();
    }

    public double y() {
        return position.y();
    }

    public double z() {
        return position.z();
    }
}
