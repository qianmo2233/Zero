package dev.akinova.zero.ultraft;

import java.util.*;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;

/** A single event's identity, without a retained block, player or inventory. */
record Machine(
        Material type,
        NamespacedKey model,
        String id,
        Location location,
        Set<NamespacedKey> bindings,
        boolean allowedByDefault) {
    static boolean supports(Material type) {
        return switch (type) {
            case CRAFTER, FURNACE, BLAST_FURNACE, SMOKER, CAMPFIRE, SOUL_CAMPFIRE, BREWING_STAND ->
                    true;
            default -> false;
        };
    }

    static String checkId(String id) {
        if (id == null || id.isBlank() || id.indexOf('\n') >= 0)
            throw new IllegalArgumentException("Expected a non-blank, single-line machine id");
        return id;
    }
}
