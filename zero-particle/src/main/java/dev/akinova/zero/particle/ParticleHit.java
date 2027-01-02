package dev.akinova.zero.particle;

import org.bukkit.Location;
import org.bukkit.entity.Entity;

/**
 * ParticleHit callback argument. Access the live entity only during this callback.
 *
 * @since 0.13.0
 */
public record ParticleHit(Entity entity, Location location, int tick) {}
