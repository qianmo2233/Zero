package dev.akinova.zero.testfixtures.demo;

import dev.akinova.zero.kernel.config.ConfigFile;
import dev.akinova.zero.kernel.config.ConfigModel;
import dev.akinova.zero.kernel.config.Entry;
import dev.akinova.zero.kernel.config.NotEmpty;
import dev.akinova.zero.kernel.config.Pattern;
import dev.akinova.zero.kernel.config.Range;

@ConfigFile("config.yml")
public final class DemoConfig extends ConfigModel {

    @Entry(path = "demo.enabled", comment = "Enable the demo feature.")
    private boolean enabled = true;

    @Entry(path = "demo.max", comment = "Maximum demo count.")
    @Range(min = 1, max = 10)
    private int max = 5;

    @Entry(path = "demo.greeting")
    @Pattern("[A-Za-z ]+")
    @NotEmpty
    private String greeting = "Hello";

    public boolean enabled() {
        return enabled;
    }

    public int max() {
        return max;
    }

    public String greeting() {
        return greeting;
    }
}
