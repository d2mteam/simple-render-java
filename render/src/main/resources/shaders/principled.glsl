// Disney's principled BRDF (Burley, "Physically Based Shading at Disney", 2012): how much of the light from
// one direction a surface sends to the viewer. From the inside out it has a diffuse base or bare metal with
// its highlight, then sheen, then a clearcoat.
//
// Sheen and clearcoat are those of glTF and Blender 4, not the paper's: that sheen reflects at most 8 % of a
// sky, too little to see on velvet, and that clearcoat has a quarter of the strength of real lacquer.

#include "surface.glsl"

const float PI = 3.14159265;
const float MIN_ROUGHNESS = 0.045;    // a perfect mirror would make a highlight of zero size
const float MIN_SHEEN_ROUGHNESS = 0.1;
const float COAT_F0 = 0.04;           // lacquer with an index of refraction of 1.5

/**
 * A surface as one viewer sees it. Most directions are given in its frame: x and y run along the surface and z
 * is the cosine of the angle to the normal.
 */
struct Shading {
    vec3 toViewer;        // world space
    mat3 frame;           // from there to world space: tangent, bitangent and normal
    vec3 view;            // towards the viewer, in the frame
    float roughness;
    vec2 alpha;           // GGX roughness along the tangent and the bitangent
    vec3 f0;              // reflectance seen from straight above
    float f90;            // reflectance at grazing angles
    vec3 diffuseColor;    // base colour of a non-metal
    float subsurface;
    float anisotropic;
    vec3 sheen;
    float sheenRoughness;
    float clearcoat;
    float coatRoughness;
    vec3 coatNormal;      // world space; the clearcoat is smooth: the normal map does not bend it
    float coatNoV;
    float belowCoat;      // how much light the clearcoat lets through
    float belowSheen;     // the same for the sheen
};

float pow5(float x) {
    float x2 = x * x;
    return x2 * x2 * x;
}

/** Schlick's Fresnel: every surface reflects more at grazing angles. */
vec3 fresnel(vec3 f0, float f90, float cosine) {
    return f0 + (f90 - f0) * pow5(1.0 - cosine);
}

/** How much of the light from all around the sheen reflects: a curve fitted to the integral of sheenBrdf. */
float sheenAlbedo(float NoV, float roughness) {
    float slope = -0.641 - (0.768 + 0.115 / roughness) / roughness;
    return min(exp(slope * NoV - 0.8 + 0.306 / roughness), 1.0);
}

/** Tangent, bitangent and normal at right angles; any tangent will do if the given one is no use. */
mat3 frameOf(vec3 normal, vec3 tangent) {
    vec3 along = tangent - normal * dot(normal, tangent);
    if (dot(along, along) < 1e-12) {
        along = cross(normal, abs(normal.y) < 0.9 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0));
    }
    along = normalize(along);
    return mat3(along, cross(normal, along), normal);
}

/** @param toViewer world space, unit length */
Shading prepareShading(Surface s, vec3 toViewer) {
    Shading m;
    m.toViewer = toViewer;
    m.frame = frameOf(s.normal, s.tangent);
    m.view = toViewer * m.frame;
    m.view.z = max(m.view.z, 1e-3);
    m.roughness = max(s.roughness, MIN_ROUGHNESS);
    float aspect = sqrt(1.0 - 0.9 * s.anisotropic);
    m.alpha = min(m.roughness * m.roughness * vec2(1.0 / aspect, aspect), 1.0);

    float luminance = dot(s.baseColor, vec3(0.3, 0.6, 0.1));
    vec3 hue = luminance > 0.0 ? s.baseColor / luminance : vec3(1.0);
    float bending = (s.ior - 1.0) / (s.ior + 1.0);
    vec3 nonMetal = min(2.0 * bending * bending * s.specular * mix(vec3(1.0), hue, s.specularTint), 1.0);
    m.f0 = mix(nonMetal, s.baseColor, s.metallic);
    // Specular 0 switches reflections off completely, and so does an index of refraction of 1.
    m.f90 = mix(min(4.0 * s.specular, 1.0) * min(50.0 * bending * bending, 1.0), 1.0, s.metallic);
    m.diffuseColor = s.baseColor * (1.0 - s.metallic) * (1.0 - s.transmission); // the rest goes through
    m.subsurface = s.subsurface;
    m.anisotropic = s.anisotropic;

    m.sheen = s.sheen;
    m.sheenRoughness = max(s.sheenRoughness, MIN_SHEEN_ROUGHNESS);
    m.belowSheen = 1.0 - max(max(s.sheen.r, s.sheen.g), s.sheen.b) * sheenAlbedo(m.view.z, m.sheenRoughness);

    m.clearcoat = s.clearcoat;
    m.coatRoughness = max(s.clearcoatRoughness, MIN_ROUGHNESS);
    m.coatNormal = s.faceNormal;
    m.coatNoV = max(dot(s.faceNormal, toViewer), 1e-3);
    m.belowCoat = 1.0 - s.clearcoat * fresnel(vec3(COAT_F0), 1.0, m.coatNoV).r;
    return m;
}

