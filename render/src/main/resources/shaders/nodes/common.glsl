// Helpers every node material needs. The generated code (see NodeShaderGenerator) calls them.
#include "surface.glsl"

uniform vec3 uNodeCameraPosition;
uniform int uAlphaMode; // 0 = OPAQUE, 1 = MASK, 2 = BLEND
uniform float uAlphaCutoff;

vec3 gRawNormal; // the interpolated normal of the mesh
float gSide;     // -1 where that normal points away from the viewer
vec3 gNormal;    // the shading normal: gRawNormal on the side we see

/** The true normal of the triangle tells which side we look at, whatever the winding is (as material.glsl). */
void initGeometry() {
    gRawNormal = normalize(vNormal);
    vec3 towardsViewer = cross(dFdx(vWorldPosition), dFdy(vWorldPosition));
    gSide = dot(gRawNormal, towardsViewer) < 0.0 ? -1.0 : 1.0;
    gNormal = gRawNormal * gSide;
}

/** The surface of an unlinked shader input: black and matt. */
Surface blackSurface() {
    Surface s;
    s.position = vWorldPosition;
    s.normal = gNormal;
    s.faceNormal = gNormal;
    s.baseColor = vec3(0.0);
    s.opacity = 1.0;
    s.metallic = 0.0;
    s.roughness = 1.0;
    s.specular = 0.5;
    s.specularTint = 0.0;
    s.subsurface = 0.0;
    s.anisotropic = 0.0;
    s.tangent = vTangent;
    s.sheen = vec3(0.0);
    s.sheenRoughness = 0.5;
    s.clearcoat = 0.0;
    s.clearcoatRoughness = 0.03;
    s.transmission = 0.0;
    s.ior = 1.5;
    s.occlusion = 1.0;
    s.emission = vec3(0.0);
    return s;
}

Surface mixSurface(Surface a, Surface b, float t) {
    Surface s = a;
    vec3 normal = mix(a.normal, b.normal, t);
    s.normal = dot(normal, normal) > 1e-8 ? normalize(normal) : a.normal;
    s.baseColor = mix(a.baseColor, b.baseColor, t);
    s.opacity = mix(a.opacity, b.opacity, t);
    s.metallic = mix(a.metallic, b.metallic, t);
    s.roughness = mix(a.roughness, b.roughness, t);
    s.specular = mix(a.specular, b.specular, t);
    s.specularTint = mix(a.specularTint, b.specularTint, t);
    s.subsurface = mix(a.subsurface, b.subsurface, t);
    s.anisotropic = mix(a.anisotropic, b.anisotropic, t);
    s.tangent = mix(a.tangent, b.tangent, t);
    s.sheen = mix(a.sheen, b.sheen, t);
    s.sheenRoughness = mix(a.sheenRoughness, b.sheenRoughness, t);
    s.clearcoat = mix(a.clearcoat, b.clearcoat, t);
    s.clearcoatRoughness = mix(a.clearcoatRoughness, b.clearcoatRoughness, t);
    s.transmission = mix(a.transmission, b.transmission, t);
    s.ior = mix(a.ior, b.ior, t);
    s.occlusion = mix(a.occlusion, b.occlusion, t);
    s.emission = mix(a.emission, b.emission, t);
    return s;
}

/** A unit vector; the surface normal where there is no direction. */
vec3 nodeNormalize(vec3 v) {
    return dot(v, v) > 1e-12 ? normalize(v) : gNormal;
}

