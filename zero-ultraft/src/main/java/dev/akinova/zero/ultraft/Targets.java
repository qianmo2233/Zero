package dev.akinova.zero.ultraft;

import java.util.Set;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;

/** Declarative selectors are alternatives. A recipe contributes at most one match. */
record Targets(
        Set<Material> types, Set<NamespacedKey> models, Set<String> instances, boolean restricted) {
    boolean generic() {
        return !restricted && types.isEmpty() && models.isEmpty() && instances.isEmpty();
    }

    int rank(Machine device, NamespacedKey key) {
        if (device.bindings().contains(key) || instances.contains(device.id())) return 3;
        if (device.model() != null && models.contains(device.model())) return 2;
        if (types.contains(device.type())) return 1;
        return generic() ? 0 : -1;
    }
}
