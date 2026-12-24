package com.simplerender.trace;

import com.simplerender.math.Vector3f;

/**
 * A place on a mesh that a ray has hit: what a fragment shader gets from {@code mesh.vert}.
 *
 * @param position       world space
 * @param objectPosition the same place in the space of the mesh
 * @param meshNormal     world space, interpolated between the vertices, unit length; it may point away from the viewer
 * @param tangent        world space, towards the right side of the image (growing U of UV set 0); any length
 * @param bitangent      world space, towards the top of the image (shrinking V); any length
 * @param side           1, or -1 where {@code meshNormal} points away from the viewer. The true normal of the
 *                       triangle decides that, as in {@code initGeometry()} of {@code nodes/common.glsl}
 * @param toViewer       unit vector to where the ray came from
 * @param right          the surface about one pixel further on, and
 * @param up             the same in another direction: what the neighbouring pixels are for {@code dFdx} and
 *                       {@code dFdy}. {@code null} unless {@link SurfaceReader#needsNeighbours}
 */
public record SurfacePoint(
        Vector3f position,
        Vector3f objectPosition,
        Vector3f meshNormal,
        Vector3f tangent,
        Vector3f bitangent,
        float side,
        float u0,
        float v0,
        float u1,
        float v1,
        Vector3f toViewer,
        SurfacePoint right,
        SurfacePoint up) {

    /** The normal of the mesh on the side that is seen. */
    public Vector3f faceNormal() {
        return side < 0.0f ? meshNormal.scale(-1.0f) : meshNormal;
    }
}
