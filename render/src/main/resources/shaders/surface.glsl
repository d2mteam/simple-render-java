// What every material shader works with: the varyings of mesh.vert and the Surface it returns from
// readSurface(). Shared by material.glsl and the shaders generated from node graphs.

in vec3 vWorldPosition;
in vec3 vObjectPosition;
in vec3 vNormal;
in vec3 vTangent;   // towards the right side of the image (growing U of UV set 0)
in vec3 vBitangent; // towards the top of the image (shrinking V)
in vec2 vUv0;
in vec2 vUv1;

/** The material at one point, with all textures applied. Colours are linear; MaterialData explains the values. */
struct Surface {
    vec3 position;   // world space
    vec3 normal;     // world space, unit length, bent by the normal map, on the side of the triangle we see
    vec3 faceNormal; // the same without the normal map
    vec3 tangent;    // world space: the way the highlights are long; its length does not matter
    vec3 baseColor;
    float opacity;
    float metallic;
    float roughness;
    float specular;
    float specularTint;
    float subsurface;
    float anisotropic;
    vec3 sheen;      // colour * strength
    float sheenRoughness;
    float clearcoat;
    float clearcoatRoughness;
    float transmission;
    float ior;
    float occlusion; // 1 = open, 0 = fully occluded
    vec3 emission;
};

/** The direction this many degrees counter-clockwise from the right side of the image, along the surface. */
vec3 tangentAt(float degrees) {
    float angle = radians(degrees);
    return vTangent * cos(angle) + vBitangent * sin(angle);
}
