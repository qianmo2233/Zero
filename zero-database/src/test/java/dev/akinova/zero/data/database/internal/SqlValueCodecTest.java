package dev.akinova.zero.data.database.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.PreparedStatement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SqlValueCodecTest {

    private static final UUID UUID_VALUE = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");

    @Test
    void convertsScalarsFromDatabaseRepresentations() {
        assertThat(SqlValueCodec.read(null, String.class)).isNull();
        assertThat(SqlValueCodec.read(12, String.class)).isEqualTo("12");
        assertThat(SqlValueCodec.read(true, Boolean.class)).isEqualTo(true);
        assertThat(SqlValueCodec.read(1, Boolean.class)).isEqualTo(true);
        assertThat(SqlValueCodec.read("YES", boolean.class)).isEqualTo(true);
        assertThat(SqlValueCodec.read("off", Boolean.class)).isEqualTo(false);
        assertThat(SqlValueCodec.read(4, int.class)).isEqualTo(4);
        assertThat(SqlValueCodec.read(5L, long.class)).isEqualTo(5L);
        assertThat(SqlValueCodec.read(1.5, double.class)).isEqualTo(1.5);
        assertThat(SqlValueCodec.read(2.5, float.class)).isEqualTo(2.5f);
        assertThat(SqlValueCodec.read(UUID_VALUE, UUID.class)).isEqualTo(UUID_VALUE);
        assertThat(SqlValueCodec.read(UUID_VALUE.toString(), UUID.class)).isEqualTo(UUID_VALUE);
        assertThat(SqlValueCodec.read(List.of("a", 1), List.class)).isEqualTo(List.of("a", "1"));
        assertThat(SqlValueCodec.read("[\"a\"]", List.class)).isEqualTo(List.of("a"));
        assertThat(SqlValueCodec.read("ACTIVE", State.class)).isEqualTo(State.ACTIVE);

        assertThatThrownBy(() -> SqlValueCodec.read("maybe", Boolean.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlValueCodec.read(1.5, int.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlValueCodec.read(BigInteger.ONE.shiftLeft(40), int.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlValueCodec.read(new BigDecimal("1.5"), long.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlValueCodec.read(1.0 / 0.0, double.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlValueCodec.read(Double.MAX_VALUE, float.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlValueCodec.read("not-a-number", double.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlValueCodec.read("bad", UUID.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlValueCodec.read("bad", List.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlValueCodec.read(new Object(), Object.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlValueCodec.bind(proxy(new ArrayList<>()), 1, 1, Object.class))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void normalizesQueryOperandsWithStrictRanges() {
        assertThat(SqlValueCodec.queryOperand(42, String.class)).isEqualTo("42");
        assertThat(SqlValueCodec.queryOperand("yes", Boolean.class)).isEqualTo(true);
        assertThat(SqlValueCodec.queryOperand(false, Boolean.class)).isEqualTo(false);
        assertThat(SqlValueCodec.queryOperand(7L, Integer.class)).isEqualTo(7);
        assertThat(SqlValueCodec.queryOperand(8, Long.class)).isEqualTo(8L);
        assertThat(SqlValueCodec.queryOperand(2.5f, Double.class)).isEqualTo(2.5d);
        assertThat(SqlValueCodec.queryOperand(3L, Float.class)).isEqualTo(3.0f);
        assertThat(SqlValueCodec.queryOperand(UUID_VALUE, UUID.class)).isEqualTo(UUID_VALUE);
        assertThat(SqlValueCodec.queryOperand(UUID_VALUE.toString(), UUID.class))
                .isEqualTo(UUID_VALUE);
        assertThat(SqlValueCodec.queryOperand(State.ACTIVE, State.class)).isEqualTo(State.ACTIVE);
        assertThat(SqlValueCodec.queryOperand("DISABLED", State.class)).isEqualTo(State.DISABLED);

        assertThatThrownBy(() -> SqlValueCodec.queryOperand(null, String.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlValueCodec.queryOperand(List.of("a"), List.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlValueCodec.queryOperand(List.of("a"), String.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlValueCodec.queryOperand(12, Boolean.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlValueCodec.queryOperand("12", Integer.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlValueCodec.queryOperand(1.5, int.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlValueCodec.queryOperand(1L << 40, int.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlValueCodec.queryOperand("1", Long.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlValueCodec.queryOperand(1.0 / 0.0, Double.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlValueCodec.queryOperand(1e50, Float.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlValueCodec.queryOperand("1", Double.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlValueCodec.queryOperand(1L, UUID.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlValueCodec.queryOperand("bad", UUID.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlValueCodec.queryOperand(1, State.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlValueCodec.queryOperand("UNKNOWN", State.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlValueCodec.queryOperand(new Object(), Object.class))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void bindsEverySupportedColumnShapeAndNulls() throws Exception {
        List<String> calls = new ArrayList<>();
        PreparedStatement statement = proxy(calls);
        SqlValueCodec.bind(statement, 1, "x", String.class);
        SqlValueCodec.bind(statement, 2, true, boolean.class);
        SqlValueCodec.bind(statement, 3, Integer.valueOf(4), Integer.class);
        SqlValueCodec.bind(statement, 4, 5L, long.class);
        SqlValueCodec.bind(statement, 5, 1.5, double.class);
        SqlValueCodec.bind(statement, 6, 2.5, float.class);
        SqlValueCodec.bind(statement, 7, UUID_VALUE, UUID.class);
        SqlValueCodec.bind(statement, 8, List.of("a", "b"), List.class);
        SqlValueCodec.bind(statement, 9, State.ACTIVE, State.class);
        SqlValueCodec.bind(statement, 10, null, String.class);
        SqlValueCodec.bind(statement, 11, null, Boolean.class);
        SqlValueCodec.bind(statement, 12, null, Integer.class);
        SqlValueCodec.bind(statement, 13, null, Long.class);
        SqlValueCodec.bind(statement, 14, null, Float.class);
        SqlValueCodec.bind(statement, 15, null, Double.class);
        SqlValueCodec.bind(statement, 16, null, List.class);

        assertThat(calls)
                .contains(
                        "setString:1:x",
                        "setBoolean:2:true",
                        "setInt:3:4",
                        "setLong:4:5",
                        "setDouble:5:1.5",
                        "setFloat:6:2.5",
                        "setString:7:" + UUID_VALUE,
                        "setString:8:[\"a\",\"b\"]",
                        "setString:9:ACTIVE",
                        "setNull:10:" + Types.VARCHAR,
                        "setNull:11:" + Types.BOOLEAN,
                        "setNull:12:" + Types.INTEGER,
                        "setNull:13:" + Types.BIGINT,
                        "setNull:14:" + Types.REAL,
                        "setNull:15:" + Types.DOUBLE);
    }

    @Test
    void reportsSupportedTypes() {
        assertThat(SqlValueCodec.supported(String.class)).isTrue();
        assertThat(SqlValueCodec.supported(List.class)).isTrue();
        assertThat(SqlValueCodec.supported(State.class)).isTrue();
        assertThat(SqlValueCodec.supported(Object.class)).isFalse();
    }

    private static PreparedStatement proxy(List<String> calls) {
        return (PreparedStatement)
                Proxy.newProxyInstance(
                        SqlValueCodecTest.class.getClassLoader(),
                        new Class<?>[] {PreparedStatement.class},
                        (instance, method, arguments) -> {
                            String name = method.getName();
                            if (name.startsWith("set") && arguments != null) {
                                calls.add(name + ":" + arguments[0] + ":" + arguments[1]);
                                return null;
                            }
                            throw new UnsupportedOperationException(name);
                        });
    }

    enum State {
        ACTIVE,
        DISABLED
    }
}
