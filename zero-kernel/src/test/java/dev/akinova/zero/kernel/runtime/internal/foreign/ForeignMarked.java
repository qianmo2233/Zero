package dev.akinova.zero.kernel.runtime.internal.foreign;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A third-party marker whose nested annotation is also named {@code Command}. The scanner must
 * match the Zero annotation by type, not by simple name, and therefore ignore this class.
 */
public final class ForeignMarked {

    private ForeignMarked() {}

    /** A foreign command annotation that only shares the simple name. */
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.TYPE)
    public @interface Command {}
}

@ForeignMarked.Command
final class ForeignMarkedCommand {}
