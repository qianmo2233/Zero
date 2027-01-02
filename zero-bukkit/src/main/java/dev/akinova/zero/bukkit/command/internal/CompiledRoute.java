package dev.akinova.zero.bukkit.command.internal;

import dev.akinova.zero.api.command.CommandContext;
import dev.akinova.zero.kernel.command.annotation.UsageLimit;
import dev.akinova.zero.kernel.command.internal.RoutePattern;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Objects;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** One executable route: its literal segments, argument specs, method and runtime checks. */
final class CompiledRoute {

    private final RoutePattern pattern;
    private final String usage;
    private final String permission;
    private final String description;
    private final int cooldownSeconds;
    private final String cooldownKey;
    private final UsageLimit.Scope usageLimit;
    private final boolean requireOp;
    private final boolean async;
    private final Method method;
    private final Object target;
    private final List<ArgumentSpec> specs;
    private final int senderIndex;
    private final int contextIndex;
    private final Class<?> senderType;
    private final int[] parameterToSpec;

    CompiledRoute(
            RoutePattern pattern,
            String usage,
            String permission,
            String description,
            int cooldownSeconds,
            String cooldownKey,
            UsageLimit.Scope usageLimit,
            boolean requireOp,
            boolean async,
            Method method,
            Object target,
            List<ArgumentSpec> specs,
            int senderIndex,
            int contextIndex,
            Class<?> senderType,
            int[] parameterToSpec) {
        this.pattern = pattern;
        this.usage = usage;
        this.permission = permission;
        this.description = description;
        this.cooldownSeconds = cooldownSeconds;
        this.cooldownKey = cooldownKey;
        this.usageLimit = usageLimit;
        this.requireOp = requireOp;
        this.async = async;
        this.method = method;
        this.target = target;
        this.specs = List.copyOf(specs);
        this.senderIndex = senderIndex;
        this.contextIndex = contextIndex;
        this.senderType = Objects.requireNonNull(senderType, "senderType");
        this.parameterToSpec = parameterToSpec.clone();
    }

    String path() {
        return pattern.path();
    }

    String usage() {
        return usage;
    }

    String permission() {
        return permission;
    }

    String description() {
        return description;
    }

    int cooldownSeconds() {
        return cooldownSeconds;
    }

    String cooldownKey() {
        return cooldownKey;
    }

    UsageLimit.Scope usageLimit() {
        return usageLimit;
    }

    boolean requireOp() {
        return requireOp;
    }

    boolean async() {
        return async;
    }

    List<ArgumentSpec> specs() {
        return specs;
    }

    RoutePattern pattern() {
        return pattern;
    }

    boolean canSee(CommandSender sender) {
        if (requireOp && !sender.isOp()) {
            return false;
        }
        if (!senderType.isInstance(sender)) {
            return false;
        }
        return permission.isEmpty() || sender.hasPermission(permission);
    }

    Object[] bind(
            CommandSender sender, String label, List<String> rawArgs, RoutePattern.Match match) {
        CommandContext context =
                new CommandContext(
                        sender,
                        sender instanceof Player player ? player : null,
                        label,
                        path(),
                        rawArgs);
        Object[] arguments = new Object[parameterToSpec.length];
        for (int index = 0; index < arguments.length; index++) {
            if (index == senderIndex) {
                arguments[index] = bindSender(sender, index);
            } else if (index == contextIndex) {
                arguments[index] = context;
            } else {
                int specIndex = parameterToSpec[index];
                if (specIndex < 0) {
                    // Defensive: a declaration bug must become a ZERO-1103 receipt, never an
                    // IndexOutOfBoundsException escaping command dispatch.
                    throw new CommandFailure(
                            ErrorCode.INVALID_ARGUMENT,
                            "Argument '"
                                    + method.getParameters()[index].getName()
                                    + "' is not bound to this route");
                }
                ArgumentSpec spec = specs.get(specIndex);
                try {
                    arguments[index] = spec.parse(match.captured().get(specIndex), sender);
                } catch (CommandFailure failure) {
                    throw failure;
                } catch (IllegalArgumentException failure) {
                    throw new CommandFailure(
                            ErrorCode.INVALID_ARGUMENT,
                            "Invalid <" + spec.name() + ">: " + failure.getMessage());
                } catch (RuntimeException failure) {
                    // A custom ArgumentType parser (or a built-in helper such as the duration
                    // arithmetic) may throw anything; the documented contract turns every parser
                    // failure into a ZERO-1103 binding receipt instead of crashing dispatch.
                    throw new CommandFailure(
                            ErrorCode.INVALID_ARGUMENT,
                            "Invalid <"
                                    + spec.name()
                                    + ">: "
                                    + failure.getClass().getSimpleName()
                                    + (failure.getMessage() == null
                                            ? ""
                                            : ": " + failure.getMessage()));
                }
            }
        }
        return arguments;
    }

    void invoke(Object[] arguments) {
        try {
            method.invoke(target, arguments);
        } catch (InvocationTargetException exception) {
            throw new CommandFailure(
                    ErrorCode.COMMAND_EXECUTION_FAILED,
                    "Command method failed: " + describe(exception.getCause()),
                    exception.getCause());
        } catch (IllegalAccessException exception) {
            throw new CommandFailure(
                    ErrorCode.COMMAND_EXECUTION_FAILED,
                    "Command method is not accessible",
                    exception);
        }
    }

    private Object bindSender(CommandSender sender, int index) {
        Class<?> type = method.getParameterTypes()[index];
        if (!type.isInstance(sender)) {
            String expected = type == Player.class ? "a player" : type.getSimpleName() + " senders";
            throw new CommandFailure(
                    ErrorCode.SENDER_MISMATCH, "This command can only be run by " + expected);
        }
        return type.cast(sender);
    }

    private static String describe(Throwable throwable) {
        String message = throwable.getMessage();
        return throwable.getClass().getSimpleName() + (message == null ? "" : ": " + message);
    }
}
