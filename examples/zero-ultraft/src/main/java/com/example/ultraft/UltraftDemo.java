package com.example.ultraft;

import dev.akinova.zero.Zero;
import dev.akinova.zero.ZeroBuilder;
import dev.akinova.zero.api.item.Recipes;
import dev.akinova.zero.api.item.Items;
import dev.akinova.zero.kernel.text.Text;
import dev.akinova.zero.platform.paper.ZeroPlugin;
import dev.akinova.zero.ultraft.Ultraft;
import org.bukkit.Material;

/** Both artifacts are relocated into this plugin by the example POM. */
public final class UltraftDemo extends ZeroPlugin {
    @Override
    protected void configure(ZeroBuilder builder) {
        if (!getDataFolder().toPath().resolve("messages/en.yml").toFile().exists()) {
            saveResource("messages/en.yml", false);
        }
        builder.recipeExtension(Ultraft.extension());
    }

    @Override
    protected void onZeroEnabled(Zero zero) {
        // A seasonal recipe. Save the handle and call close() to end the event early.
        Recipes.Registration seasonal = zero.recipes().register("seasonal",
                Ultraft.shapeless()
                        .ingredient(Material.FLINT).consume(4)
                        .ingredient(Material.STICK).keep()
                        .bindType(Material.CRAFTER)
                        .automation(machine -> {})
                        .result(Items.builder(Material.ARROW)
                                .name(Text.of(zero.messages().key("seasonal")))
                                .build())
                        .build());
        getLogger().info("Registered " + seasonal.key());
    }
}
