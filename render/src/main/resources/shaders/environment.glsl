// Light from the environment (see EnvironmentPass): diffuse from a small map of the average light
// per direction, specular from a map that is blurrier on each mipmap level.

#include "principled.glsl"

uniform samplerCube uIrradianceMap;
uniform samplerCube uSpecularMap;
uniform float uEnvironmentIntensity;
uniform float uSpecularLevels; // number of mipmap levels - 1

/** Light that a diffuse surface facing {@code normal} receives, divided by pi. */
vec3 environmentDiffuse(vec3 normal) {
    return texture(uIrradianceMap, normal).rgb * uEnvironmentIntensity;
}

/** What a surface with this roughness shows of the environment in the direction {@code reflected}. */
vec3 environmentSpecular(vec3 reflected, float roughness) {
    return textureLod(uSpecularMap, reflected, roughness * uSpecularLevels).rgb * uEnvironmentIntensity;
}

/**
 * How much of the environment's specular light a surface reflects, from a curve fitted to the full
 * calculation (Karis). Replaces a lookup table.
 */
vec3 environmentBrdf(vec3 f0, float f90, float roughness, float NoV) {
    const vec4 c0 = vec4(-1.0, -0.0275, -0.572, 0.022);
    const vec4 c1 = vec4(1.0, 0.0425, 1.04, -0.04);
    vec4 r = roughness * c0 + c1;
    float a004 = min(r.x * r.x, exp2(-9.28 * NoV)) * r.x + r.y;
    vec2 scaleAndBias = vec2(-1.04, 1.04) * a004 + r.zw;
    return f0 * scaleAndBias.x + f90 * scaleAndBias.y;
}

/** Occlusion of the specular light is weaker than that of the diffuse light (Lagarde). */
float specularOcclusion(float NoV, float occlusion, float roughness) {
    return clamp(pow(NoV + occlusion, exp2(-16.0 * roughness - 1.0)) - 1.0 + occlusion, 0.0, 1.0);
}

/** Adds the light that comes from all around the surface. Returns the part of it, 0 to 1, that is mirrored. */
float addEnvironment(inout vec3 diffuse, inout vec3 specular, Shading m, float occlusion) {
    float NoV = m.view.z;
    vec3 reflectance = environmentBrdf(m.f0, m.f90, m.roughness, NoV);
    float below = m.belowCoat * m.belowSheen;
    vec3 mirror = below * reflectance;
    diffuse += below * m.diffuseColor * (1.0 - reflectance) * environmentDiffuse(m.frame[2]) * occlusion;

    // Long highlights smear the reflection along the tangent, which looks as if the surface leaned towards
    // the viewer in that direction (McAuley). A rough surface mostly reflects what is close to its normal.
    vec3 leaning = normalize(vec3(m.view.x, 0.0, NoV));
    vec3 normal = normalize(mix(vec3(0.0, 0.0, 1.0), leaning, m.anisotropic * min(5.0 * m.roughness, 1.0)));
    float alpha = m.roughness * m.roughness;
    vec3 reflected = mix(vec3(0.0, 0.0, 1.0), reflect(-m.view, normal), (1.0 - alpha) * (sqrt(1.0 - alpha) + alpha));
    specular += mirror * environmentSpecular(m.frame * normalize(reflected), m.roughness)
            * specularOcclusion(NoV, occlusion, m.roughness);

    if (m.belowSheen < 1.0) {
        diffuse += m.belowCoat * m.sheen * sheenAlbedo(NoV, m.sheenRoughness)
                * environmentSpecular(mirrored(m.frame, m.view), m.sheenRoughness) * occlusion;
    }
    if (m.clearcoat > 0.0) {
        vec3 coat = m.clearcoat * environmentBrdf(vec3(COAT_F0), 1.0, m.coatRoughness, m.coatNoV);
        mirror += coat;
        specular += coat * environmentSpecular(reflect(-m.toViewer, m.coatNormal), m.coatRoughness)
                * specularOcclusion(m.coatNoV, occlusion, m.coatRoughness);
    }
    return min(max(max(mirror.r, mirror.g), mirror.b), 1.0);
}
