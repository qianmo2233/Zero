package dev.akinova.zero.kernel.text.internal;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Immutable templates and their fallback locale, published together on reload. */
public final class MessageCatalog {
    private final Map<String, Map<String, String>> catalogs;
    private final Locale fallback;

    public MessageCatalog(Map<String, Map<String, String>> catalogs, Locale fallback) {
        Map<String, Map<String, String>> copy = new LinkedHashMap<>();
        catalogs.forEach((tag, entries) -> copy.put(tag, Map.copyOf(entries)));
        this.catalogs = Map.copyOf(copy);
        this.fallback = Objects.requireNonNull(fallback, "fallback");
    }

    public boolean isEmpty() {
        return catalogs.isEmpty();
    }

    public int messageCount() {
        return catalogs.values().stream().mapToInt(Map::size).sum();
    }

    /** The unqualified query searches all catalogs, including unrelated languages. */
    public boolean contains(String path) {
        return catalogs.values().stream().anyMatch(entries -> entries.containsKey(path));
    }

    public String lookup(String path, Locale requested) {
        for (String tag : localeChain(requested, fallback)) {
            Map<String, String> catalog = catalogs.get(tag);
            if (catalog == null) {
                continue;
            }
            String value = catalog.get(path);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private static List<String> localeChain(Locale requested, Locale fallback) {
        LinkedHashSet<String> tags = new LinkedHashSet<>();
        if (requested != null) {
            tags.add(requested.toLanguageTag().toLowerCase(Locale.ROOT));
            addLanguage(tags, requested);
        }
        tags.add(fallback.toLanguageTag().toLowerCase(Locale.ROOT));
        addLanguage(tags, fallback);
        return new ArrayList<>(tags);
    }

    private static void addLanguage(Set<String> tags, Locale locale) {
        String language = locale.getLanguage();
        if (!language.isEmpty()) {
            tags.add(language.toLowerCase(Locale.ROOT));
        }
    }
}
