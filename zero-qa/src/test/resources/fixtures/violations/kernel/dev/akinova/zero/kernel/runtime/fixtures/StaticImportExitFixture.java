package dev.akinova.zero.kernel.runtime.fixtures;

import static java.lang.System.exit;

final class StaticImportExitFixture {
    void stop() {
        exit(1);
    }
}
