package dev.akinova.zero.bukkit.command.internal;

import dev.akinova.zero.api.command.CommandContext;
import dev.akinova.zero.api.command.SuggestionProvider;
import dev.akinova.zero.kernel.command.ArgumentType;
import dev.akinova.zero.kernel.command.annotation.Arg;
import dev.akinova.zero.kernel.command.annotation.Async;
import dev.akinova.zero.kernel.command.annotation.Command;
import dev.akinova.zero.kernel.command.annotation.Cooldown;
import dev.akinova.zero.kernel.command.annotation.Sender;
import dev.akinova.zero.kernel.command.annotation.Subcommand;
import dev.akinova.zero.kernel.command.annotation.UsageLimit;
import dev.akinova.zero.kernel.command.internal.CommandNames;
import dev.akinova.zero.kernel.command.internal.RoutePattern;
import dev.akinova.zero.kernel.command.internal.RoutePattern.Segment;
import dev.akinova.zero.kernel.runtime.Diagnostics;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bukkit.command.CommandSender;

/**
 * Compiles annotated command classes into routes. It validates the whole declaration and aggregates
 * problems in the supplied diagnostics; it never registers anything with the server.
 */
final class CommandCompiler {

    private static final Set<String> BUILT_IN_SUGGESTIONS =
            Set.of("players", "worlds", "materials", "booleans");

    private final Map<Class<?>, ArgumentType<?>> customTypes;
    private final Map<String, SuggestionProvider> suggestions;
    private final Set<String> cooldownKeys;

    CommandCompiler(
            Map<Class<?>, ArgumentType<?>> customTypes,
            Map<String, SuggestionProvider> suggestions,
            Set<String> cooldownKeys) {
        this.customTypes = customTypes;
        this.suggestions = suggestions;
        this.cooldownKeys = Set.copyOf(cooldownKeys);
    }

    CompiledCommand compile(
            Object target, Class<?> type, Diagnostics diagnostics, Set<String> usedRootNames) {
        Command root = type.getAnnotation(Command.class);
        String location = type.getName();
        if (root == null) {
            diagnostics.add(ErrorCode.DECLARATION_FAILED, location, "missing @Command annotation");
            return new CompiledCommand("", List.of(), "", "", false, List.of());
        }

        CommandNames names = CommandNames.compile(root, location, diagnostics, usedRootNames);

        List<CompiledRoute> routes = new ArrayList<>();
        Set<String> routePaths = new HashSet<>();
        for (Method method : annotatedMethods(type)) {
            CompiledRoute route = compileRoute(target, type, root, method, diagnostics);
            if (route == null) {
                continue;
            }
            if (!routePaths.add(route.path())) {
                diagnostics.add(
                        ErrorCode.DUPLICATE_ROUTE,
                        type.getName() + "#" + method.getName(),
                        "duplicate route: " + (route.path().isEmpty() ? "<root>" : route.path()));
                continue;
            }
            routes.add(route);
        }
        if (routes.isEmpty()) {
            diagnostics.add(
                    ErrorCode.DECLARATION_FAILED,
                    location,
                    "a command needs at least one valid route");
        }
        return new CompiledCommand(
                names.name(),
                names.aliases(),
                root.permission().trim(),
                root.description(),
                root.requireOp(),
                List.copyOf(routes));
    }

