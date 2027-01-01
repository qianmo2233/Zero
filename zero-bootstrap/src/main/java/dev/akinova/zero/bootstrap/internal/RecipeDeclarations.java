package dev.akinova.zero.bootstrap.internal;

import dev.akinova.zero.api.entry.Platform;
import dev.akinova.zero.api.item.Recipes;
import dev.akinova.zero.api.item.RegisterRecipe;
import dev.akinova.zero.kernel.runtime.Diagnostic;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import dev.akinova.zero.kernel.runtime.internal.ComponentFactories;
import dev.akinova.zero.kernel.runtime.spi.RuntimeBackend;
import java.util.*;

final class RecipeDeclarations {
    private final Platform platform;
    private final ZeroServices services;
    private final RuntimeBackend backend;
    private final Recipes.Extension extension;
    private final List<Factory> reloadable = new ArrayList<>();
    private Recipes.Registry registry;
    private boolean closed;

    RecipeDeclarations(
            Platform platform,
            ZeroServices services,
            RuntimeBackend backend,
            Recipes.Extension extension) {
        this.platform = platform;
        this.services = services;
        this.backend = backend;
        this.extension = extension;
    }

    Recipes.Registry registry() {
        if (!backend.isGlobalThread())
            throw new ZeroException(
                    ErrorCode.LIFECYCLE_OFF_THREAD, "Recipes require the global thread");
        if (closed) throw new ZeroException(ErrorCode.LIFECYCLE_CLOSED, "Recipes closed");
        if (registry == null) registry = platform.recipes(services.items(), extension);
        return registry;
    }

    void discover(List<Object> instances) {
        Map<String, String> sources = new LinkedHashMap<>();
        for (var binding :
                ComponentFactories.bind(instances, RegisterRecipe.class, Recipes.Spec.class)) {
            String name = binding.annotation().value();
            String previous = sources.putIfAbsent(name, binding.location());
            if (previous != null)
                throw new ZeroException(
                        ErrorCode.DECLARATION_FAILED,
                        "Duplicate recipe "
                                + name
                                + " at "
                                + previous
                                + " and "
                                + binding.location());
            try {
                var handle = registry().register(name, binding.create().get());
                if (binding.annotation().reloadable()) reloadable.add(new Factory(binding, handle));
            } catch (RuntimeException failure) {
                throw new ZeroException(
                        ErrorCode.DECLARATION_FAILED,
                        "Recipe "
                                + name
                                + " at "
                                + binding.location()
                                + ": "
                                + failure.getMessage(),
                        failure);
            }
        }
    }

    List<Diagnostic> reload() {
        List<Diagnostic> failures = new ArrayList<>();
        for (Factory factory : reloadable) {
            try {
                factory.handle.replace(factory.binding.create().get());
            } catch (RuntimeException failure) {
                failures.add(
                        new Diagnostic(
                                ErrorCode.DECLARATION_FAILED,
                                factory.handle.key() + " at " + factory.binding.location(),
                                failure.toString()));
            }
        }
        return failures;
    }

    void close() {
        closed = true;
        reloadable.clear();
        if (registry != null) registry.close();
    }

    private record Factory(
            ComponentFactories.Binding<RegisterRecipe, Recipes.Spec> binding,
            Recipes.Registration handle) {}
}
