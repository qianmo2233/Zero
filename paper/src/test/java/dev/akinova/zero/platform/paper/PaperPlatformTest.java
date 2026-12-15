package dev.akinova.zero.platform.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.akinova.zero.api.entry.Platform;
import dev.akinova.zero.api.item.ItemMarker;
import dev.akinova.zero.api.text.Messages;
import dev.akinova.zero.api.ui.spi.UiBackend;
import dev.akinova.zero.bukkit.command.internal.BukkitCommandInstaller;
import dev.akinova.zero.bukkit.config.internal.YamlConfigBinder;
import dev.akinova.zero.bukkit.item.internal.MessagesItemRenderer;
import dev.akinova.zero.bukkit.runtime.execution.internal.BukkitExecutionService;
import dev.akinova.zero.bukkit.runtime.internal.BukkitListenerRegistrar;
import dev.akinova.zero.bukkit.runtime.internal.BukkitRuntimeBackend;
import dev.akinova.zero.bukkit.runtime.internal.PlayerCacheListener;
import dev.akinova.zero.bukkit.runtime.internal.TaskScheduler;
import dev.akinova.zero.bukkit.runtime.selection.internal.BukkitSelectionService;
import dev.akinova.zero.bukkit.text.internal.AdventureTextBackend;
import dev.akinova.zero.bukkit.ui.internal.BukkitUiBackend;
import dev.akinova.zero.data.internal.JsonDataStore;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.plugin.PluginMock;

class PaperPlatformTest {

    private PluginMock plugin;
    private Platform platform;
    private Messages messages;

    @BeforeEach
    void setUp() {
        MockBukkit.mock();
        plugin = MockBukkit.createMockPlugin("ZeroPaperPlatform");
        platform = PaperPlatform.create(plugin);
        messages =
                new Messages(
                        "paper-test",
                        new AdventureTextBackend(Logger.getLogger("paper-platform-test")),
                        Locale.US,
                        Path.of("build", "missing-messages"));
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    void wiresTheBukkitAdapters() {
        Platform contract = platform;
        assertThat(contract.runtime()).isInstanceOf(BukkitRuntimeBackend.class);
        assertThat(contract.scheduler()).isInstanceOf(TaskScheduler.class);
        assertThat(contract.execution()).isInstanceOf(BukkitExecutionService.class);
        assertThat(contract.execution()).isSameAs(contract.execution());
        assertThat(contract.text()).isInstanceOf(AdventureTextBackend.class);
        assertThat(contract.config(Map.of())).isInstanceOf(YamlConfigBinder.class);
        assertThat(contract.commands(messages, Map.of(), Map.of(), Map.of()))
                .isInstanceOf(BukkitCommandInstaller.class);
        assertThat(contract.items(messages, ItemMarker.forPlugin(plugin)))
                .isInstanceOf(MessagesItemRenderer.class);
        assertThat(contract.selection()).isInstanceOf(BukkitSelectionService.class);
        assertThat(contract.selection().onlinePlayers().count()).isZero();
        assertThat(contract.listenerRegistrar()).isInstanceOf(BukkitListenerRegistrar.class);
        assertThat(contract.playerCacheCleanup(ignored -> {}))
                .isInstanceOf(PlayerCacheListener.class);
    }

    @Test
    void opensTheDataStoreAndClosesIt(@TempDir Path directory) {
        JsonDataStore store =
                (JsonDataStore)
                        platform.dataStore(
                                directory.resolve("data"),
                                Logger.getLogger("data"),
                                Duration.ofSeconds(5));
        assertThat(store).isNotNull();
        store.close();
    }

    @Test
    void uiBackendRegistersItsListenerAndShutsDown() {
        UiBackend backend =
                platform.ui(messages, platform.items(messages, ItemMarker.forPlugin(plugin)));
        assertThat(backend).isInstanceOf(BukkitUiBackend.class);
        backend.shutdown();
    }

    @Test
    void closeIsIdempotent() {
        platform.close();
        platform.close();
    }

    @Test
    void selectsThePaperRuntimeWhenFoliaIsAbsent() {
        assertThat(PaperPlatforms.isFolia()).isFalse();
        Platform created = PaperPlatform.create(plugin);
        try {
            assertThat(created.runtime()).isInstanceOf(BukkitRuntimeBackend.class);
            assertThat(created.scheduler()).isInstanceOf(TaskScheduler.class);
        } finally {
            created.close();
        }
    }
}
