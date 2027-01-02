package dev.akinova.zero.kernel.data.internal;

import dev.akinova.zero.kernel.data.Entity;
import dev.akinova.zero.kernel.data.Table;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/** Declaration rules shared by storage backends. Member discovery and access stay in adapters. */
public final class EntityRules {
    private static final Pattern TABLE = Pattern.compile("[a-z0-9_]+");
    private static final Pattern COLUMN = Pattern.compile("[A-Za-z0-9_-]+");

    private EntityRules() {}

    public static String tableName(Class<?> type, String storageName) {
        Table table = type.getAnnotation(Table.class);
        if (table == null) {
            throw invalid(type, "missing @Table");
        }
        if (!TABLE.matcher(table.value()).matches()) {
            throw new ZeroException(
                    ErrorCode.DATA_INVALID_TABLE,
                    "invalid " + storageName + " name on " + type.getName() + ": " + table.value());
        }
        if (!Modifier.isPublic(type.getModifiers())
                || Modifier.isAbstract(type.getModifiers())
                || type.isInterface()) {
            throw invalid(type, "entities must be public, concrete classes");
        }
        return table.value();
    }

    public static Class<?> idType(Class<?> type) {
        Class<?> idType = idTypeOf(type);
        if (idType != String.class && idType != Long.class) {
            throw invalid(
                    type,
                    "the entity identifier must be Entity<String> or Entity<Long>, got "
                            + idType.getSimpleName());
        }
        return idType;
    }

    public static String columnName(
            Class<?> type, String fieldName, String declaredName, int modifiers) {
        if (Modifier.isStatic(modifiers) || Modifier.isTransient(modifiers)) {
            throw invalid(type, "@Column must not be static or transient: " + fieldName);
        }
        String name = declaredName.isBlank() ? fieldName : declaredName.trim();
        if (!COLUMN.matcher(name).matches()) {
            throw invalid(type, "invalid column name: " + name);
        }
        return name;
    }

    public static void checkColumnType(Class<?> owner, Class<?> fieldType) {
        if (!supported(fieldType)) {
            throw invalid(owner, "unsupported column type: " + fieldType.getSimpleName());
        }
    }

    private static Class<?> idTypeOf(Class<?> type) {
        Map<TypeVariable<?>, Type> bindings = new HashMap<>();
        Class<?> current = type;
        while (current != null && current != Object.class) {
            Type superType = current.getGenericSuperclass();
            if (!(superType instanceof ParameterizedType parameterized)
                    || !(parameterized.getRawType() instanceof Class<?> rawClass)) {
                current = current.getSuperclass();
                continue;
            }
            Type[] arguments = parameterized.getActualTypeArguments();
            Map<TypeVariable<?>, Type> resolved = new HashMap<>();
            TypeVariable<?>[] variables = rawClass.getTypeParameters();
            for (int index = 0; index < arguments.length && index < variables.length; index++) {
                Type argument = arguments[index];
                if (argument instanceof TypeVariable<?> variable) {
                    argument = bindings.getOrDefault(variable, variable);
                }
                resolved.put(variables[index], argument);
            }
            if (rawClass == Entity.class) {
                Type argument = arguments.length == 0 ? null : arguments[0];
                if (argument instanceof TypeVariable<?> variable) {
                    argument = resolved.getOrDefault(variable, variable);
                }
                if (argument instanceof Class<?> idClass) {
                    return idClass;
                }
                if (argument instanceof ParameterizedType parameterizedId
                        && parameterizedId.getRawType() instanceof Class<?> idClass) {
                    return idClass;
                }
                return Object.class;
            }
            bindings = resolved;
            current = rawClass;
        }
        return Object.class;
    }

    private static boolean supported(Class<?> type) {
        return type == String.class
                || type == boolean.class
                || type == Boolean.class
                || type == int.class
                || type == Integer.class
                || type == long.class
                || type == Long.class
                || type == double.class
                || type == Double.class
                || type == float.class
                || type == Float.class
                || type == UUID.class
                || type == List.class
                || type.isEnum();
    }

    public static ZeroException invalid(Class<?> type, String message) {
        return new ZeroException(
                ErrorCode.DATA_INVALID_ENTITY, "invalid entity " + type.getName() + ": " + message);
    }
}
