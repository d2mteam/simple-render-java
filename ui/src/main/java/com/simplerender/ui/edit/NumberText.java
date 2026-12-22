package com.simplerender.ui.edit;

import java.util.Locale;
import java.util.OptionalDouble;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads and writes numbers as the editor shows them, the same way whatever the computer's language. */
public final class NumberText {
    /** A number with a point or comma, optionally followed by a unit such as "m" or "°". */
    private static final Pattern NUMBER =
            Pattern.compile("\\s*([+-]?(?:\\d+[.,]?\\d*|[.,]\\d+)(?:[eE][+-]?\\d+)?)\\s*(?:[a-zA-Z°%/]+)?\\s*");

    private NumberText() {
    }

    /** Reads what the user typed: "1.5", "1,5", "-.5", "90°" and "2 m" all work. Empty if it is no number. */
    public static OptionalDouble parse(String text) {
        Matcher matcher = NUMBER.matcher(text);
        if (!matcher.matches()) {
            return OptionalDouble.empty();
        }
        double value = Double.parseDouble(matcher.group(1).replace(',', '.'));
        return Double.isFinite(value) ? OptionalDouble.of(value) : OptionalDouble.empty();
    }

    /** Always {@code decimals} digits after the point, so numbers don't jump around while they change. */
    public static String fixed(double value, int decimals) {
        String text = String.format(Locale.ROOT, "%." + decimals + "f", value);
        return text.matches("-0[.0]*") ? text.substring(1) : text; // no "-0.00"
    }

    /** As many digits as needed, at most six after the point: "2.5", "3", "0.333333". */
    public static String exact(double value) {
        String text = fixed(value, 6);
        return text.contains(".") ? text.replaceAll("0+$", "").replaceAll("\\.$", "") : text;
    }
}