    private CompiledRoute compileRoute(
            Object target, Class<?> type, Command root, Method method, Diagnostics diagnostics) {
        String location = type.getName() + "#" + method.getName();
        Subcommand subcommand = method.getAnnotation(Subcommand.class);
        if (!Modifier.isPublic(method.getModifiers())) {
            diagnostics.add(
                    ErrorCode.NON_PUBLIC_SUBCOMMAND,
                    location,
                    "@Subcommand methods must be public");
            return null;
        }
        if (Modifier.isStatic(method.getModifiers())) {
            diagnostics.add(
                    ErrorCode.DECLARATION_FAILED,
                    location,
                    "@Subcommand methods must not be static");
            return null;
        }
        if (method.getReturnType() != void.class) {
            diagnostics.add(
                    ErrorCode.DECLARATION_FAILED, location, "@Subcommand methods must return void");
            return null;
        }

        RoutePattern pattern = RoutePattern.compile(subcommand.value(), location, diagnostics);
        if (pattern == null) {
            return null;
        }

        Parameter[] parameters = method.getParameters();
        int[] parameterToSpec = new int[parameters.length];
        java.util.Arrays.fill(parameterToSpec, -1);
        int senderIndex = -1;
        int contextIndex = -1;
        Map<String, Integer> argumentParameters = new LinkedHashMap<>();
        for (int index = 0; index < parameters.length; index++) {
            Parameter parameter = parameters[index];
            Class<?> parameterType = parameter.getType();
            if (parameter.isAnnotationPresent(Sender.class)) {
                if (senderIndex >= 0) {
                    diagnostics.add(
                            ErrorCode.DECLARATION_FAILED,
                            location,
                            "more than one sender parameter");
                }
                if (!CommandSender.class.isAssignableFrom(parameterType)) {
                    diagnostics.add(
                            ErrorCode.DECLARATION_FAILED,
                            location,
                            "@Sender must be a CommandSender subtype, got "
                                    + parameterType.getSimpleName());
                }
                senderIndex = index;
            } else if (parameterType == CommandContext.class) {
                if (contextIndex >= 0) {
                    diagnostics.add(
                            ErrorCode.DECLARATION_FAILED,
                            location,
                            "more than one context parameter");
                }
                contextIndex = index;
            } else {
                Arg arg = parameter.getAnnotation(Arg.class);
                if (arg == null && CommandSender.class.isAssignableFrom(parameterType)) {
                    if (senderIndex >= 0) {
                        diagnostics.add(
                                ErrorCode.DECLARATION_FAILED,
                                location,
                                "more than one sender parameter");
                    }
                    senderIndex = index;
                    continue;
                }
                if (arg == null) {
                    diagnostics.add(
                            ErrorCode.DECLARATION_FAILED,
                            location,
                            "parameter "
                                    + parameter.getName()
                                    + " needs @Arg, @Sender or a CommandSender type");
                    continue;
                }
                String argumentName =
                        arg.value().isBlank() ? parameter.getName() : arg.value().trim();
                if (argumentParameters.putIfAbsent(argumentName, index) != null) {
                    // Two parameters declaring the same @Arg name would shadow one binding slot and
                    // crash dispatch later; reject the declaration before anything is registered.
                    diagnostics.add(
                            ErrorCode.INVALID_ARGUMENT,
                            location,
                            "duplicate @Arg name '"
                                    + argumentName
                                    + "' on parameters "
                                    + parameters[argumentParameters.get(argumentName)].getName()
                                    + " and "
                                    + parameter.getName());
                }
            }
        }

        List<ArgumentSpec> specs = new ArrayList<>();
        Set<Integer> usedParameters = new HashSet<>();
        for (Segment token : pattern.segments()) {
            if (token.literal() != null) continue;
            Integer parameterIndex = argumentParameters.get(token.name());
            if (parameterIndex == null) {
                diagnostics.add(
                        ErrorCode.INVALID_ARGUMENT,
                        location,
                        "route argument <" + token.name() + "> has no matching @Arg parameter");
                continue;
            }
            if (!usedParameters.add(parameterIndex)) {
                diagnostics.add(
                        ErrorCode.INVALID_ARGUMENT,
                        location,
                        "parameter " + parameters[parameterIndex].getName() + " is bound twice");
                continue;
            }
            ArgumentSpec spec =
                    createSpec(parameters[parameterIndex], token, location, diagnostics);
            if (spec == null) {
                continue;
            }
            specs.add(spec);
            parameterToSpec[parameterIndex] = token.specIndex();
        }
        for (Map.Entry<String, Integer> entry : argumentParameters.entrySet()) {
            if (!usedParameters.contains(entry.getValue())) {
                diagnostics.add(
                        ErrorCode.INVALID_ARGUMENT,
                        location,
                        "@Arg '" + entry.getKey() + "' does not appear in the route format");
            }
        }
        if (specs.size() != pattern.segments().size() - pattern.literalCount()) {
            return null;
        }

        String usage = subcommand.value().trim();
        String permission =
                subcommand.permission().trim().isEmpty()
                        ? root.permission().trim()
                        : subcommand.permission().trim();
        int cooldown = 0;
        String cooldownKey = "";
        Cooldown cooldownAnnotation = method.getAnnotation(Cooldown.class);
        if (cooldownAnnotation != null) {
            cooldown = cooldownAnnotation.value();
            cooldownKey = cooldownAnnotation.key().trim();
            if (!cooldownKey.isEmpty() && cooldown > 0) {
                diagnostics.add(
                        ErrorCode.DECLARATION_FAILED,
                        location,
                        "@Cooldown takes either value or key, not both");
            } else if (cooldownKey.isEmpty() && cooldown <= 0) {
                diagnostics.add(
                        ErrorCode.DECLARATION_FAILED,
                        location,
                        "@Cooldown needs a positive value or a key");
            } else if (cooldown < 0) {
                diagnostics.add(
                        ErrorCode.DECLARATION_FAILED, location, "@Cooldown must be positive");
            } else if (!cooldownKey.isEmpty() && !cooldownKeys.contains(cooldownKey)) {
                diagnostics.add(
                        ErrorCode.DECLARATION_FAILED,
                        location,
                        "unknown cooldown key '" + cooldownKey + "'");
            }
        }
        UsageLimit usageLimit = method.getAnnotation(UsageLimit.class);
        boolean async = method.isAnnotationPresent(Async.class);
        method.setAccessible(true);
        return new CompiledRoute(
                pattern,
                usage,
                permission,
                subcommand.description(),
                cooldown,
                cooldownKey,
                usageLimit == null ? null : usageLimit.value(),
                subcommand.requireOp(),
                async,
                method,
                target,
                List.copyOf(specs),
                senderIndex,
                contextIndex,
                senderIndex >= 0 ? parameters[senderIndex].getType() : CommandSender.class,
                parameterToSpec);
    }

