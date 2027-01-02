package dev.akinova.zero.bootstrap.internal;

import dev.akinova.zero.api.command.SuggestionProvider;
import dev.akinova.zero.api.item.Recipes;
import dev.akinova.zero.api.item.ScopedInventory;
import dev.akinova.zero.api.item.spi.InventoryStore;
import dev.akinova.zero.api.item.spi.ItemRenderer;
import dev.akinova.zero.api.particle.Particles;
import dev.akinova.zero.api.text.LocaleResolver;
import dev.akinova.zero.kernel.command.ArgumentType;
import dev.akinova.zero.kernel.config.spi.ConfigConverter;
import dev.akinova.zero.kernel.data.spi.DataBackend;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

/**
 * The immutable input of one activation: the declarations plus the builder settings. The builder
 * copies every collection, so the runtime never observes a later builder mutation.
 */
public record ZeroSettings(
        List<String> scanPrefixes,
        List<Class<?>> explicitComponents,
        List<Class<?>> explicitCommands,
        List<Class<?>> explicitConfigs,
        String messagesDirectory,
        String dataDirectory,
        Duration dataFlushTimeout,
        DataBackend dataBackend,
        ItemRenderer itemRenderer,
        Recipes.Extension recipeExtension,
        Particles.Extension particleExtension,
        boolean inventories,
        InventoryStore inventoryStore,
        Consumer<ScopedInventory.RecoveryFailure> recoveryHandler,
        Locale localeFallback,
        LocaleResolver localeResolver,
        Map<Class<?>, ArgumentType<?>> argumentTypes,
        Map<String, SuggestionProvider> suggestions,
        Map<String, IntSupplier> cooldownProviders,
        Map<String, IntSupplier> scheduleProviders,
        Map<Class<?>, ConfigConverter<?>> converters) {}
