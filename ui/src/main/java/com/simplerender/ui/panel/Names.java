package com.simplerender.ui.panel;

import java.util.Locale;

/** Turns the name of an enum value into text for the user: {@code ADDITIVE} becomes "Additive". */
final class Names {
    private Names() {
    }

    static String of(Object value) {
        if (!(value instanceof Enum<?> constant)) {
            return String.valueOf(value);
        }
        String words = constant.name().toLowerCase(Locale.ROOT).replace('_', ' ').replace("color", "colour");
        return Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }
}
