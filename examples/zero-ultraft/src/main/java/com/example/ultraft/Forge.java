package com.example.ultraft;

import dev.akinova.zero.api.item.Recipes;
import dev.akinova.zero.api.item.RegisterRecipe;
import dev.akinova.zero.kernel.runtime.Component;
import dev.akinova.zero.ultraft.Ultraft;
import org.bukkit.Material;

/** Each G consumes eight emeralds. The hammer loses a single point of durability. */
@Component
public final class Forge {
    @RegisterRecipe(value = "emerald_sword", reloadable = true)
    public Recipes.Spec sword() {
        return Ultraft.shaped()
                .shape(" G", " G", "HS")
                .ingredient('G', Material.EMERALD).consume(8)
                .ingredient('H', Material.IRON_AXE).damage(1)
                .ingredient('S', Material.STICK)
                .requirePlayer(player -> player.hasPermission("ultraft.forge"))
                .result(Material.IRON_SWORD)
                .playerResult((player, ctx) -> {
                    var sword = ctx.result();
                    sword.editMeta(meta -> meta.displayName(
                            net.kyori.adventure.text.Component.text(player.getName() + "'s sword")));
                    return sword;
                })
                .build();
    }
}
