package dev.akinova.zero.bukkit.item.internal;

import static org.assertj.core.api.Assertions.assertThat;

import dev.akinova.zero.api.item.ItemMarker;
import dev.akinova.zero.api.item.ItemSpec;
import dev.akinova.zero.api.item.Items;
import dev.akinova.zero.api.text.Messages;
import dev.akinova.zero.bukkit.text.internal.AdventureTextBackend;
import dev.akinova.zero.kernel.text.Arg;
import dev.akinova.zero.kernel.text.MessageKey;
import dev.akinova.zero.kernel.text.Text;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.logging.Logger;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

/**
 * AUD-E2E-03: a renderer instance has one marker identity. Both overloads of {@link
 * MessagesItemRenderer} write the marker keys the renderer was built with, and the no-viewer
 * overload still resolves catalog keys (in the fallback locale).
 */
class MessagesItemRendererTest {

    private ServerMock server;
    private Plugin plugin;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        plugin = MockBukkit.createMockPlugin("ItemRendererTest");
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    void bothOverloadsUseTheInjectedMarker(@TempDir Path directory) throws IOException {
        Files.writeString(
                directory.resolve("en.yml"),
                "hello: \"<green>Hello <name>\"\n",
                StandardCharsets.UTF_8);
        Messages messages = messages(directory);
        ItemMarker marker = ItemMarker.forPlugin(plugin);
        MessagesItemRenderer renderer = new MessagesItemRenderer(messages, marker);
        ItemSpec spec =
                Items.builder(Material.EMERALD)
                        .name(Text.of(MessageKey.of("demo:hello"), Arg.string("name", "Ada")))
                        .marker("shop:blade")
                        .build();

        ItemStack noViewer = renderer.render(spec);
        ItemStack withViewer = renderer.render(spec, server.addPlayer("Ada"));

        for (ItemStack stack : new ItemStack[] {noViewer, withViewer}) {
            assertThat(plain(stack)).isEqualTo("Hello Ada");
            assertThat(marker.readFrom(stack)).contains("shop:blade");
            assertThat(Items.read(stack, marker)).contains(spec);
            // The default marker key set is not written by a plugin-scoped renderer.
            assertThat(Items.read(stack)).isEmpty();
            assertThat(ItemMarker.read(stack)).isEmpty();
        }
    }

    @Test
    void defaultRendererKeepsTheSharedMarkerKeys(@TempDir Path directory) throws IOException {
        Files.writeString(
                directory.resolve("en.yml"), "hello: \"Hello\"\n", StandardCharsets.UTF_8);
        Messages messages = messages(directory);
        MessagesItemRenderer renderer = new MessagesItemRenderer(messages);
        ItemSpec spec = Items.builder(Material.EMERALD).marker("shared:blade").build();

        ItemStack stack = renderer.render(spec);

        assertThat(ItemMarker.read(stack)).contains("shared:blade");
        assertThat(Items.read(stack)).contains(spec);
    }

    private static Messages messages(Path directory) {
        Messages messages =
                new Messages(
                        "demo",
                        new AdventureTextBackend(Logger.getLogger("item-renderer-test")),
                        Locale.US,
                        directory);
        messages.reload();
        return messages;
    }

    private static String plain(ItemStack stack) {
        return PlainTextComponentSerializer.plainText()
                .serialize(stack.getItemMeta().displayName());
    }
}
