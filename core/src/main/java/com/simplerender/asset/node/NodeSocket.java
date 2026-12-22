package com.simplerender.asset.node;

import com.simplerender.math.Vector3f;

/**
 * One input or output of a {@link NodeType}.
 *
 * @param name         unique among the node's inputs (or among its outputs); also the label
 * @param defaultValue of an input without a link; {@code null} for outputs, shader inputs and implicit inputs
 * @param min          for number inputs: the range a slider offers and edits are clamped to; may be infinite
 * @param implicit     what an input without a link and without a value of its own reads
 */
public record NodeSocket(String name, SocketType type, NodeValue defaultValue, float min, float max,
        Implicit implicit) {

    /** The value of an unlinked input that shows no field: the mesh's UVs or the surface normal. */
    public enum Implicit {
        NONE,
        /** (u, v, 0) of UV set 0, like Texture Coordinate's UV output. */
        UV,
        /** The shading normal, like Texture Coordinate's Normal output. */
        NORMAL
    }

    /** Whether an unlinked input shows a value of its own (a slider, colour or vector field). */
    public boolean hasValue() {
        return defaultValue != null;
    }

    static NodeSocket number(String name, float value, float min, float max) {
        return new NodeSocket(name, SocketType.FLOAT, new NodeValue.Scalar(value), min, max, Implicit.NONE);
    }

    static NodeSocket color(String name, float r, float g, float b) {
        return new NodeSocket(name, SocketType.COLOR, new NodeValue.Rgb(new Vector3f(r, g, b)), 0, 1, Implicit.NONE);
    }

    static NodeSocket vector(String name, float x, float y, float z) {
        return new NodeSocket(name, SocketType.VECTOR, new NodeValue.Xyz(new Vector3f(x, y, z)),
                Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY, Implicit.NONE);
    }

    static NodeSocket implicit(String name, Implicit implicit) {
        return new NodeSocket(name, SocketType.VECTOR, null, 0, 0, implicit);
    }

    static NodeSocket shader(String name) {
        return new NodeSocket(name, SocketType.SHADER, null, 0, 0, Implicit.NONE);
    }

    static NodeSocket out(String name, SocketType type) {
        return new NodeSocket(name, type, null, 0, 0, Implicit.NONE);
    }
}
