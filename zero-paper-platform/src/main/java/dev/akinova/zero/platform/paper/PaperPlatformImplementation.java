package dev.akinova.zero.platform.paper;

import dev.akinova.zero.api.command.SuggestionProvider;
import dev.akinova.zero.api.command.spi.CommandInstaller;
import dev.akinova.zero.api.config.spi.ConfigBinder;
import dev.akinova.zero.api.entry.Platform;
import dev.akinova.zero.api.item.ItemMarker;
import dev.akinova.zero.api.item.Recipes;
import dev.akinova.zero.api.item.ScopedInventory;
import dev.akinova.zero.api.item.spi.InventoryStore;
import dev.akinova.zero.api.item.spi.ItemRenderer;
import dev.akinova.zero.api.particle.Particles;
import dev.akinova.zero.api.runtime.Scheduler;
import dev.akinova.zero.api.runtime.execution.ExecutionService;
import dev.akinova.zero.api.runtime.selection.SelectionService;
import dev.akinova.zero.api.runtime.spi.ListenerRegistrar;
import dev.akinova.zero.api.text.Messages;
import dev.akinova.zero.api.ui.spi.UiBackend;
import dev.akinova.zero.bukkit.command.internal.BukkitCommandInstaller;
import dev.akinova.zero.bukkit.config.internal.YamlConfigBinder;
import dev.akinova.zero.bukkit.item.internal.MessagesItemRenderer;
import dev.akinova.zero.bukkit.item.internal.inventory.BukkitScopedInventories;
import dev.akinova.zero.bukkit.runtime.execution.internal.BukkitExecutionService;
import dev.akinova.zero.bukkit.runtime.internal.BukkitListenerRegistrar;
import dev.akinova.zero.bukkit.runtime.internal.BukkitRuntimeBackend;
import dev.akinova.zero.bukkit.runtime.internal.PlayerCacheListener;
import dev.akinova.zero.bukkit.runtime.internal.TaskScheduler;
import dev.akinova.zero.bukkit.runtime.selection.internal.BukkitSelectionService;
import dev.akinova.zero.bukkit.text.internal.AdventureTextBackend;
import dev.akinova.zero.bukkit.ui.internal.BukkitUiBackend;
import dev.akinova.zero.data.internal.JsonDataStore;
import dev.akinova.zero.kernel.command.ArgumentType;
import dev.akinova.zero.kernel.config.spi.ConfigConverter;
import dev.akinova.zero.kernel.data.DataStore;
import dev.akinova.zero.kernel.runtime.spi.RuntimeBackend;
import dev.akinova.zero.kernel.text.spi.TextBackend;
import dev.akinova.zero.platform.paper.ui.internal.PaperDialogPresenter;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.logging.Logger;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * The Paper {@link Platform} implementation. Package-private: plugin authors use the {@link
 * PaperPlatform} entry or its static factories, and Folia composes this class through {@link
 * PaperPlatform#create(JavaPlugin, RuntimeBackend)}.
 */
final class PaperPlatformImplementation implements Platform {

    private final JavaPlugin plugin;
    private final RuntimeBackend runtime;
    private final TaskScheduler scheduler;
    private final BukkitExecutionService execution;
    private BukkitSelectionService selection;

    PaperPlatformImplementation(JavaPlugin plugin) {
        this(plugin, new BukkitRuntimeBackend(plugin));
    }

    PaperPlatformImplementation(JavaPlugin plugin, RuntimeBackend runtime) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.scheduler = new TaskScheduler(runtime);
        this.execution = new BukkitExecutionService(plugin, runtime);
    }

    @Override
    public RuntimeBackend runtime() {
        return runtime;
    }

    @Override
    public Scheduler scheduler() {
        return scheduler;
    }

    @Override
    public ExecutionService execution() {
        return execution;
    }

    @Override
    public TextBackend text() {
        return new AdventureTextBackend(plugin.getLogger());
    }

    @Override
    public DataStore dataStore(Path directory, Logger logger, Duration flushTimeout) {
        return new JsonDataStore(directory, scheduler, logger, flushTimeout);
    }

    @Override
    public ConfigBinder config(Map<Class<?>, ConfigConverter<?>> converters) {
        return new YamlConfigBinder(plugin, converters);
    }

    @Override
    public CommandInstaller commands(
            Messages messages,
            Map<Class<?>, ArgumentType<?>> argumentTypes,
            Map<String, SuggestionProvider> suggestions,
            Map<String, IntSupplier> cooldownProviders) {
        return new BukkitCommandInstaller(
                plugin, scheduler, messages, argumentTypes, suggestions, cooldownProviders);
    }

    @Override
    public ItemRenderer items(Messages messages, ItemMarker marker) {
        return new MessagesItemRenderer(messages, marker);
    }

    @Override
    public Particles particles(Particles.Extension extension) {
        return new dev.akinova.zero.bukkit.particle.internal.BukkitParticles(execution, extension);
    }

    @Override
    public Recipes.Registry recipes(ItemRenderer items, Recipes.Extension extension) {
        return new dev.akinova.zero.bukkit.item.internal.BukkitRecipes(
                plugin, runtime, items, extension);
    }

    @Override
    public ScopedInventory.Backend scopedInventories(
            Path directory,
            Optional<InventoryStore> store,
            Consumer<ScopedInventory.RecoveryFailure> handler) {
        return new BukkitScopedInventories(
                plugin, runtime, execution, execution::observe, directory, store, handler);
    }

    @Override
    public UiBackend ui(Messages messages, ItemRenderer itemRenderer) {
        return new BukkitUiBackend(
                plugin, runtime, scheduler, messages, itemRenderer, new PaperDialogPresenter());
    }

    @Override
    public synchronized SelectionService selection() {
        if (selection == null) {
            selection = new BukkitSelectionService(plugin, runtime, execution);
        }
        return selection;
    }

    @Override
    public ListenerRegistrar listenerRegistrar() {
        return new BukkitListenerRegistrar(plugin);
    }

    @Override
    public Object playerCacheCleanup(Consumer<UUID> purge) {
        return new PlayerCacheListener(purge);
    }

    @Override
    public void close() {
        BukkitSelectionService selectionToClose;
        synchronized (this) {
            selectionToClose = selection;
            selection = null;
        }
        try {
            if (selectionToClose != null) {
                selectionToClose.close();
            }
        } finally {
            try {
                execution.close();
            } finally {
                scheduler.close();
            }
        }
    }
}
