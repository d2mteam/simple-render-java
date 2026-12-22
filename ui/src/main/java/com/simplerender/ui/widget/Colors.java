package com.simplerender.ui.widget;

import com.simplerender.math.Rgba;
import com.simplerender.math.Vector3f;
import javafx.scene.paint.Color;

/** The editor shows sRGB colours, as every colour picker does; the scene stores linear ones. */
public final class Colors {
    private Colors() {
    }

    public static Color toUi(Vector3f linear) {
        return Color.color(toSrgb(linear.x()), toSrgb(linear.y()), toSrgb(linear.z()));
    }

    public static Vector3f fromUi(Color color) {
        return new Vector3f(toLinear(color.getRed()), toLinear(color.getGreen()), toLinear(color.getBlue()));
    }

    /** Opacity is the same in both. */
    public static Color toUi(Rgba linear) {
        return Color.color(toSrgb(linear.r()), toSrgb(linear.g()), toSrgb(linear.b()), clamp(linear.a()));
    }

    public static Rgba rgbaFromUi(Color color) {
        return new Rgba(toLinear(color.getRed()), toLinear(color.getGreen()), toLinear(color.getBlue()),
                (float) color.getOpacity());
    }

    private static double toSrgb(float linear) {
        double value = clamp(linear);
        return value <= 0.0031308 ? value * 12.92 : 1.055 * Math.pow(value, 1.0 / 2.4) - 0.055;
    }

    private static float toLinear(double srgb) {
        return (float) (srgb <= 0.04045 ? srgb / 12.92 : Math.pow((srgb + 0.055) / 1.055, 2.4));
    }

    private static double clamp(double value) {
        return Math.clamp(value, 0.0, 1.0);
    }
}
