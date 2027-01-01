package dev.akinova.zero.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;

import dev.akinova.zero.Zero;
import dev.akinova.zero.api.item.ItemMarker;
import dev.akinova.zero.api.item.ItemSpec;
import dev.akinova.zero.api.item.Items;
import dev.akinova.zero.kernel.text.Text;
import dev.akinova.zero.platform.paper.PaperPlatform;
import dev.akinova.zero.testfixtures.demo.Point;
import dev.akinova.zero.testfixtures.demo.TestPlugin;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.CustomModelData;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.PluginDescriptionFile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

class ItemIntegrationTest {

    private ServerMock server;
    private TestPlugin plugin;
    private Zero zero;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        plugin =
                MockBukkit.loadWith(
                        TestPlugin.class,
                        new PluginDescriptionFile("ZeroDemo", "1.0.0", TestPlugin.class.getName()));
        zero =
                Zero.builder(plugin, PaperPlatform.create(plugin))
                        .scan("dev.akinova.zero.testfixtures.demo")
                        .argument(
                                Point.class,
                                raw -> {
                                    String[] parts = raw.split(",");
                                    return new Point(
                                            Integer.parseInt(parts[0]), Integer.parseInt(parts[1]));
                                })
                        .enable();
    }

    @AfterEach
    void tearDown() {
        if (zero != null) {
            zero.close();
            zero = null;
        }
        MockBukkit.unmock();
    }

    @Test
    void pluginScopedRendererPersistsTypedComponents() {
        PlayerMock player = server.addPlayer("Ada");
        ItemSpec spec =
                Items.builder(Material.DIAMOND_SWORD)
                        .name(Text.plain("Blade"))
                        .amount(1)
                        .glint(true)
                        .enchant(Enchantment.SHARPNESS, 3)
                        .addHiddenComponent(DataComponentTypes.ATTRIBUTE_MODIFIERS)
                        .customModelDataComponent(
                                CustomModelData.customModelData().addString("blade").build())
                        .marker("demo:blade")
                        .build();

        ItemStack stack = zero.items().render(spec, player);

        assertThat(stack.getData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE)).isTrue();
        assertThat(stack.getData(DataComponentTypes.ENCHANTMENTS).enchantments())
                .containsEntry(Enchantment.SHARPNESS, 3);
        assertThat(stack.getData(DataComponentTypes.TOOLTIP_DISPLAY).hiddenComponents())
                .contains(DataComponentTypes.ATTRIBUTE_MODIFIERS);
        assertThat(stack.getData(DataComponentTypes.CUSTOM_MODEL_DATA).strings())
                .containsExactly("blade");
        assertThat(ItemMarker.forPlugin(plugin).readFrom(stack)).contains("demo:blade");

        ItemSpec read = Items.read(stack, ItemMarker.forPlugin(plugin)).orElseThrow();
        assertThat(read).isEqualTo(spec);
    }
}
