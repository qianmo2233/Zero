package com.example.zerodemo;

import dev.akinova.zero.Zero;
import dev.akinova.zero.kernel.runtime.Component;
import dev.akinova.zero.kernel.runtime.Scheduled;

/** A scheduled component method; the runtime owns the task and cancels it on close. */
@Component
public final class Heartbeat {

    private final Zero zero;

    public Heartbeat(Zero zero) {
        this.zero = zero;
    }

    @Scheduled(delayKey = "demo.heartbeat-delay", periodKey = "demo.heartbeat")
    void heartbeat() {
        zero.logger().fine("Zero demo heartbeat");
    }
}
