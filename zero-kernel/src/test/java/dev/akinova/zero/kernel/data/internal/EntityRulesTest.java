package dev.akinova.zero.kernel.data.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.akinova.zero.kernel.data.Entity;
import dev.akinova.zero.kernel.data.Table;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EntityRulesTest {
    public static class GenericParent<T> extends Entity<Long> {}

    public static class ConcreteChild extends GenericParent<String> {}

    @Table("people_2")
    public static class Person extends Entity<String> {}

    public static class Child extends Person {}

    public static class Sequence extends Entity<Long> {}

    public static class BadId extends Entity<Integer> {}

    @Table("Bad")
    public static class BadName extends Entity<Long> {}

    @Table("people")
    public abstract static class AbstractPerson extends Entity<String> {}

    @Test
    void resolvesIdentifiersAndRejectsInvalidDeclarations() {
        assertThat(EntityRules.idType(ConcreteChild.class)).isEqualTo(Long.class);
        assertThat(EntityRules.idType(Child.class)).isEqualTo(String.class);
        assertThat(EntityRules.idType(Sequence.class)).isEqualTo(Long.class);
        assertThat(EntityRules.tableName(Person.class, "table")).isEqualTo("people_2");
        assertThatThrownBy(() -> EntityRules.idType(BadId.class))
                .hasMessageContaining("got Integer");
        assertThatThrownBy(() -> EntityRules.tableName(Sequence.class, "table"))
                .hasMessageContaining("missing @Table");
        assertThatThrownBy(() -> EntityRules.tableName(AbstractPerson.class, "table"))
                .hasMessageContaining("concrete");
        assertThatThrownBy(() -> EntityRules.tableName(BadName.class, "collection"))
                .hasMessageContaining("invalid collection name")
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        ex -> assertThat(ex.code()).isEqualTo(ErrorCode.DATA_INVALID_TABLE));
    }

    @Test
    void validatesFieldDeclarationsAndTypes() {
        assertThat(EntityRules.columnName(Person.class, "name", " ", 0)).isEqualTo("name");
        assertThat(EntityRules.columnName(Person.class, "name", " user-name ", 0))
                .isEqualTo("user-name");
        assertThatThrownBy(() -> EntityRules.columnName(Person.class, "name", "a.b", 0))
                .hasMessageContaining("invalid column");
        for (int flag : List.of(Modifier.TRANSIENT, Modifier.STATIC)) {
            assertThatThrownBy(() -> EntityRules.columnName(Person.class, "name", "", flag))
                    .hasMessageContaining("static or transient");
        }
        for (Class<?> type :
                List.of(
                        String.class,
                        boolean.class,
                        Boolean.class,
                        int.class,
                        Integer.class,
                        long.class,
                        Long.class,
                        double.class,
                        Double.class,
                        float.class,
                        Float.class,
                        UUID.class,
                        List.class,
                        Thread.State.class)) {
            EntityRules.checkColumnType(Person.class, type);
        }
        assertThatThrownBy(() -> EntityRules.checkColumnType(Person.class, Object.class))
                .hasMessageContaining("unsupported column type");
    }
}
