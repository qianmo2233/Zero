package dev.akinova.zero.particle;

import java.util.Objects;

/**
 * Stable relative path into an animation. Independent of sibling order and safe to share.
 *
 * @since 0.13.0
 */
public record Part(String path) {
    public Part {
        if (!Objects.requireNonNull(path).matches("[a-zA-Z0-9_-]+(/[a-zA-Z0-9_-]+)*"))
            throw new IllegalArgumentException("Invalid part path: " + path);
    }

    public Part then(Part child) {
        return new Part(path + "/" + child.path);
    }

    String first() {
        int i = path.indexOf('/');
        return i < 0 ? path : path.substring(0, i);
    }

    Part tail() {
        int i = path.indexOf('/');
        return i < 0 ? null : new Part(path.substring(i + 1));
    }
}
