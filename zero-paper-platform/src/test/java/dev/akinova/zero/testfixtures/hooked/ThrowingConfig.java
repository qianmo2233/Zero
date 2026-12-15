package dev.akinova.zero.testfixtures.hooked;

import dev.akinova.zero.kernel.config.ConfigFile;
import dev.akinova.zero.kernel.config.ConfigModel;
import dev.akinova.zero.kernel.config.Entry;

/** A bound configuration whose reload hook can be made to fail. */
@ConfigFile("throwing.yml")
public final class ThrowingConfig extends ConfigModel {

    public static volatile boolean failOnReload;

    @Entry(path = "value")
    private int value = 2;

    public int value() {
        return value;
    }

    @Override
    protected void onReload() {
        if (failOnReload) {
            throw new IllegalStateException("hook failed on purpose");
        }
    }
}
