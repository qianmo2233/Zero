package dev.akinova.zero.kernel.runtime.internal;

import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.*;
import java.util.function.Supplier;

/** Typed method bindings for optional component contributions. */
public final class ComponentFactories {
    private ComponentFactories() {}

    public record Binding<A, T>(A annotation, String location, Supplier<T> create) {}

    public static <A extends Annotation, T> List<Binding<A, T>> bind(
            List<Object> instances, Class<A> annotation, Class<T> type) {
        List<Binding<A, T>> result = new ArrayList<>();
        for (Object instance : instances) {
            for (Method method :
                    Reflection.annotatedMethods(instance.getClass(), annotation, true)) {
                if (method.isBridge() || method.isSynthetic()) continue;
                String location = Reflection.describe(method);
                if (Modifier.isStatic(method.getModifiers())
                        || method.getParameterCount() != 0
                        || method.getReturnType() != type)
                    throw new ZeroException(
                            ErrorCode.DECLARATION_FAILED,
                            "Expected a no-argument instance method returning "
                                    + type.getName()
                                    + " at "
                                    + location);
                Reflection.makeAccessible(method);
                result.add(
                        new Binding<>(
                                method.getAnnotation(annotation),
                                location,
                                () -> {
                                    try {
                                        return Objects.requireNonNull(
                                                type.cast(
                                                        Reflection.invoke(
                                                                method, instance, new Object[0])),
                                                "Missing definition: " + location);
                                    } catch (ReflectiveOperationException e) {
                                        throw new IllegalStateException(
                                                location + ": " + Reflection.causeSummary(e), e);
                                    }
                                }));
            }
        }
        return result;
    }
}