/**
 * GGX (the paper's GTR2) with height-correlated Smith visibility: how many of the tiny facets of a surface
 * mirror l to v and are not hidden behind others.
 */
float ggx(vec3 v, vec3 l, vec2 alpha) {
    vec3 h = normalize(v + l);
    vec3 facet = vec3(h.xy / alpha, h.z);
    float k = dot(facet, facet);
    float distribution = 1.0 / (PI * alpha.x * alpha.y * k * k);
    float visibility = 0.5 / max(l.z * length(vec3(alpha * v.xy, v.z)) + v.z * length(vec3(alpha * l.xy, l.z)), 1e-5);
    return distribution * visibility;
}

/**
 * The diffuse base with the sheen on it. A smooth surface gets darker towards its edges; a rough one gets
 * brighter, because it throws light back to where it came from.
 */
vec3 diffuseBrdf(Shading m, vec3 l) {
    vec3 h = normalize(m.view + l);
    float NoL = max(l.z, 0.0);
    float NoV = m.view.z;
    float LoH = clamp(dot(l, h), 0.0, 1.0);
    float edgeL = pow5(1.0 - NoL);
    float edgeV = pow5(1.0 - NoV);
    float retro = LoH * LoH * m.roughness;
    float hard = mix(1.0, 0.5 + 2.0 * retro, edgeL) * mix(1.0, 0.5 + 2.0 * retro, edgeV);
    // Light that wandered around under the surface (Hanrahan-Krueger) looks flatter.
    float flattened = mix(1.0, retro, edgeL) * mix(1.0, retro, edgeV);
    float soft = 1.25 * (flattened * (1.0 / max(NoL + NoV, 0.1) - 0.5) + 0.5);
    vec3 result = m.belowSheen * m.diffuseColor * mix(hard, soft, m.subsurface) / PI;

    if (m.belowSheen < 1.0) {
        // Fibres that stand up from the cloth catch light from the side (Estevez and Kulla, 2017).
        float power = 1.0 / (m.sheenRoughness * m.sheenRoughness);
        float fibres = (2.0 + power) * pow(dot(h.xy, h.xy), 0.5 * power) / (2.0 * PI);
        result += m.sheen * fibres / (4.0 * max(NoL + NoV - NoL * NoV, 0.05));
    }
    return result * m.belowCoat;
}

/**
 * The highlight of the base.
 *
 * @param spread makes it wider (and as much weaker) for a large lamp; 0 for a point of light
 */
vec3 specularBrdf(Shading m, vec3 l, float spread) {
    if (l.z <= 0.0) {
        return vec3(0.0);
    }
    vec2 alpha = min(m.alpha + spread, 1.0);
    float energy = m.alpha.x * m.alpha.y / (alpha.x * alpha.y);
    float LoH = clamp(dot(l, normalize(m.view + l)), 0.0, 1.0);
    return m.belowCoat * m.belowSheen * energy * ggx(m.view, l, alpha) * fresnel(m.f0, m.f90, LoH);
}

/** The highlight of the clearcoat: GGX again, but the same in all directions. {@code l} is in world space. */
float coatBrdf(Shading m, vec3 l, float spread) {
    float NoL = dot(m.coatNormal, l);
    if (NoL <= 0.0) {
        return 0.0;
    }
    vec3 h = normalize(m.toViewer + l);
    float NoH = dot(m.coatNormal, h);
    float own = m.coatRoughness * m.coatRoughness;
    float alpha = min(own + spread, 1.0);
    float energy = own * own / (alpha * alpha);
    float k = (1.0 - NoH * NoH) / (alpha * alpha) + NoH * NoH;
    float distribution = 1.0 / (PI * alpha * alpha * k * k);
    float visibility = 0.5 / max(mix(2.0 * NoL * m.coatNoV, NoL + m.coatNoV, alpha), 1e-5); // Hammon's short form
    return m.clearcoat * energy * distribution * visibility
            * fresnel(vec3(COAT_F0), 1.0, clamp(dot(l, h), 0.0, 1.0)).r;
}

/** World direction in which a mirror with this frame shows the viewer something. */
vec3 mirrored(mat3 frame, vec3 view) {
    return frame * vec3(-view.xy, view.z);
}
