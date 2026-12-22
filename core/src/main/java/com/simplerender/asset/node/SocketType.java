package com.simplerender.asset.node;

/**
 * What flows along a link. When a link joins two different kinds, values convert as in Blender: a number
 * becomes a grey colour or a vector of three equal parts, a colour becomes its luminance
 * (0.2126 R + 0.7152 G + 0.0722 B) or the vector (R, G, B), and a vector becomes the average of its parts or
 * the colour (X, Y, Z). A shader goes only into a shader input, and nothing else does.
 */
public enum SocketType {
    FLOAT,
    COLOR,
    VECTOR,
    SHADER;

    /** Whether an output of this type may be linked to an input of type {@code input}. */
    public boolean canLinkTo(SocketType input) {
        return (this == SHADER) == (input == SHADER);
    }
}
