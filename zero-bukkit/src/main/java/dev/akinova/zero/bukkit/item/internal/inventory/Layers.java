package dev.akinova.zero.bukkit.item.internal.inventory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Persistent value model. Sampling a visible component updates exactly one owner. */
record Layers(Snapshot root, List<Layer> layers) {
    record Layer(UUID id, String key, Snapshot value) {}

    static Layers empty() {
        return new Layers(null, List.of());
    }

    boolean active() {
        return root != null;
    }

    boolean chest() {
        return active() && root.ender() != null;
    }

    boolean experience() {
        return active() && root.xp() != null;
    }

    UUID current() {
        return active() ? layers.getLast().id : null;
    }

    Layers sample(Snapshot live) {
        if (!active()) return this;
        var updated = new ArrayList<>(layers);
        boolean chest = chest(), xp = experience();
        for (int i = updated.size() - 1; i >= 0; i--) {
            Layer layer = updated.get(i);
            Snapshot value = layer.value;
            boolean takeChest = chest && value.ender() != null;
            boolean takeXp = xp && value.xp() != null;
            updated.set(
                    i,
                    new Layer(
                            layer.id,
                            layer.key,
                            value.sample(live, i == updated.size() - 1, takeChest, takeXp)));
            if (takeChest) chest = false;
            if (takeXp) xp = false;
        }
        return new Layers(root, List.copyOf(updated));
    }

    Layers push(Layer layer, Snapshot live) {
        var next = new ArrayList<>(layers);
        next.add(layer);
        Snapshot origin = active() ? root.sample(live, false, !chest(), !experience()) : live;
        return new Layers(origin, List.copyOf(next));
    }

    Layers remove(UUID id) {
        var next = layers.stream().filter(l -> !l.id.equals(id)).toList();
        if (next.size() == layers.size()) throw new IllegalStateException("Unknown layer");
        if (next.isEmpty()) return empty();
        return new Layers(
                root.subset(
                        next.stream().anyMatch(l -> l.value.ender() != null),
                        next.stream().anyMatch(l -> l.value.xp() != null)),
                next);
    }

    /** Restore released components from the old base, then overlay surviving layers. */
    Snapshot visible(Snapshot base) {
        Snapshot value = Objects.requireNonNull(base);
        for (Layer layer : layers) value = value.overlay(layer.value);
        return value;
    }

    Map<String, Snapshot> save(Map<String, Snapshot> existing) {
        Map<String, Snapshot> result = new LinkedHashMap<>(existing);
        for (Layer layer : layers) if (layer.key != null) result.put(layer.key, layer.value);
        return Map.copyOf(result);
    }
}