float nodeLuminance(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

// Maths that gives 0 instead of an undefined result.
float nodeDivide(float a, float b) {
    return b == 0.0 ? 0.0 : a / b;
}

vec3 nodeDivide(vec3 a, vec3 b) {
    return vec3(nodeDivide(a.x, b.x), nodeDivide(a.y, b.y), nodeDivide(a.z, b.z));
}

float nodePower(float a, float b) {
    float result = a >= 0.0 ? pow(a, b) : fract(b) == 0.0 ? pow(-a, b) * (mod(b, 2.0) == 0.0 ? 1.0 : -1.0) : 0.0;
    return (isnan(result) || isinf(result)) ? 0.0 : result;
}

float nodeLog(float a, float base) {
    return (a > 0.0 && base > 0.0 && base != 1.0) ? log(a) / log(base) : 0.0;
}

float nodeSqrt(float a) {
    return a >= 0.0 ? sqrt(a) : 0.0;
}

float nodeModulo(float a, float b) {
    return b == 0.0 ? 0.0 : a - b * trunc(a / b);
}

float nodeTangent(float a) {
    float result = tan(a);
    return (isnan(result) || isinf(result)) ? 0.0 : result;
}

/** Dielectric Fresnel reflectance, as in Blender: cosine is |N.V|, ior the index of refraction. */
float nodeFresnel(float cosine, float ior) {
    float c = clamp(cosine, 0.0, 1.0);
    float g = ior * ior - 1.0 + c * c;
    if (g <= 0.0) {
        return 1.0;
    }
    g = sqrt(g);
    float a = (g - c) / (g + c);
    float b = (c * (g + c) - 1.0) / (c * (g - c) + 1.0);
    return clamp(0.5 * a * a * (1.0 + b * b), 0.0, 1.0);
}

vec3 nodeViewDirection() {
    return normalize(uNodeCameraPosition - vWorldPosition);
}

float nodeLayerFacing(vec3 normal, float blend) {
    float facing = abs(dot(normalize(normal), nodeViewDirection()));
    float b = clamp(blend, 0.0, 0.99999);
    b = b < 0.5 ? 2.0 * b : 0.5 / (1.0 - b);
    return 1.0 - pow(facing, b);
}

float nodeLayerFresnel(vec3 normal, float blend) {
    float eta = max(1.0 - blend, 0.00001);
    return nodeFresnel(abs(dot(normalize(normal), nodeViewDirection())), 1.0 / eta);
}

/** Rotation by Euler angles in degrees: Rz * Ry * Rx, as object rotations. */
mat3 nodeRotation(vec3 degrees) {
    vec3 a = radians(degrees);
    vec3 c = cos(a);
    vec3 s = sin(a);
    mat3 rx = mat3(1.0, 0.0, 0.0, 0.0, c.x, s.x, 0.0, -s.x, c.x);
    mat3 ry = mat3(c.y, 0.0, -s.y, 0.0, 1.0, 0.0, s.y, 0.0, c.y);
    mat3 rz = mat3(c.z, s.z, 0.0, -s.z, c.z, 0.0, 0.0, 0.0, 1.0);
    return rz * ry * rx;
}

/** type: 0 = Point, 1 = Texture, 2 = Vector, 3 = Normal. */
vec3 nodeMapping(int type, vec3 v, vec3 location, vec3 rotation, vec3 scale) {
    mat3 r = nodeRotation(rotation);
    if (type == 0) {
        return r * (v * scale) + location;
    }
    if (type == 1) {
        return nodeDivide(transpose(r) * (v - location), scale);
    }
    if (type == 2) {
        return r * (v * scale);
    }
    vec3 n = r * nodeDivide(v, scale);
    return dot(n, n) > 0.0 ? normalize(n) : n;
}

/**
 * A tangent-space normal map colour as a world-space normal, the same as normalFromMap() of material.glsl with
 * an identity UV transform. The tangents of the mesh belong to UV set 0; for set 1 they come from the
 * neighbouring pixels.
 */
vec3 nodeNormalMap(vec3 color, float strength, int uvSet) {
    vec3 right = normalize(vTangent);
    vec3 top = normalize(vBitangent);
    if (uvSet == 1) {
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
    vec3 bend = color * 2.0 - 1.0;
    return normalize(right * (bend.x * strength) + top * (bend.y * strength) + gRawNormal * max(bend.z, 0.001))
            * gSide;
}

/** Tilts the normal by how fast the height changes over the screen (Mikkelsen's surface gradient). */
vec3 nodeBump(float height, float strength, float distance, bool invert, vec3 normal) {
    normal = normalize(normal);
    float h = height * distance * (invert ? -1.0 : 1.0);
    vec3 dpdx = dFdx(vWorldPosition);
    vec3 dpdy = dFdy(vWorldPosition);
    vec3 r1 = cross(dpdy, normal);
    vec3 r2 = cross(normal, dpdx);
    float det = dot(dpdx, r1);
    if (det == 0.0) {
        return normal;
    }
    vec3 gradient = sign(det) * (dFdx(h) * r1 + dFdy(h) * r2);
    vec3 bumped = normalize(abs(det) * normal - gradient);
    return normalize(mix(normal, bumped, strength));
}
