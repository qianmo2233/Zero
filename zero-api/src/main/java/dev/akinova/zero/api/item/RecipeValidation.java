package dev.akinova.zero.api.item;

import java.util.HashSet;
import java.util.Set;

final class RecipeValidation {
    private RecipeValidation() {}

    static void check(Recipes.Spec spec) {
        int count = spec.inputs().size();
        switch (spec.kind()) {
            case SHAPED -> shape(spec);
            case SHAPELESS -> require(count >= 1 && count <= 9, "Expected 1 to 9 ingredients");
            case SMITHING_TRANSFORM, SMITHING_TRIM ->
                    require(count == 3, "Expected template, equipment and addition");
            case TRANSMUTE, BREWING -> require(count == 2, "Expected main input and addition");
            default -> require(count == 1, "Expected one ingredient");
        }
        if (spec.kind() == Recipes.Kind.SMITHING_TRIM) {
            require(
                    spec.pattern().isPresent() && spec.result().isEmpty(),
                    "Supply a trim pattern instead of a result");
        } else {
            require(spec.result().isPresent(), "Missing recipe result");
            if (spec.kind() == Recipes.Kind.TRANSMUTE)
                require(
                        spec.result().orElseThrow().materialOnly(),
                        "Transmutation requires a target Material");
        }
    }

    private static void shape(Recipes.Spec spec) {
        var rows = spec.shape();
        require(!rows.isEmpty() && rows.size() <= 3, "Expected 1 to 3 rows");
        int width = rows.getFirst().length();
        require(width >= 1 && width <= 3, "Expected 1 to 3 columns");
        Set<Character> symbols = new HashSet<>();
        for (String row : rows) {
            require(row.length() == width, "Unequal row lengths");
            for (char c : row.toCharArray()) if (c != ' ') symbols.add(c);
        }
        require(
                !symbols.isEmpty() && symbols.equals(spec.inputs().keySet()),
                "Shape symbols " + symbols + " do not match ingredients " + spec.inputs().keySet());
    }

    private static void require(boolean test, String message) {
        if (!test) throw new IllegalArgumentException(message);
    }
}
