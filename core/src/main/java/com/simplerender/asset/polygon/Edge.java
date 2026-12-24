package com.simplerender.asset.polygon;

/** The line between two vertices of a {@link PolygonMesh}; {@code a} is the smaller number. */
public record Edge(int a, int b) {
    public static Edge between(int a, int b) {
        return a < b ? new Edge(a, b) : new Edge(b, a);
    }
}
