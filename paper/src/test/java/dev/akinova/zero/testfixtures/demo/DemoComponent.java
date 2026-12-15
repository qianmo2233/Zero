package dev.akinova.zero.testfixtures.demo;

import dev.akinova.zero.Zero;
import dev.akinova.zero.api.text.Messages;
import dev.akinova.zero.kernel.runtime.Component;
import dev.akinova.zero.kernel.runtime.PostConstruct;
import dev.akinova.zero.kernel.runtime.PreDestroy;
import java.util.concurrent.atomic.AtomicInteger;

@Component
public final class DemoComponent {

    public static final AtomicInteger CONSTRUCTED = new AtomicInteger();
    public static final AtomicInteger INITIALISED = new AtomicInteger();
    public static final AtomicInteger DESTROYED = new AtomicInteger();

    public static volatile DemoConfig CONFIG;

    private final Messages messages;
    private final Zero zero;

    public DemoComponent(DemoConfig config, Messages messages, Zero zero) {
        CONFIG = config;
        this.messages = messages;
        this.zero = zero;
        CONSTRUCTED.incrementAndGet();
    }

    @PostConstruct
    void init() {
        if (messages == null || zero == null) {
            throw new IllegalStateException("injection failed");
        }
        INITIALISED.incrementAndGet();
    }

    @PreDestroy
    void destroy() {
        DESTROYED.incrementAndGet();
    }
}
