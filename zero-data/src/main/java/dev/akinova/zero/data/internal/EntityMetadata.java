package dev.akinova.zero.data.internal;

import dev.akinova.zero.kernel.data.Column;
import dev.akinova.zero.kernel.data.Entity;
import dev.akinova.zero.kernel.data.Query;
import dev.akinova.zero.kernel.data.Table;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/** Validated reflection metadata for one entity type. */
final class EntityMetadata<T extends Entity<ID>, ID> {

    private static final Pattern TABLE = Pattern.compile("[a-z0-9_]+");
    private static final Pattern COLUMN = Pattern.compile("[A-Za-z0-9_-]+");

    private final Class<T> type;
    private final String table;
    private final Constructor<T> constructor;
    private final Class<?> idType;
    private final List<Binding> bindings;
    private final Map<String, Binding> byColumn;

    private EntityMetadata(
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

    static <T extends Entity<ID>, ID> EntityMetadata<T, ID> of(Class<T> type) {
        Objects.requireNonNull(type, "type");
        Table table = type.getAnnotation(Table.class);
        if (table == null) {
            throw invalid(type, "missing @Table");
        }
        if (!TABLE.matcher(table.value()).matches()) {
            throw new ZeroException(
                    ErrorCode.DATA_INVALID_TABLE,
                    "invalid table name on " + type.getName() + ": " + table.value());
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
                if (!supported(field.getType())) {
                    throw invalid(
                            type, "unsupported column type: " + field.getType().getSimpleName());
                }
                if (field.getType() == List.class) {
                    Type generic = field.getGenericType();
                    if (generic instanceof ParameterizedType parameterized
                            && !(parameterized.getActualTypeArguments()[0] == String.class)) {
                        throw invalid(
                                type,
                                "List columns must be declared as List<String>: "
                                        + field.getName());
                    }
                }
                field.setAccessible(true);
                bindings.add(
                        new Binding(
                                field,
                                name,
                                column.unique() || column.key(),
                                column.key(),
                                field.getType()));
                if (column.key()) {
                    keys++;
                }
            }
        }
        if (keys > 1) {
            throw invalid(type, "at most one @Column may be the key");
        }
        Map<String, Binding> unique = new LinkedHashMap<>();
        for (Binding binding : bindings) {
            if (unique.putIfAbsent(binding.column(), binding) != null) {
                throw invalid(type, "duplicate column: " + binding.column());
            }
        }
        return new EntityMetadata<>(type, table.value(), constructor, idType, bindings);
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

    List<String> columns() {
        List<String> columns = new ArrayList<>(bindings.size() + 1);
        columns.add("id");
        for (Binding binding : bindings) {
            columns.add(binding.column());
        }
        return List.copyOf(columns);
    }

    T newEntity() {
        try {
            return constructor.newInstance();
        } catch (ReflectiveOperationException failure) {
            throw new ZeroException(
                    ErrorCode.DATA_INVALID_ENTITY, "cannot create " + type.getName(), failure);
        }
    }

    boolean hasId(T entity) {
        Object id = entity.id();
        if (id == null) {
            return false;
        }
        return !(id instanceof String text) || !text.isBlank();
    }

    void assignId(T entity, Iterable<T> existing) {
        if (hasId(entity)) {
            return;
        }
        if (idType == Long.class) {
            long next = 1;
            for (T other : existing) {
                if (other.id() instanceof Long value && value >= next) {
                    next = value + 1;
                }
            }
            @SuppressWarnings("unchecked")
            ID id = (ID) Long.valueOf(next);
            entity.id(id);
            return;
        }
        @SuppressWarnings("unchecked")
        ID id = (ID) UUID.randomUUID().toString();
        entity.id(id);
    }

    Map<String, Object> toMap(T entity, Map<String, Object> raw) {
        Map<String, Object> row = raw == null ? new LinkedHashMap<>() : new LinkedHashMap<>(raw);
        row.put("id", idToJson(entity.id()));
        for (Binding binding : bindings) {
            row.put(binding.column(), ValueCodec.normalize(value(binding, entity)));
        }
        return row;
    }

    T fromMap(Map<?, ?> map) {
        T entity = newEntity();
        @SuppressWarnings("unchecked")
        ID id = (ID) idFrom(map.get("id"));
        entity.id(id);
        for (Binding binding : bindings) {
            if (map.containsKey(binding.column())) {
                set(binding, entity, ValueCodec.convert(map.get(binding.column()), binding.type()));
            }
        }
        return entity;
    }

    boolean matches(T entity, Query query) {
        return QueryMatcher.matches(this, entity, query);
    }

    Class<?> typeOf(String column) {
        if (column.equals("id")) {
            return idType;
        }
        return bindingFor(column).type();
    }

    Object readValue(Object entity, String column) {
        if (column.equals("id")) {
            return ((Entity<?>) entity).id();
        }
        return value(bindingFor(column), entity);
    }

    Object convertValue(Object raw, Class<?> target) {
        return ValueCodec.convert(raw, target);
    }

    Object normalizeValue(Object value) {
        return ValueCodec.normalize(value);
    }

    private Binding bindingFor(String column) {
        Binding binding = byColumn.get(column);
        if (binding == null) {
            throw new IllegalArgumentException("unknown column: " + column);
        }
        return binding;
    }

    Comparator<T> comparator(Query query) {
        return (left, right) -> {
            for (Query.Order order : query.orders()) {
                int compared =
                        compareValues(
                                valueOf(left, order.column()), valueOf(right, order.column()));
                if (compared != 0) {
                    return order.ascending() ? compared : -compared;
                }
            }
            return 0;
        };
    }

    Object valueOf(T entity, String column) {
        if (column.equals("id")) {
            return entity.id();
        }
        Binding binding = byColumn.get(column);
        if (binding == null) {
            throw new IllegalArgumentException("unknown column: " + column);
        }
        return value(binding, entity);
    }

    Object indexKey(Object value) {
        if (value instanceof Enum<?> constant) {
            return constant.name();
        }
        if (value instanceof UUID uuid) {
            return uuid.toString();
        }
        return value;
    }

    /** Normalizes a query value to the same shape used by the in-memory index. */
    Object indexKeyFor(String column, Object value) {
        if (column.equals("id")) {
            return indexKey(idFrom(value));
        }
        Binding binding = byColumn.get(column);
        if (binding == null) {
            throw new IllegalArgumentException("unknown column: " + column);
        }
        return indexKey(ValueCodec.convert(value, binding.type()));
    }

    /** Returns the first unique column whose value collides with another row, or {@code null}. */
    String uniqueConflictColumn(T entity, Iterable<T> others) {
        for (Binding binding : bindings) {
            if (!binding.unique()) {
                continue;
            }
            Object value = value(binding, entity);
            // `unique` promises uniqueness among non-null values; the natural key additionally
            // treats two unset keys as duplicates (at most one row may leave the key unset).
            if (value == null && !binding.key()) {
                continue;
            }
            for (T other : others) {
                if (other == entity || Objects.equals(other.id(), entity.id())) {
                    continue;
                }
                if (Objects.equals(value, value(binding, other))) {
                    return binding.column();
                }
            }
        }
        return null;
    }

    static int compareValues(Object left, Object right) {
        return ValueCodec.compare(left, right);
    }

    private static Object value(Binding binding, Object entity) {
        try {
            return binding.field().get(entity);
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException("cannot read " + binding.field(), failure);
        }
    }

    private static void set(Binding binding, Object entity, Object value) {
        try {
            binding.field().set(entity, value);
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException("cannot write " + binding.field(), failure);
        }
    }

    private Object idFrom(Object raw) {
        return ValueCodec.idFrom(raw, idType);
    }

    private Object idToJson(Object id) {
        if (id == null) {
            throw new IllegalArgumentException("entity has no id");
        }
        return idType == Long.class ? Long.valueOf(String.valueOf(id)) : String.valueOf(id);
    }

    record Binding(Field field, String column, boolean unique, boolean key, Class<?> type) {}
}
