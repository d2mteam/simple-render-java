package com.simplerender.animation;

/**
 * The skeleton that bends a mesh. The arrays must not be changed.
 *
 * @param joints       the nodes that are the bones, as indices in {@link Rig#nodes()}
 * @param inverseBind  for each joint the matrix that takes a vertex from the mesh into the joint's space
 * @param vertexJoints which joints move each vertex, as indices in {@code joints}; the same number for every vertex
 * @param weights      how much each of them does; they add up to 1 for each vertex
 */
public record Skin(int[] joints, float[][] inverseBind, int[] vertexJoints, float[] weights) {
}
