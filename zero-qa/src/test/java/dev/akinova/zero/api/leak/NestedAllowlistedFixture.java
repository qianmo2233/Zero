package dev.akinova.zero.api.leak;

import io.papermc.paper.datacomponent.DataComponentType;
import java.util.List;
import org.bukkit.entity.Player;

/** Positive fixture: nested types of an allowlisted base and allowlisted generic arguments pass. */
public final class NestedAllowlistedFixture {
    public DataComponentType.Valued<String> valued;
    public List<Player> players;
}
