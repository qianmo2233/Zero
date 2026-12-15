package dev.akinova.zero.testfixtures.autoscan;

import dev.akinova.zero.Zero;
import dev.akinova.zero.platform.paper.ZeroPlugin;

/** The minimal plugin shape: only the base class, no methods. */
public class AutoScanPlugin extends ZeroPlugin {

    public static Zero OBSERVED;

    @Override
    protected void onZeroEnabled(Zero zero) {
        OBSERVED = zero;
    }
}
