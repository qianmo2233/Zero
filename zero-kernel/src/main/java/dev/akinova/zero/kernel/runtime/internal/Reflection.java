package dev.akinova.zero.kernel.runtime.internal;

import java.lang.annotation.Annotation;
import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Reflection helpers confined to the container; they never reach JDK internals or server code. */
final class Reflection {

    private Reflection() {}

    static void makeAccessible(AccessibleObject member) {
        member.setAccessible(true);
    }

    static Object construct(Constructor<?> constructor, Object[] arguments)
            throws ReflectiveOperationException {
        try {
            return constructor.newInstance(arguments);
        } catch (InvocationTargetException exception) {
            throw new ReflectiveOperationException(
                    "constructor threw", exception.getTargetException());
        } catch (IllegalArgumentException exception) {
            throw new ReflectiveOperationException(
                    "invalid constructor arguments for " + describe(constructor), exception);
        }
    }

    static Object invoke(Method method, Object target, Object[] arguments)
            throws ReflectiveOperationException {
        try {
            return method.invoke(target, arguments);
        } catch (InvocationTargetException exception) {
            throw new ReflectiveOperationException("method threw", exception.getTargetException());
        } catch (IllegalArgumentException exception) {
            throw new ReflectiveOperationException(
                    "invalid arguments for " + describe(method), exception);
        }
    }

    static void setField(Field field, Object target, Object value)
            throws ReflectiveOperationException {
        try {
            field.set(target, value);
        } catch (IllegalAccessException exception) {
            throw new ReflectiveOperationException("cannot write field", exception);
        } catch (IllegalArgumentException exception) {
            throw new ReflectiveOperationException("cannot write field", exception);
        }
    }

    /**
     * Selects the annotated methods of one type with the most-derived declaration winning per
     * signature. A subclass that re-annotates an inherited lifecycle or scheduled method therefore
     * runs it once instead of once per declaration; an override without the annotation keeps the
     * inherited annotated declaration (virtual dispatch runs the override once).
     *
     * @param type the component class
     * @param annotation the lifecycle or injection annotation
     * @param baseFirst whether the returned list starts at the root class or at the subclass
     * @return the selected methods
     */
    static List<Method> annotatedMethods(
            Class<?> type, Class<? extends Annotation> annotation, boolean baseFirst) {
        List<Class<?>> hierarchy = new ArrayList<>();
        for (Class<?> current = type;
                current != null && current != Object.class;
                current = current.getSuperclass()) {
            hierarchy.add(current);
        }
        List<List<Method>> perClass = new ArrayList<>();
        Set<String> claimed = new HashSet<>();
        for (int index = hierarchy.size() - 1; index >= 0; index--) {
            List<Method> selected = new ArrayList<>();
            for (Method method : hierarchy.get(index).getDeclaredMethods()) {
                if (method.isAnnotationPresent(annotation) && claimed.add(signature(method))) {
                    selected.add(method);
                }
            }
            perClass.add(selected);
        }
        List<Method> methods = new ArrayList<>();
        if (baseFirst) {
            for (int index = perClass.size() - 1; index >= 0; index--) {
                methods.addAll(perClass.get(index));
            }
        } else {
            for (List<Method> selected : perClass) {
                methods.addAll(selected);
            }
        }
        return methods;
    }

    private static String signature(Method method) {
        return method.getName() + Arrays.toString(method.getParameterTypes());
    }

    static String describe(Class<?> type) {
        return type.getName();
    }

    static String describe(Method method) {
        return method.getDeclaringClass().getName() + "#" + method.getName();
    }

    static String describe(Constructor<?> constructor) {
        return constructor.getDeclaringClass().getName() + "#<init>";
    }

    static String causeSummary(Throwable throwable) {
        Throwable cause = throwable;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        String message = cause.getMessage();
        return cause.getClass().getSimpleName()
                + (message == null || message.isBlank() ? "" : ": " + message);
    }
}
