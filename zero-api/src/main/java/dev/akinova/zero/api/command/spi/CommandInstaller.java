package dev.akinova.zero.api.command.spi;

import java.util.List;

/**
 * The platform port that registers compiled command declarations with the server. The composition
 * root compiles nothing itself: the platform implementation owns the compiler and the command map.
 *
 * <p>Audience: platform adapter authors.
 *
 * <p>Lifecycle: created on first use, installed at most once during activation, and closed once by
 * the owning {@code Zero}. Activation installs all declared commands as one group; {@link
 * #register(Object)} installs one additional command at runtime for a {@link
 * dev.akinova.zero.api.runtime.scope.ZeroScope} and returns its individual removal handle. A scoped
 * command is available even when no activation-time command was declared.
 *
 * <p>An activation install that failed declaration validation (or rolled its registrations back)
 * may be retried; after a successful install or after {@link #uninstallAll()}, another install is
 * rejected with {@code ZERO-1201}. Registration and successful installation refresh the command
 * tree of every online player, and so does removal.
 *
 * <p>Thread affinity: GLOBAL for {@link #install(List)}, {@link #register(Object)}, every returned
 * {@link Registration#unregister()} and {@link #uninstallAll()}.
 *
 * @since 0.5.0
 */
public interface CommandInstaller {

    /**
     * Compiles and registers every declaration. Declaration errors are aggregated into a {@link
     * dev.akinova.zero.kernel.runtime.ZeroException} before anything is registered; on failure the
     * installer rolls its own registrations back.
     *
     * @param commandInstances instantiated command declarations
     * @return the number of compiled routes
     */
    int install(List<Object> commandInstances);

    /**
     * Compiles and registers one additional command instance and returns its individual removal
     * handle. The instance must carry the command declaration understood by this installer. Its
     * root and aliases join the same namespace as activation-time commands and server commands;
     * conflicts fail without registering anything. This operation does not count as a second
     * activation install and is allowed while the owning {@code Zero} is active.
     *
     * <p>Removing the command does not interrupt an invocation that already started, and leaves
     * every other command registered.
     *
     * @param commandInstance the command declaration to install
     * @return a handle that removes this command and no other
     * @throws NullPointerException if {@code commandInstance} is {@code null}
     * @throws dev.akinova.zero.kernel.runtime.ZeroException when the declaration is invalid or a
     *     root conflicts with an active or server command
     * @since 0.10.0
     */
    Registration register(Object commandInstance);

    /**
     * Removes every command registered by this installer, cancels command-owned asynchronous work
     * and refreshes the online command trees. Idempotent. After this call the installer is closed:
     * {@link #install(List)} and {@link #register(Object)} fail with {@code ZERO-1201}.
     */
    void uninstallAll();

    /**
     * The removal handle of one runtime-installed command.
     *
     * @since 0.10.0
     */
    interface Registration {

        /**
         * Removes this command and no other. Idempotent; a second call has no effect.
         *
         * <p>Thread affinity: GLOBAL.
         */
        void unregister();
    }
}
