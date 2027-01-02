package com.example.particles;

import dev.akinova.zero.ZeroBuilder;
import dev.akinova.zero.particle.ZeroParticle;
import dev.akinova.zero.platform.paper.ZeroPlugin;

public final class ParticleDemo extends ZeroPlugin {
    @Override
    protected void configure(ZeroBuilder builder) {
        if (!getDataFolder().toPath().resolve("messages/en.yml").toFile().exists()) {
            saveResource("messages/en.yml", false);
        }
        builder.particleExtension(ZeroParticle.extension());
    }
}
