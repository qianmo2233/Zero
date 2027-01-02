package dev.akinova.zero.kernel.text.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MessageCatalogTest {
    @Test
    void looksUpEachKeyInRequestThenFallbackOrder() {
        var catalog =
                new MessageCatalog(
                        Map.of(
                                "fr-ca", Map.of("a", "region"),
                                "fr", Map.of("a", "language", "b", "language"),
                                "en-us", Map.of("b", "default", "c", "default"),
                                "en", Map.of("c", "generic", "d", "generic"),
                                "ja", Map.of("other", "only in Japanese")),
                        Locale.US);
        assertThat(catalog.lookup("a", Locale.CANADA_FRENCH)).isEqualTo("region");
        assertThat(catalog.lookup("b", Locale.CANADA_FRENCH)).isEqualTo("language");
        assertThat(catalog.lookup("c", Locale.CANADA_FRENCH)).isEqualTo("default");
        assertThat(catalog.lookup("d", null)).isEqualTo("generic");
        assertThat(catalog.lookup("c", Locale.ENGLISH)).isEqualTo("generic");
        assertThat(catalog.contains("other")).isTrue();
        assertThat(catalog.lookup("other", Locale.US)).isNull();
        assertThat(catalog.messageCount()).isEqualTo(8);
    }

    @Test
    void changesToLoadedMapsCannotModifyPublishedTemplates() {
        var entries = new HashMap<>(Map.of("key", "old"));
        var source = new HashMap<String, Map<String, String>>();
        source.put("en", entries);
        var catalog = new MessageCatalog(source, Locale.ENGLISH);
        entries.put("key", "new");
        source.clear();
        assertThat(catalog.lookup("key", null)).isEqualTo("old");
        assertThat(catalog.isEmpty()).isFalse();
    }
}
