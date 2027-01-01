package dev.akinova.zero.bootstrap;

import static org.assertj.core.api.Assertions.*;

import dev.akinova.zero.Zero;
import dev.akinova.zero.api.item.*;
import dev.akinova.zero.kernel.runtime.*;
import dev.akinova.zero.platform.paper.PaperPlatform;
import dev.akinova.zero.testfixtures.demo.TestPlugin;
import dev.akinova.zero.testfixtures.recipes.*;
import io.papermc.paper.event.server.ServerResourcesReloadedEvent;
import org.bukkit.*;
import org.bukkit.inventory.*;
import org.bukkit.plugin.PluginDescriptionFile;
import org.junit.jupiter.api.*;
import org.mockbukkit.mockbukkit.*;

class RecipeIntegrationTest {
    private ServerMock server;
    private TestPlugin plugin;
    private Zero zero;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        plugin =
                MockBukkit.loadWith(
                        TestPlugin.class,
                        new PluginDescriptionFile("RecipeTest", "1", TestPlugin.class.getName()));
    }

    @AfterEach
    void close() {
        try {
            if (zero != null) zero.close();
        } finally {
            MockBukkit.unmock();
        }
    }

    static Recipes.Spec spec(Material output) {
        return Recipes.shaped()
                .shape("AA")
                .ingredient('A', Material.EMERALD)
                .result(output)
                .build();
    }

    @Test
    void foreignReplacementWithSameOutputIsNotDeleted() {
        zero = Zero.builder(plugin, PaperPlatform.create(plugin)).enable();
        var handle = zero.recipes().register("saved", spec(Material.STONE));
        server.removeRecipe(handle.key());
        var other =
                new ShapedRecipe(handle.key(), new ItemStack(Material.STONE))
                        .shape("AA")
                        .setIngredient('A', Material.DIAMOND);
        server.addRecipe(other);
        assertThatThrownBy(() -> handle.replace(spec(Material.GOLD_INGOT)))
                .isInstanceOf(IllegalStateException.class);
        handle.close();
        assertThat(server.hasRecipe(handle.key())).isTrue();
    }

    @Test
    void conflictRollsBack() {
        assertThatThrownBy(
                        () ->
                                Zero.builder(plugin, PaperPlatform.create(plugin))
                                        .component(RecipeConflict.class)
                                        .enable())
                .hasMessageContaining("duplicate");
        assertThat(server.hasRecipe(new NamespacedKey(plugin, "duplicate"))).isFalse();
    }

    @Test
    void registriesAreScopedRecoverableAndOptIn() {
        zero =
                Zero.builder(plugin, PaperPlatform.create(plugin))
                        .component(RecipeDefinitions.class)
                        .enable();
        var fixed = new NamespacedKey(plugin, "fixed");
        var dynamic = new NamespacedKey(plugin, "dynamic");
        var registry = zero.recipes();
        assertThatThrownBy(() -> registry.register("fixed", spec(Material.STONE)))
                .hasMessageContaining("fixed");
        var temp =
                registry.register(
                        "event",
                        Recipes.shapeless()
                                .ingredient(Material.COAL)
                                .result(Material.STONE)
                                .build());
        assertThat(server.hasRecipe(temp.key())).isTrue();
        temp.close();
        temp.close();
        assertThat(server.getRecipe(dynamic).getResult().getType()).isEqualTo(Material.COAL);
        assertThat(zero.reload().successful()).isTrue();
        assertThat(server.getRecipe(dynamic).getResult().getType()).isEqualTo(Material.DIAMOND);
        assertThat(zero.reload().failures())
                .anyMatch(error -> error.location().contains("dynamic"));
        assertThat(server.getRecipe(dynamic).getResult().getType()).isEqualTo(Material.DIAMOND);
        server.removeRecipe(fixed);
        server.getPluginManager()
                .callEvent(
                        new ServerResourcesReloadedEvent(
                                ServerResourcesReloadedEvent.Cause.COMMAND));
        assertThat(server.hasRecipe(fixed)).isTrue();
        assertThat(server.hasRecipe(temp.key())).isFalse();
        zero.close();
        assertThat(server.hasRecipe(fixed)).isFalse();
        assertThat(server.hasRecipe(dynamic)).isFalse();
        assertThatThrownBy(() -> registry.register("late", spec(Material.STONE)))
                .isInstanceOf(ZeroException.class);
    }
}
