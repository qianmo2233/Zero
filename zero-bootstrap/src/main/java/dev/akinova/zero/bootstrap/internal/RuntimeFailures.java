package dev.akinova.zero.bootstrap.internal;

import dev.akinova.zero.api.runtime.scope.ZeroScope;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.internal.Container;
import dev.akinova.zero.kernel.runtime.internal.RegistrationLedger;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Logs the cleanup failures collected while a runtime closes or rolls back, and keeps the first
 * shutdown failure as the primary exception while attaching the following ones as suppressed.
 */
final class RuntimeFailures {

    private static final String PREFIX = "[Zero] ";
    private static final String CLEANUP_TAG = ErrorCode.SCOPE_CLEANUP_FAILED.tag() + " ";

    private RuntimeFailures() {}

    static void logScopes(Logger logger, List<ZeroScope.Failure> failures) {
        for (ZeroScope.Failure failure : failures) {
            logger.log(
                    Level.WARNING,
                    PREFIX
                            + ErrorCode.SCOPE_CLEANUP_FAILED.code()
                            + " scope cleanup failed in "
                            + failure.scope()
                            + ": "
                            + failure.action(),
                    failure.cause());
        }
    }

    static void logClose(
            Logger logger,
            List<RegistrationLedger.Failure> ledgerFailures,
            List<Container.Failure> containerFailures) {
        for (RegistrationLedger.Failure failure : ledgerFailures) {
            logger.log(
                    Level.WARNING,
                    PREFIX + CLEANUP_TAG + "cleanup failed: " + failure.description(),
                    failure.cause());
        }
        for (Container.Failure failure : containerFailures) {
            logger.log(
                    Level.WARNING,
                    PREFIX + CLEANUP_TAG + "close failed: " + failure.location(),
                    failure.cause());
        }
    }

    /** Keeps the first failure primary and adds the later ones as suppressed. */
    static Throwable chain(Throwable primary, Throwable secondary) {
        if (secondary == null) {
            return primary;
        }
        if (primary == null) {
            return secondary;
        }
        primary.addSuppressed(secondary);
        return primary;
    }

    /** Rethrows a collected cleanup failure without wrapping it in a new exception type. */
    static void rethrow(Throwable failure) {
        if (failure instanceof RuntimeException runtimeFailure) {
            throw runtimeFailure;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        throw new IllegalStateException("unexpected cleanup failure", failure);
    }
}
