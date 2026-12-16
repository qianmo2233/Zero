package dev.akinova.zero.api.leak;

import org.bukkit.inventory.Inventory;

/** Negative fixture: a non-allowlisted platform varargs parameter. */
public final class VarargsLeakFixture {
    public void add(Inventory... inventories) {}
}
