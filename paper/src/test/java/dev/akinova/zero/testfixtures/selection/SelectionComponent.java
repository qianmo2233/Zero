package dev.akinova.zero.testfixtures.selection;

import dev.akinova.zero.api.runtime.selection.SelectionService;
import dev.akinova.zero.kernel.runtime.Component;

/** Captures the injected selection service so the entry test can compare it with the accessor. */
@Component
public final class SelectionComponent {

    /** The service injected by the composition root; reset by the test before each activation. */
    public static SelectionService INJECTED;

    public SelectionComponent(SelectionService selection) {
        INJECTED = selection;
    }
}
