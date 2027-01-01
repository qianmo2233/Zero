package dev.akinova.zero.data.database.internal;

import dev.akinova.zero.kernel.data.Column;
import dev.akinova.zero.kernel.data.Entity;
import dev.akinova.zero.kernel.data.Table;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/** Validated entity metadata for the JDBC backend. Mirrors the JSON entity rules. */
final class SqlEntity<T extends Entity<ID>, ID> {

    private static final Pattern TABLE = Pattern.compile("[a-z0-9_]+");
    private static final Pattern COLUMN = Pattern.compile("[A-Za-z0-9_-]+");

    private final Class<T> type;
    private final String table;
    private final Constructor<T> constructor;
    private final Class<?> idType;
    private final List<Binding> bindings;
    private final Map<String, Binding> byColumn;

    private SqlEntity(
            Class<T> type,
            String table,
            Constructor<T> constructor,
            Class<?> idType,
            List<Binding> bindings) {
        this.type = type;
        this.table = table;
        this.constructor = constructor;
        this.idType = idType;
        this.bindings = List.copyOf(bindings);
        Map<String, Binding> columns = new LinkedHashMap<>();
        for (Binding binding : bindings) {
            columns.put(binding.column(), binding);
        }
        this.byColumn = Map.copyOf(columns);
    }

    static <T extends Entity<ID>, ID> SqlEntity<T, ID> of(Class<T> type) {
        Objects.requireNonNull(type, "type");
        Table annotation = type.getAnnotation(Table.class);
        if (annotation == null) {
            throw invalid(type, "missing @Table");
        }
        if (!TABLE.matcher(annotation.value()).matches()) {
            throw new ZeroException(
                    ErrorCode.DATA_INVALID_TABLE,
                    "invalid table name on " + type.getName() + ": " + annotation.value());
        }
        if (!Modifier.isPublic(type.getModifiers())
                || Modifier.isAbstract(type.getModifiers())
                || type.isInterface()) {
            throw invalid(type, "entities must be public, concrete classes");
        }
        Constructor<T> constructor;
        try {
            constructor = type.getDeclaredConstructor();
        } catch (NoSuchMethodException failure) {
            throw invalid(type, "missing a no-argument constructor");
        }
        if (!Modifier.isPublic(constructor.getModifiers())) {
            throw invalid(type, "the no-argument constructor must be public");
        }
        Class<?> idType = idTypeOf(type);
        if (idType != String.class && idType != Long.class) {
            throw invalid(
                    type,
                    "the entity identifier must be Entity<String> or Entity<Long>, got "
                            + idType.getSimpleName());
        }
        List<Binding> bindings = new ArrayList<>();
        int keys = 0;
        Map<String, Binding> names = new LinkedHashMap<>();
        for (Class<?> current = type;
                current != null && current != Object.class;
                current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                Column column = field.getAnnotation(Column.class);
                if (column == null) {
                    continue;
                }
                if (Modifier.isStatic(field.getModifiers())
                        || Modifier.isTransient(field.getModifiers())) {
                    throw invalid(
                            type, "@Column must not be static or transient: " + field.getName());
                }
                String name = column.value().isBlank() ? field.getName() : column.value().trim();
                if (!COLUMN.matcher(name).matches()) {
                    throw invalid(type, "invalid column name: " + name);
                }
                if (name.equals("id")) {
                    throw invalid(
                            type, "@Column must not be named 'id'; the identifier is implicit");
                }
                if (!SqlValueCodec.supported(field.getType())) {
                    throw invalid(
                            type, "unsupported column type: " + field.getType().getSimpleName());
                }
                if (field.getType() == List.class) {
                    Type generic = field.getGenericType();
                    if (!(generic instanceof ParameterizedType parameterized)
                            || parameterized.getActualTypeArguments()[0] != String.class) {
                        throw invalid(
                                type,
                                "List columns must be declared as List<String>: "
                                        + field.getName());
                    }
                }
                field.setAccessible(true);
                Binding binding =
                        new Binding(field, name, field.getType(), column.key(), column.unique());
                if (names.putIfAbsent(name, binding) != null) {
                    throw invalid(type, "duplicate column: " + name);
                }
                if (column.key()) {
                    keys++;
                }
                bindings.add(binding);
            }
        }
        if (keys > 1) {
            throw invalid(type, "at most one @Column may be the key");
        }
        return new SqlEntity<>(type, annotation.value(), constructor, idType, bindings);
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

    private static ZeroException invalid(Class<?> type, String message) {
        return new ZeroException(
                ErrorCode.DATA_INVALID_ENTITY, "invalid entity " + type.getName() + ": " + message);
    }

    Class<T> type() {
        return type;
    }

    String table() {
        return table;
    }

    Class<?> idType() {
        return idType;
    }

    List<Binding> bindings() {
        return bindings;
    }

    boolean hasId(T entity) {
        Object id = entity.id();
        if (id == null) {
            return false;
        }
        return !(id instanceof String text) || !text.isBlank();
    }

    void assignStringId(T entity) {
        if (idType != String.class) {
            throw new IllegalStateException("generated string id requested for long id entity");
        }
        @SuppressWarnings("unchecked")
        ID generated = (ID) java.util.UUID.randomUUID().toString();
        entity.id(generated);
    }

    void assignLongId(T entity, long value) {
        if (idType != Long.class) {
            throw new IllegalStateException("generated long id requested for string id entity");
        }
        @SuppressWarnings("unchecked")
        ID generated = (ID) Long.valueOf(value);
        entity.id(generated);
    }

    Object idQueryOperand(Object value) {
        return SqlValueCodec.queryOperand(value, idType);
    }

    Object idDatabaseValue(T entity) {
        Object id = entity.id();
        if (idType == Long.class) {
            return SqlValueCodec.read(id, Long.class);
        }
        return String.valueOf(id);
    }

    List<Object> databaseValues(T entity) {
        List<Object> values = new ArrayList<>(bindings.size());
        for (Binding binding : bindings) {
            values.add(value(binding, entity));
        }
        return values;
    }

    private Object value(Binding binding, T entity) {
        try {
            return binding.field().get(entity);
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException("cannot read " + binding.field(), failure);
        }
    }

    T newEntity() {
        try {
            return constructor.newInstance();
        } catch (ReflectiveOperationException failure) {
            throw new ZeroException(
                    ErrorCode.DATA_INVALID_ENTITY, "cannot create " + type.getName(), failure);
        }
    }

    T readRow(ResultSet result) throws SQLException {
        T entity = newEntity();
        try {
            Object rawId = result.getObject(1);
            if (rawId == null) {
                throw new IllegalArgumentException("stored row has a null id");
            }
            Object id = SqlValueCodec.read(rawId, idType);
            @SuppressWarnings("unchecked")
            ID typedId = (ID) id;
            entity.id(typedId);
            int index = 2;
            for (Binding binding : bindings) {
                Object raw = result.getObject(index++);
                if (raw == null) {
                    if (binding.type().isPrimitive()) {
                        continue;
                    }
                    binding.field().set(entity, null);
                    continue;
                }
                binding.field().set(entity, SqlValueCodec.read(raw, binding.type()));
            }
            return entity;
        } catch (IllegalAccessException | IllegalArgumentException failure) {
            throw new ZeroException(
                    ErrorCode.DATABASE_SCHEMA_MISMATCH,
                    "stored row in table '" + table + "' cannot be read as " + type.getName(),
                    failure);
        }
    }

    record Binding(Field field, String column, Class<?> type, boolean key, boolean unique) {}
}
