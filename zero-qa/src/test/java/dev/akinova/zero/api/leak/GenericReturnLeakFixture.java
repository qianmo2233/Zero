package dev.akinova.zero.api.leak;

import java.util.List;
import org.bukkit.inventory.Inventory;

/** Negative fixture: a non-allowlisted platform type inside a generic return argument. */
public final class GenericReturnLeakFixture {
    public List<Inventory> inventories() {
        return List.of();
    }
}
