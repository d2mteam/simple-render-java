package com.simplerender.animation;

/**
 * A second shape of a mesh, as differences from the first: three numbers for each vertex. Any of the arrays is
 * {@code null} if the target does not change that. The arrays must not be changed.
 */
public record MorphTarget(float[] positions, float[] normals, float[] tangents) {
}
