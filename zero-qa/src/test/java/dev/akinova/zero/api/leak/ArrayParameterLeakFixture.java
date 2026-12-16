package dev.akinova.zero.api.leak;

import org.bukkit.inventory.Inventory;

/** Negative fixture: a non-allowlisted platform array parameter type. */
public final class ArrayParameterLeakFixture {
    public void set(Inventory[] inventories) {}
}
