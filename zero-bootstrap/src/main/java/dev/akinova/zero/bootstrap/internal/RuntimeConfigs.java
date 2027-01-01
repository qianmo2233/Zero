package dev.akinova.zero.bootstrap.internal;

import dev.akinova.zero.api.config.spi.ConfigBinder;
import dev.akinova.zero.api.entry.Platform;
import dev.akinova.zero.api.runtime.ReloadReport;
import dev.akinova.zero.api.text.Messages;
import dev.akinova.zero.kernel.config.ConfigModel;
import dev.akinova.zero.kernel.runtime.Diagnostic;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import dev.akinova.zero.kernel.runtime.internal.Container;
import dev.akinova.zero.kernel.runtime.internal.ScheduledTasks;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The bound configuration models of one runtime: declared models bound during activation, on-demand
 * models bound on the global thread, and the reload that refreshes every bound model independently
 * before rescheduling key-bound tasks.
 */
final class RuntimeConfigs {

    private static final String PREFIX = "[Zero] ";

    private final Platform platform;
    private final ZeroSettings settings;
    private final Map<Class<?>, ConfigModel> bound = new ConcurrentHashMap<>();

    RuntimeConfigs(Platform platform, ZeroSettings settings) {
        this.platform = Objects.requireNonNull(platform, "platform");
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    ConfigModel get(Class<?> type) {
        return bound.get(type);
    }

    void bindDeclared(List<Class<?>> configClasses, Container container) {
        if (configClasses.isEmpty()) {
            return;
        }
        ConfigBinder binder = platform.config(settings.converters());
        for (Class<?> configClass : configClasses) {
            ConfigModel model = (ConfigModel) container.create(configClass);
            binder.bind(model, configClass);
            container.registerSingleton(configClass, model);
            bound.put(configClass, model);
        }
    }

    ConfigModel bindOnDemand(Class<? extends ConfigModel> type, Container container) {
        ConfigModel model = (ConfigModel) container.create(type);
        ConfigBinder binder = platform.config(settings.converters());
        binder.bind(model, type);
        container.registerSingleton(type, model);
        bound.put(type, model);
        return model;
    }

    ReloadReport reload(
            Messages messages,
            ScheduledTasks.Schedules schedules,
            RecipeDeclarations recipes,
            Logger logger) {
        int messageEntries = messages.reload();
        int reloaded = 0;
        List<Diagnostic> failures = new ArrayList<>();
        for (Map.Entry<Class<?>, ConfigModel> entry : bound.entrySet()) {
            Class<?> configClass = entry.getKey();
            ConfigModel model = entry.getValue();
            try {
                model.reload();
                reloaded++;
            } catch (ZeroException failure) {
                if (failure.diagnostics().isEmpty()) {
                    failures.add(
                            new Diagnostic(
                                    failure.code(), configClass.getName(), failure.getMessage()));
                } else {
                    failures.addAll(failure.diagnostics());
                }
                logReloadFailure(logger, configClass, failure);
            } catch (RuntimeException failure) {
                failures.add(
                        new Diagnostic(
                                ErrorCode.CONFIG_VALIDATION_FAILED,
                                configClass.getName(),
                                failure.getMessage() == null
                                        ? failure.getClass().getSimpleName()
                                        : failure.getMessage()));
                logReloadFailure(logger, configClass, failure);
            }
        }
        // Key-bound scheduled tasks re-read their providers after the configurations are
        // refreshed, so an operator interval applies without a restart. A failing provider keeps
        // the previous schedule and is reported like a configuration failure.
        failures.addAll(schedules.reschedule());
        failures.addAll(recipes.reload());
        logger.info(
                PREFIX
                        + "Reloaded "
                        + reloaded
                        + " configs and "
                        + messageEntries
                        + " catalog entries; "
                        + failures.size()
                        + " failure(s).");
        return new ReloadReport(reloaded, messageEntries, failures);
    }

    private static void logReloadFailure(
            Logger logger, Class<?> configClass, RuntimeException failure) {
        logger.log(
                Level.WARNING,
                PREFIX
                        + ErrorCode.CONFIG_VALIDATION_FAILED.code()
                        + " reload failed for "
                        + configClass.getName(),
                failure);
    }
}
