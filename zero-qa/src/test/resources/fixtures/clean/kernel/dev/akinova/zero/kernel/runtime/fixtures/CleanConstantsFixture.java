package dev.akinova.zero.kernel.runtime.fixtures;

import java.util.List;
import java.util.Map;
import java.util.Set;

interface CleanConstantsFixture {
    Set<String> NAMES = Set.of("alpha");
    Map<String, Integer> LIMITS = Map.of("max", 10);
    List<String> LABELS = List.of("a", "b");
}

final class CleanImmutableConstantsFixture {
    private static final Set<String> NAMES = Set.of("alpha", "beta");
    private static final Map<String, String> MAPPING = Map.ofEntries(Map.entry("a", "b"));
    private static final List<String> ORDER = List.copyOf(List.of("a"));
    private static final Object LOCK = new Object();
    private static final int LIMIT = 10;

    Object resource() {
        return getClass().getResource("/sample.yml");
    }
}
