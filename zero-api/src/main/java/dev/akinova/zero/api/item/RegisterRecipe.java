package dev.akinova.zero.api.item;

import java.lang.annotation.*;

/**
 * Registers a no-argument instance method returning {@link Recipes.Spec} on a managed component.
 * The method runs on the global thread after injection and again on reload only when opted in. The
 * owning Zero instance removes the registration on close.
 *
 * @since 0.11.0
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RegisterRecipe {
    /** Plugin-local recipe path. */
    String value();

    /** Whether to rebuild this definition after configuration reload. */
    boolean reloadable() default false;
}
