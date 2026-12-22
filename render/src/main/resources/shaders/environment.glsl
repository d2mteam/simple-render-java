// Light from the environment (see EnvironmentPass): diffuse from a small map of the average light
// per direction, specular from a map that is blurrier on each mipmap level.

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
vec3 environmentBrdf(vec3 f0, float roughness, float NoV) {
    const vec4 c0 = vec4(-1.0, -0.0275, -0.572, 0.022);
    const vec4 c1 = vec4(1.0, 0.0425, 1.04, -0.04);
    vec4 r = roughness * c0 + c1;
    float a004 = min(r.x * r.x, exp2(-9.28 * NoV)) * r.x + r.y;
    vec2 scaleAndBias = vec2(-1.04, 1.04) * a004 + r.zw;
    return f0 * scaleAndBias.x + scaleAndBias.y;
}
