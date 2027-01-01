package dev.akinova.zero.api.leak;

import org.bukkit.inventory.Inventory;

/** Negative fixture: a public field of a non-allowlisted platform type. */
public final class FieldLeakFixture {
    public Inventory inventory;
}
