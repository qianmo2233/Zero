package dev.akinova.zero.ultraft;

import io.papermc.paper.event.server.ServerResourcesReloadedEvent;
import java.util.*;
import org.bukkit.*;
import org.bukkit.event.*;
import org.bukkit.inventory.*;

/**
 * Paper can select the plugin's own machine-only recipe even on a different model. Snapshot the
 * static recipes it could shadow before installing the first Ultraft recipe. Only restore
 * equivalent native layouts. Never retry a denied match.
 */
final class NativeRecipes implements Listener {
    private volatile Map<Object, List<NamespacedKey>> originals;
    private final Server server;
    private final Set<NamespacedKey> owned;

    NativeRecipes(Server server, Set<NamespacedKey> owned) {
        this.server = server;
        this.owned = owned;
        refresh();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void reload(ServerResourcesReloadedEvent event) {
        refresh();
    }

    private void refresh() {
        Map<Object, List<NamespacedKey>> snapshot = new HashMap<>();
        server.recipeIterator()
                .forEachRemaining(
                        recipe -> {
                            Object layout = layout(recipe);
                            if (layout != null
                                    && recipe instanceof Keyed keyed
                                    && !owned.contains(keyed.getKey()))
                                snapshot.computeIfAbsent(layout, k -> new ArrayList<>())
                                        .add(keyed.getKey());
                        });
        originals = Map.copyOf(snapshot);
    }

    private static Object layout(Recipe recipe) {
        if (recipe instanceof ShapedRecipe shaped) {
            var choices = shaped.getChoiceMap();
            var cells = new ArrayList<Object>();
            for (String row : shaped.getShape()) {
                cells.add(row.length());
                for (int i = 0; i < row.length(); i++) cells.add(choices.get(row.charAt(i)));
            }
            return cells;
        }
        if (recipe instanceof ShapelessRecipe shapeless) {
            Map<RecipeChoice, Integer> counts = new HashMap<>();
            for (var choice : shapeless.getChoiceList()) counts.merge(choice, 1, Integer::sum);
            return counts;
        }
        if (recipe instanceof CookingRecipe<?> cook) {
            Class<?> type =
                    cook instanceof FurnaceRecipe
                            ? FurnaceRecipe.class
                            : cook instanceof BlastingRecipe
                                    ? BlastingRecipe.class
                                    : cook instanceof SmokingRecipe
                                            ? SmokingRecipe.class
                                            : CampfireRecipe.class;
            return List.of(type, cook.getInputChoice());
        }
        return null;
    }

    Recipe original(Recipe recipe) {
        var signature = layout(recipe);
        if (signature == null) return null;
        for (var key : originals.getOrDefault(signature, List.of())) {
            if (owned.contains(key)) continue;
            var candidate = server.getRecipe(key);
            if (signature.equals(layout(candidate))) return candidate;
        }
        return null;
    }
}
