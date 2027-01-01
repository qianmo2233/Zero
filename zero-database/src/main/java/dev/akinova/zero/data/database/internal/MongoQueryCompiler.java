package dev.akinova.zero.data.database.internal;

import com.mongodb.client.model.Aggregates;
import com.mongodb.client.model.Filters;
import dev.akinova.zero.kernel.data.Query;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.bson.Document;
import org.bson.conversions.Bson;

/** Compiles the public query model into MongoDB filters and aggregation pipelines. */
final class MongoQueryCompiler {

    private static final String REGEX_META = "\\.^$|?*+()[]{}";

    private final MongoEntity<?, ?> entity;

    MongoQueryCompiler(MongoEntity<?, ?> entity) {
        this.entity = Objects.requireNonNull(entity, "entity");
    }

    /**
     * Returns a native find filter. An ordered or windowed query uses {@link #pipeline(Query, int,
     * Integer)} instead.
     */
    Bson filter(Query query) {
        Objects.requireNonNull(query, "query");
        List<Bson> filters = new ArrayList<>();
        for (Query.Condition condition : query.conditions()) {
            filters.add(condition(condition));
        }
        if (filters.isEmpty()) {
            return new Document();
        }
        if (filters.size() == 1) {
            return filters.get(0);
        }
        return Filters.and(filters);
    }

    List<Bson> pipeline(Query query, int skip, Integer limit) {
        Objects.requireNonNull(query, "query");
        validateOrder(query);
        List<Bson> pipeline = new ArrayList<>();
        if (!query.conditions().isEmpty()) {
            pipeline.add(Aggregates.match(filter(query)));
        }
        List<Query.Order> orders = new ArrayList<>(query.orders());
        boolean hasId = orders.stream().anyMatch(order -> order.column().equals("id"));
        if (!hasId) {
            orders.add(new Query.Order("id", true));
        }
        Document sort = new Document();
        Document nullFields = new Document();
        for (int index = 0; index < orders.size(); index++) {
            Query.Order order = orders.get(index);
            String field = entity.fieldName(order.column());
            String marker = "__zero_null_" + index;
            nullFields.put(
                    marker,
                    new Document(
                            "$cond",
                            Arrays.asList(
                                    new Document(
                                            "$eq",
                                            Arrays.asList(
                                                    new Document(
                                                            "$ifNull",
                                                            Arrays.asList("$" + field, null)),
                                                    null)),
                                    1,
                                    0)));
            int direction = order.ascending() ? 1 : -1;
            sort.put(marker, direction);
            sort.put(field, direction);
        }
        pipeline.add(new Document("$addFields", nullFields));
        pipeline.add(new Document("$sort", sort));
        if (skip > 0) {
            pipeline.add(new Document("$skip", skip));
        }
        if (limit != null) {
            pipeline.add(new Document("$limit", limit));
        }
        return pipeline;
    }

    void validate(Query query) {
        Objects.requireNonNull(query, "query");
        for (Query.Condition condition : query.conditions()) {
            condition(condition);
        }
        validateOrder(query);
    }

    private Bson condition(Query.Condition condition) {
        String column = condition.column();
        Class<?> type = entity.typeOf(column);
        String field = entity.fieldName(column);
        if (type == List.class) {
            throw new IllegalArgumentException("list columns cannot be filtered: " + column);
        }
        return switch (condition.op()) {
            case IS_NULL -> Filters.eq(field, null);
            case IS_NOT_NULL -> Filters.ne(field, null);
            case EQUAL -> Filters.eq(field, entity.queryOperand(column, condition.value()));
            case NOT_EQUAL -> Filters.ne(field, entity.queryOperand(column, condition.value()));
            case GREATER -> range(type, column, field, condition.value(), "gt");
            case GREATER_OR_EQUAL -> range(type, column, field, condition.value(), "gte");
            case LESS -> range(type, column, field, condition.value(), "lt");
            case LESS_OR_EQUAL -> range(type, column, field, condition.value(), "lte");
            case LIKE -> like(column, type, field, (String) condition.value());
            case IN -> in(column, field, condition.value());
        };
    }

    private Bson range(Class<?> type, String column, String field, Object value, String operator) {
        if (type == UUID.class) {
            throw new IllegalArgumentException(
                    "range comparison is not supported for UUID column: " + column);
        }
        Object operand = entity.queryOperand(column, value);
        return switch (operator) {
            case "gt" -> Filters.gt(field, operand);
            case "gte" -> Filters.gte(field, operand);
            case "lt" -> Filters.lt(field, operand);
            case "lte" -> Filters.lte(field, operand);
            default -> throw new IllegalArgumentException("unknown range operator: " + operator);
        };
    }

    private Bson like(String column, Class<?> type, String field, String pattern) {
        if (type != String.class) {
            throw new IllegalArgumentException("LIKE requires a String column: " + column);
        }
        StringBuilder regex = new StringBuilder();
        for (int index = 0; index < pattern.length(); index++) {
            char character = pattern.charAt(index);
            if (character == '%') {
                regex.append(".*");
            } else if (character == '_') {
                regex.append('.');
            } else {
                if (REGEX_META.indexOf(character) >= 0) {
                    regex.append('\\');
                }
                regex.append(character);
            }
        }
        Pattern compiled =
                Pattern.compile(regex.toString(), Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
        return Filters.regex(field, compiled);
    }

    private Bson in(String column, String field, Object value) {
        Collection<?> values = (Collection<?>) value;
        List<Object> operands = new ArrayList<>(values.size());
        for (Object element : values) {
            operands.add(entity.queryOperand(column, element));
        }
        return Filters.in(field, operands);
    }

    private void validateOrder(Query query) {
        for (Query.Order order : query.orders()) {
            Class<?> type = entity.typeOf(order.column());
            if (type == List.class) {
                throw new IllegalArgumentException(
                        "list columns cannot be ordered: " + order.column());
            }
            if (type == UUID.class) {
                throw new IllegalArgumentException(
                        "range ordering is not supported for UUID column: " + order.column());
            }
        }
    }
}
