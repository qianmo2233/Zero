package dev.akinova.zero.api.leak;

import org.bukkit.inventory.meta.ItemMeta;

/** Negative fixture: a non-allowlisted platform type as a generic method bound. */
public final class GenericBoundLeakFixture {
    public <T extends ItemMeta> T meta() {
        return null;
    }
}