    private ArgumentSpec createSpec(
            Parameter parameter, Segment token, String location, Diagnostics diagnostics) {
        Class<?> type = parameter.getType();
        Arg arg = parameter.getAnnotation(Arg.class);
        String argumentName = arg.value().isBlank() ? parameter.getName() : arg.value().trim();
        ArgumentType<?> custom = customTypes.get(type);
        if (custom == null && !ArgumentParsers.supports(type) && !ArgumentParsers.isGreedy(type)) {
            diagnostics.add(
                    ErrorCode.INVALID_ARGUMENT,
                    location,
                    "unknown argument type "
                            + type.getSimpleName()
                            + " for <"
                            + argumentName
                            + ">");
            return null;
        }
        if (token.greedy() && !ArgumentParsers.isGreedy(type)) {
            diagnostics.add(
                    ErrorCode.INVALID_ARGUMENT,
                    location,
                    "greedy argument <" + argumentName + "> needs String[], List<String> or Text");
            return null;
        }
        if (!token.greedy() && ArgumentParsers.isGreedy(type)) {
            diagnostics.add(
                    ErrorCode.INVALID_ARGUMENT,
                    location,
                    "argument <" + argumentName + "> needs the greedy ... suffix");
            return null;
        }
        String defaultValue = arg.defaultValue();
        if (token.optional() && !token.greedy() && defaultValue.isEmpty()) {
            diagnostics.add(
                    ErrorCode.INVALID_ARGUMENT,
                    location,
                    "optional argument <" + argumentName + "> needs a defaultValue");
            return null;
        }
        String suggest = arg.suggest().trim();
        if (!suggest.isEmpty()
                && !BUILT_IN_SUGGESTIONS.contains(suggest)
                && !suggestions.containsKey(suggest)) {
            diagnostics.add(
                    ErrorCode.INVALID_ARGUMENT,
                    location,
                    "unknown suggestion key '" + suggest + "' for <" + argumentName + ">");
            return null;
        }
        return new ArgumentSpec(argumentName, type, token.greedy(), defaultValue, suggest, custom);
    }

    private static List<Method> annotatedMethods(Class<?> type) {
        List<Class<?>> hierarchy = new ArrayList<>();
        for (Class<?> current = type;
                current != null && current != Object.class;
                current = current.getSuperclass()) {
            hierarchy.add(0, current);
        }
        List<Method> methods = new ArrayList<>();
        for (Class<?> current : hierarchy) {
            for (Method method : current.getDeclaredMethods()) {
                if (method.isAnnotationPresent(Subcommand.class) && !method.isSynthetic()) {
                    methods.add(method);
                }
            }
        }
        return methods;
    }
}
