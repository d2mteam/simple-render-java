package com.simplerender.trace;

import com.simplerender.asset.MaterialData;

/**
 * The triangles that glow, so that paths can look for them, the brighter and larger the more often. Surfaces that
 * glow through a node graph are not in here: paths find them by chance only.
 */
final class Emitters {
    private final int[] triangles;
    private final int[] indexOf; // per triangle of the scene: its number in triangles, or -1
    private final Distribution choice;
    private final float[] areas;

    Emitters(TraceScene scene) {
        indexOf = new int[scene.size()];
        int count = 0;
        for (int i = 0; i < scene.size(); i++) {
            MaterialData material = scene.item(i).material();
            boolean glows = material.nodes() == null && material.emissiveStrength() > 0.0f
                    && !Colors.isBlack(material.emissiveColor()) && scene.areaNormal(i).length() > 0.0f;
            indexOf[i] = glows ? count++ : -1;
        }
        triangles = new int[count];
        areas = new float[count];
        float[] power = new float[count];
        for (int i = 0; i < scene.size(); i++) {
            int index = indexOf[i];
            if (index >= 0) {
                MaterialData material = scene.item(i).material();
                triangles[index] = i;
                areas[index] = 0.5f * scene.areaNormal(i).length();
                power[index] = areas[index] * material.emissiveStrength()
                        * Colors.luminance(material.emissiveColor());
            }
        }
        choice = count > 0 ? new Distribution(power) : null;
    }

    boolean isEmpty() {
        return choice == null;
    }

    /** A triangle for {@code random}. */
    int choose(float random) {
        return triangles[choice.choose(random)];
    }

    /** How likely {@link #choose} gives a point of this triangle, per unit of area; 0 if it never does. */
    float density(int triangle) {
        int index = indexOf[triangle];
        return index < 0 ? 0.0f : choice.probability(index) / areas[index];
    }
}
