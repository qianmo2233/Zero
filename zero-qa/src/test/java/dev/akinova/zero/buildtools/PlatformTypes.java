package dev.akinova.zero.buildtools;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaField;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.domain.JavaType;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The single source of truth for the controlled platform types (ADR-0003, ARCH-Z09). The API index
 * exports {@link #ALLOWED} and the signature gate checks every public API position against it:
 * fields, method and constructor parameters and returns, generic arguments, array elements,
 * superclasses, interfaces and type-parameter bounds.
 */
public final class PlatformTypes {

    public static final List<String> ALLOWED =
            List.of(
                    "org.bukkit.entity.Player",
                    "org.bukkit.command.CommandSender",
                    "org.bukkit.inventory.ItemStack",
                    "org.bukkit.Location",
                    "org.bukkit.World",
                    "org.bukkit.entity.Entity",
                    "org.bukkit.Material",
                    "org.bukkit.Particle",
                    "org.bukkit.Color",
                    "org.bukkit.enchantments.Enchantment",
                    "org.bukkit.NamespacedKey",
                    "org.bukkit.plugin.Plugin",
                    "io.papermc.paper.datacomponent.DataComponentType",
                    "io.papermc.paper.datacomponent.item.CustomModelData",
                    "net.kyori.adventure.text.Component",
                    "net.kyori.adventure.audience.Audience",
                    "org.bukkit.entity.EntityType",
                    "org.bukkit.Chunk",
                    "org.bukkit.event.Event",
                    "org.bukkit.event.EventPriority",
                    "org.bukkit.persistence.PersistentDataType",
                    "org.bukkit.block.TileState");

    /** Packages whose public types expose platform types by contract. */
    private static final List<String> SUBJECT_PREFIXES =
            List.of("dev.akinova.zero.api.", "dev.akinova.zero.kernel.");

    /** Platform families that may only appear in a public signature through {@link #ALLOWED}. */
    private static final List<String> PLATFORM_PREFIXES =
            List.of("org.bukkit.", "io.papermc.", "net.kyori.adventure.");

    private PlatformTypes() {}

    public static List<Violation> check(JavaClasses classes) {
        List<Violation> violations = new ArrayList<>();
        for (JavaClass type : classes) {
            if (!isSubject(type)) {
                continue;
            }
            Set<JavaClass> used = new LinkedHashSet<>();
            for (JavaField field : type.getFields()) {
                if (isPublic(field)) {
                    collect(field.getType(), used);
                }
            }
            for (var method : type.getMethods()) {
                if (isPublic(method)) {
                    collect(method, used);
                }
            }
            for (var constructor : type.getConstructors()) {
                if (isPublic(constructor)) {
                    collect(constructor, used);
                }
            }
            type.getSuperclass().ifPresent(superclass -> collect(superclass, used));
            type.getInterfaces().forEach(contract -> collect(contract, used));
            type.getTypeParameters().forEach(parameter -> collect(parameter, used));

            for (JavaClass raw : used) {
                if (!isPlatformType(raw.getName())) {
                    continue;
                }
                String base = baseName(raw.getName());
                if (!ALLOWED.contains(base)) {
                    violations.add(
                            new Violation(
                                    "PLATFORM_TYPE",
                                    type.getName(),
                                    0,
                                    type.getName()
                                            + " exposes non-allowlisted platform type "
                                            + raw.getName()));
                }
            }
        }
        return violations;
    }

    /**
     * The allowlisted base names that actually appear in the public signatures of {@code classes}.
     */
    public static Set<String> usedAllowlistedTypes(JavaClasses classes) {
        Set<String> used = new LinkedHashSet<>();
        for (JavaClass type : classes) {
            if (!isSubject(type)) {
                continue;
            }
            Set<JavaClass> involved = new LinkedHashSet<>();
            for (JavaField field : type.getFields()) {
                if (isPublic(field)) {
                    collect(field.getType(), involved);
                }
            }
            for (var method : type.getMethods()) {
                if (isPublic(method)) {
                    collect(method, involved);
                }
            }
            for (var constructor : type.getConstructors()) {
                if (isPublic(constructor)) {
                    collect(constructor, involved);
                }
            }
            type.getSuperclass().ifPresent(superclass -> collect(superclass, involved));
            type.getInterfaces().forEach(contract -> collect(contract, involved));
            type.getTypeParameters().forEach(parameter -> collect(parameter, involved));
            for (JavaClass raw : involved) {
                if (isPlatformType(raw.getName())) {
                    String base = baseName(raw.getName());
                    if (ALLOWED.contains(base)) {
                        used.add(base);
                    }
                }
            }
        }
        return used;
    }

    public static boolean isPlatformType(String name) {
        for (String prefix : PLATFORM_PREFIXES) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    public static String baseName(String name) {
        int nested = name.indexOf('$');
        return nested > 0 ? name.substring(0, nested) : name;
    }

    private static boolean isSubject(JavaClass type) {
        String name = type.getName();
        // Optional artifacts share their extension package with package-private adapters.
        if (ApiIndex.PUBLIC_EXTENSION_PACKAGES.contains(type.getPackageName())
                && type.getModifiers().contains(JavaModifier.PUBLIC)) return true;
        for (String prefix : SUBJECT_PREFIXES) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isPublic(JavaField field) {
        return field.getModifiers().contains(JavaModifier.PUBLIC);
    }

    private static boolean isPublic(JavaCodeUnit codeUnit) {
        return codeUnit.getModifiers().contains(JavaModifier.PUBLIC);
    }

    private static void collect(JavaCodeUnit codeUnit, Set<JavaClass> used) {
        used.addAll(codeUnit.getAllInvolvedRawTypes());
    }

    private static void collect(JavaType type, Set<JavaClass> used) {
        used.addAll(type.getAllInvolvedRawTypes());
    }
}
