package dev.akinova.zero.ultraft;

import dev.akinova.zero.api.item.Recipes;
import java.util.*;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Context for one computation on the owning region. Do not retain player or world references or
 * change inventories from a callback. All stack accessors return independent copies.
 *
 * @since 0.11.0
 */
public final class CraftContext {
    private final World world;
    private final Player player;
    private final ItemStack[] inputs;
    private final ItemStack output;
    private final int slot;
    private final Recipes.Kind kind;

    CraftContext(
            World world,
            Player player,
            ItemStack[] inputs,
            ItemStack output,
            int slot,
            Recipes.Kind kind) {
        this.world = world;
        this.player = player;
        this.inputs = inputs;
        this.output = output;
        this.slot = slot;
        this.kind = kind;
    }

    public World world() {
        return world;
    }

    public Optional<Player> player() {
        return Optional.ofNullable(player);
    }

    public Recipes.Kind kind() {
        return kind;
    }

    public ItemStack result() {
        return output.clone();
    }

    public int size() {
        return inputs.length;
    }

    public Optional<ItemStack> input(int index) {
        return Optional.ofNullable(inputs[index]).map(ItemStack::clone);
    }

    /** Current ingredient index, or -1 in a whole-recipe callback. */
    public int slot() {
        return slot;
    }

    public ItemStack item() {
        if (slot < 0) throw new IllegalStateException("item() requires an ingredient callback");
        return inputs[slot].clone();
    }

    CraftContext at(int index) {
        return new CraftContext(world, player, inputs, output, index, kind);
    }
}
