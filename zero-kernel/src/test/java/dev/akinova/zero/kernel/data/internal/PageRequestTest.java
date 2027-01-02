package dev.akinova.zero.kernel.data.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import dev.akinova.zero.kernel.data.Query;
import dev.akinova.zero.kernel.data.internal.PageRequest.Bounds;
import org.junit.jupiter.api.Test;

class PageRequestTest {
    @Test
    void validatesBeforeAnyBackendRead() {
        assertThatIllegalArgumentException().isThrownBy(() -> new PageRequest(-1, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new PageRequest(0, 0));
    }

    @Test
    void windowIsClippedBeforeThePageIsApplied() {
        Query query = Query.all().offset(2).limit(2);
        assertThat(new PageRequest(0, 2).resolve(query, 5)).isEqualTo(new Bounds(2, 2, 2));
        assertThat(new PageRequest(1, 2).resolve(query, 5)).isEqualTo(new Bounds(4, 0, 2));
        assertThat(new PageRequest(0, 2).resolve(query, 1)).isEqualTo(new Bounds(1, 0, 0));
        assertThat(new PageRequest(1, 2).resolve(Query.all(), 3)).isEqualTo(new Bounds(2, 1, 3));
    }

    @Test
    void wideOffsetsNeverWrapAround() {
        int max = Integer.MAX_VALUE;
        assertThat(new PageRequest(max, max).resolve(Query.all(), 5))
                .isEqualTo(new Bounds(5, 0, 5));
        assertThat(new PageRequest(1, max).resolve(Query.all().offset(1), max + 2L))
                .isEqualTo(new Bounds(max + 1L, 1, max + 1L));
    }
}
