package com.example.zeroplain;

import dev.akinova.zero.kernel.config.ConfigFile;
import dev.akinova.zero.kernel.config.ConfigModel;
import dev.akinova.zero.kernel.config.Entry;

/** Declared with {@code builder.config(PlainConfig.class)} and injected into the command. */
@ConfigFile("plain.yml")
public final class PlainConfig extends ConfigModel {

    @Entry(path = "greet.announce", comment = "Send the second, explanatory line.")
    private boolean announce = true;

    public boolean announce() {
        return announce;
    }
}
