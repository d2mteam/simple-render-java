// Reads the material of the current fragment. Include this in a fragment shader that is used
// with mesh.vert; the uniforms are set by MaterialBinder.
//
// With SIMPLE_MATERIAL defined, the material has no subsurface, anisotropic, sheen, clearcoat and transmission.
// The compiler then leaves out everything that is only there for them, which makes the shader a lot faster.

#include "surface.glsl"

// Same order as the Java enum TextureMap.
const int MAP_BASE_COLOR = 0;
const int MAP_METALLIC = 1;
const int MAP_ROUGHNESS = 2;
const int MAP_NORMAL = 3;
const int MAP_OCCLUSION = 4;
const int MAP_EMISSIVE = 5;
const int MAP_ALPHA = 6;
const int MAP_COUNT = 7;

uniform sampler2D uMap[MAP_COUNT];
uniform int uMapUsed[MAP_COUNT];     // 0 = no texture in this slot
uniform int uMapUvSet[MAP_COUNT];    // 0 or 1
uniform vec3 uMapUvRowU[MAP_COUNT];  // u' = dot(row, vec3(uv, 1))
uniform vec3 uMapUvRowV[MAP_COUNT];
uniform vec4 uMapChannel[MAP_COUNT]; // selects the channel of single-value maps, e.g. (0, 1, 0, 0) = green

uniform vec3 uBaseColor;
uniform float uOpacity;
uniform float uMetallic;
uniform float uRoughness;
uniform float uSpecular;
uniform float uSpecularTint;
uniform float uSubsurface;
uniform float uAnisotropic;
uniform float uAnisotropicRotation; // degrees
uniform vec3 uSheen; // colour * strength
uniform float uSheenRoughness;
uniform float uClearcoat;
uniform float uClearcoatRoughness;
uniform float uTransmission;
uniform float uIor;
uniform vec3 uEmission; // colour * strength
uniform float uNormalStrength;
uniform float uOcclusionStrength;
uniform int uAlphaMode; // 0 = OPAQUE, 1 = MASK, 2 = BLEND
uniform float uAlphaCutoff;

vec2 mapUv(int map) {
    vec3 uv = vec3(uMapUvSet[map] == 1 ? vUv1 : vUv0, 1.0);
    return vec2(dot(uMapUvRowU[map], uv), dot(uMapUvRowV[map], uv));
}

/** Colour of a map, or white if the slot is empty. */
vec4 sampleMap(sampler2D image, int map) {
    return uMapUsed[map] == 1 ? texture(image, mapUv(map)) : vec4(1.0);
}

float sampleChannel(sampler2D image, int map) {
    return dot(sampleMap(image, map), uMapUsed[map] == 1 ? uMapChannel[map] : vec4(1.0, 0.0, 0.0, 0.0));
}

/** Discards the fragment if the material is cut out here; otherwise returns its opacity. */
float surfaceOpacity(float baseColorAlpha) {
    if (uAlphaMode == 0) {
        return 1.0;
    }
    float opacity = uOpacity * baseColorAlpha * sampleChannel(uMap[MAP_ALPHA], MAP_ALPHA);
    if (uAlphaMode == 1) {
        if (opacity < uAlphaCutoff) {
            discard;
        }
        return 1.0;
    }
    return opacity;
}

/** For depth-only passes (shadows): cuts out MASK materials without reading the other maps. */
void discardCutout() {
    if (uAlphaMode != 0) {
        surfaceOpacity(sampleMap(uMap[MAP_BASE_COLOR], MAP_BASE_COLOR).a);
    }
}

/**
 * The normal map's direction in world space, OpenGL convention (green = top of the image), on the
 * front side of the triangle. The tangents of the mesh belong to UV set 0 without a transform: they
 * are turned and mirrored like the map's UVs, so bumps keep their lit side when the image is rotated.
 * Only the direction of the transform counts; tiling U and V differently does not slant the bumps.
 */
