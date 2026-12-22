package com.simplerender.render.nodes;

import com.simplerender.math.Vector3f;
import java.util.Arrays;

/**
 * The numbers of a node graph, packed into one {@code uniform vec4} array. The shader refers to them by
 * position, so changing a number never changes the shader text and never recompiles it.
 */
final class ConstantPool {
    static final String UNIFORM = "uNodeConstants";
    private static final String COMPONENTS = "xyzw";

    private float[] values = new float[16];
    private int used;

    /** A GLSL expression (a float) that reads the number. */
    String scalar(float value) {
        return add(value);
    }

    /** A GLSL expression (a vec3) that reads the three numbers. */
    String vec3(Vector3f value) {
        return add(value.x(), value.y(), value.z());
    }

    /** A GLSL expression (a vec4) that reads the four numbers. */
    String vec4(float x, float y, float z, float w) {
        return add(x, y, z, w);
    }

    /** How many vec4 the array needs. */
    int slots() {
        return (used + 3) / 4;
    }

    float[] values() {
        return Arrays.copyOf(values, slots() * 4);
    }

    /** Numbers never straddle two vec4, so a swizzle reads them. */
    private String add(float... numbers) {
        if (used % 4 + numbers.length > 4) {
            used = slots() * 4;
        }
        if (used + numbers.length > values.length) {
            values = Arrays.copyOf(values, values.length * 2);
        }
        System.arraycopy(numbers, 0, values, used, numbers.length);
        String expression = UNIFORM + "[" + used / 4 + "]." + COMPONENTS.substring(used % 4, used % 4 + numbers.length);
        used += numbers.length;
        return expression;
    }
}
