package dev.akinova.zero.testfixtures.progressive;

import dev.akinova.zero.kernel.runtime.Component;

/** Injects the explicitly declared configuration model. */
@Component
public final class ConfigConsumer {

    public static volatile ProgressiveConfig OBSERVED;

    public ConfigConsumer(ProgressiveConfig config) {
        OBSERVED = config;
    }
}