vec3 normalFromMap(vec3 normal) {
    vec3 right = normalize(vTangent);
    vec3 top = normalize(vBitangent);
    if (uMapUvSet[MAP_NORMAL] == 1) {
        // The mesh has no tangents for UV set 1: find them by comparing with the neighbouring pixels.
        vec3 dx = dFdx(vWorldPosition);
        vec3 dy = dFdy(vWorldPosition);
        vec2 uvDx = dFdx(vUv1);
        vec2 uvDy = dFdy(vUv1);
        float side = uvDx.x * uvDy.y - uvDy.x * uvDx.y < 0.0 ? -1.0 : 1.0;
        vec3 alongU = (dx * uvDy.y - dy * uvDx.y) * side;
        vec3 againstV = (dx * uvDy.x - dy * uvDx.x) * side;
        if (dot(alongU, alongU) > 0.0 && dot(againstV, againstV) > 0.0) {
            right = normalize(alongU);
            top = normalize(againstV);
        }
    }
    vec3 bend = texture(uMap[MAP_NORMAL], mapUv(MAP_NORMAL)).xyz * 2.0 - 1.0;
    vec2 inImage = vec2(bend.x, -bend.y) * uNormalStrength; // V grows downwards
    vec3 rowU = uMapUvRowU[MAP_NORMAL];
    vec3 rowV = uMapUvRowV[MAP_NORMAL];
    float alongU = dot(inImage, normalize(vec2(rowU.x, rowV.x) + 1e-9)); // where the mesh's U axis is in the image
    float alongV = dot(inImage, normalize(vec2(rowU.y, rowV.y) + 1e-9));
    return normalize(right * alongU - top * alongV + normal * max(bend.z, 0.001));
}

Surface readSurface() {
    Surface s;
    vec4 base = sampleMap(uMap[MAP_BASE_COLOR], MAP_BASE_COLOR);
    s.position = vWorldPosition;
    s.baseColor = uBaseColor * base.rgb;
    s.metallic = clamp(uMetallic * sampleChannel(uMap[MAP_METALLIC], MAP_METALLIC), 0.0, 1.0);
    s.roughness = clamp(uRoughness * sampleChannel(uMap[MAP_ROUGHNESS], MAP_ROUGHNESS), 0.0, 1.0);
    s.specular = uSpecular;
    s.specularTint = uSpecularTint;
#ifdef SIMPLE_MATERIAL
    s.subsurface = 0.0;
    s.anisotropic = 0.0;
    s.sheen = vec3(0.0);
    s.clearcoat = 0.0;
    s.transmission = 0.0;
#else
    s.subsurface = uSubsurface;
    s.anisotropic = uAnisotropic;
    s.sheen = uSheen;
    s.clearcoat = uClearcoat;
    s.transmission = uTransmission;
#endif
    s.tangent = tangentAt(uAnisotropicRotation);
    s.sheenRoughness = uSheenRoughness;
    s.clearcoatRoughness = uClearcoatRoughness;
    s.ior = uIor;
    s.occlusion = mix(1.0, sampleChannel(uMap[MAP_OCCLUSION], MAP_OCCLUSION), uOcclusionStrength);
    s.emission = uEmission * sampleMap(uMap[MAP_EMISSIVE], MAP_EMISSIVE).rgb;

    // The true normal of the triangle, on the side we are looking at. Comparing with it turns
    // the normals to our side on back faces, whatever the winding of the triangles is.
    vec3 normal = normalize(vNormal);
    vec3 towardsViewer = cross(dFdx(vWorldPosition), dFdy(vWorldPosition));
    float side = dot(normal, towardsViewer) < 0.0 ? -1.0 : 1.0;
    s.faceNormal = normal * side;
    // Seen from behind, a bump is a dent: the whole bent normal turns around, as glTF asks.
    s.normal = uMapUsed[MAP_NORMAL] == 1 ? normalFromMap(normal) * side : s.faceNormal;

    // Last: after a discard, the neighbouring pixels could no longer pick the right mipmap level.
    s.opacity = surfaceOpacity(base.a);
    return s;
}
