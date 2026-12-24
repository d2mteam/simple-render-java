package com.simplerender.trace;

import com.simplerender.math.Vector3f;

/**
 * The material at one point, with all textures applied: the {@code Surface} of {@code surface.glsl} on the CPU.
 * {@code MaterialData} explains the values. Colours are linear.
 *
 * <p>Starts as {@code blackSurface()} of the node shaders: black, matt and opaque. Fill in what is different.
 */
public final class Surface {
    /** World space, unit length, bent by the normal map, on the side of the triangle that is seen. */
    public Vector3f normal;
    /** World space: the way the highlights are long; its length does not matter. */
    public Vector3f tangent;
    public Vector3f baseColor = Vector3f.ZERO;
    public float opacity = 1.0f;
    public float metallic;
    public float roughness = 1.0f;
    public float specular = 0.5f;
    public float specularTint;
    public float subsurface;
    public float anisotropic;
    /** Colour times strength. */
    public Vector3f sheen = Vector3f.ZERO;
    public float sheenRoughness = 0.5f;
    public float clearcoat;
    public float clearcoatRoughness = 0.03f;
    public float transmission;
    public float ior = 1.5f;
    /** Colour times strength. */
    public Vector3f emission = Vector3f.ZERO;

    public Surface(SurfacePoint point) {
        normal = point.faceNormal();
        tangent = point.tangent();
    }
}
