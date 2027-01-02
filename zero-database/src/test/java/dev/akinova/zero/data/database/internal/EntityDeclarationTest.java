package dev.akinova.zero.data.database.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.akinova.zero.kernel.data.Column;
import dev.akinova.zero.kernel.data.Entity;
import dev.akinova.zero.kernel.data.Table;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.util.List;
import org.junit.jupiter.api.Test;

class EntityDeclarationTest {
    @Table("reserved")
    public static class Reserved extends Entity<Long> {
        @Column("_id")
        String value;
    }

    @Table("legacy")
    public static class RawList extends Entity<String> {
        @SuppressWarnings("rawtypes")
        @Column
        List tags;
    }

    @Table("duplicate")
    public static class Duplicate extends Entity<String> {
        @Column("tag")
        String first;

        @Column("tag")
        String second;
    }

    @Table("multiple")
    public static class MultipleKeys extends Entity<String> {
        @Column(key = true)
        String first;

        @Column(key = true)
        String second;
    }

    @Test
    void onlyMongoReservesTheDocumentIdentifier() {
        assertThat(SqlEntity.of(Reserved.class).idType()).isEqualTo(Long.class);
        assertThatThrownBy(() -> MongoEntity.of(Reserved.class)).hasMessageContaining("'_id'");
    }

    @Test
    void databaseBackendsKeepTheirStrictListAndKeyRules() {
        reject(RawList.class, "List<String>");
        reject(Duplicate.class, "duplicate column: tag");
        reject(MultipleKeys.class, "at most one");
    }

    private static <T extends Entity<String>> void reject(Class<T> type, String message) {
        assertThatThrownBy(() -> SqlEntity.of(type))
                .hasMessageContaining(message)
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.DATA_INVALID_ENTITY));
        assertThatThrownBy(() -> MongoEntity.of(type))
                .hasMessageContaining(message)
                .isInstanceOfSatisfying(
                        ZeroException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.DATA_INVALID_ENTITY));
    }
}
