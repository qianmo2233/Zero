package dev.akinova.zero.kernel.config.internal;

import dev.akinova.zero.kernel.config.Range;
import dev.akinova.zero.kernel.config.Size;
import java.util.Collection;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** Constraints on a converted entry. Binding and saving use the same diagnostic order. */
public record ConfigConstraints(
        Class<?> type,
        Range range,
        dev.akinova.zero.kernel.config.Pattern pattern,
        Size size,
        boolean notEmpty) {
    /** Returns the first violation, or null when the value is valid. */
    public String validate(Object value) {
        if (range != null) {
            if (!(value instanceof Number number)) {
                return "@Range needs a number";
            }
            boolean decimal =
                    type == double.class
                            || type == Double.class
                            || type == float.class
                            || type == Float.class;
            double asDouble = number.doubleValue();
            if (!Double.isFinite(asDouble) || asDouble < range.min() || asDouble > range.max()) {
                return "expected "
                        + range.min()
                        + ".."
                        + range.max()
                        + ", got "
                        + (decimal ? asDouble : number.longValue());
            }
        }
        if (pattern != null) {
            if (!(value instanceof String text)) {
                return "@Pattern needs a string";
            }
            try {
                if (!Pattern.compile(pattern.value()).matcher(text).matches()) {
                    return "value does not match " + pattern.value();
                }
            } catch (PatternSyntaxException failure) {
                return "invalid @Pattern expression";
            }
        }
        if (size != null) {
            Integer length = length(value);
            if (length == null) {
                return "@Size needs a string or collection";
            }
            if (length < size.min() || length > size.max()) {
                return "expected length " + size.min() + ".." + size.max() + ", got " + length;
            }
        }
        if (notEmpty) {
            Integer length = length(value);
            if (length == null) {
                return "@NotEmpty needs a string or collection";
            }
            if (length == 0) {
                return "must not be empty";
            }
        }
        return null;
    }

    private static Integer length(Object value) {
        if (value instanceof String text) {
            return text.length();
        }
        if (value instanceof Collection<?> collection) {
            return collection.size();
        }
        return null;
    }
}
