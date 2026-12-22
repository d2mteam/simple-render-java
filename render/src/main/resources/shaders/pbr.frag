#version 330 core
// Physically based shading: direct light from the lights of the scene plus light from the environment.
#include "material.glsl"
#include "lighting.glsl"
#include "environment.glsl"

out vec4 fragColor; // linear HDR, premultiplied alpha; tone mapping happens in the post-process pass

/** Occlusion of the specular light is weaker than that of the diffuse light (Lagarde). */
float specularOcclusion(float NoV, float occlusion, float roughness) {
    return clamp(pow(NoV + occlusion, exp2(-16.0 * roughness - 1.0)) - 1.0 + occlusion, 0.0, 1.0);
}

void main() {
    Surface s = readSurface();
    float roughness = max(s.roughness, MIN_ROUGHNESS);
    Shading m;
    m.normal = s.normal;
    m.view = normalize(uCameraPosition - s.position);
    m.NoV = max(dot(m.normal, m.view), 1e-3);
    m.alpha = roughness * roughness;
    m.f0 = mix(vec3(0.04), s.baseColor, s.metallic);
    m.diffuseColor = s.baseColor * (1.0 - s.metallic);

    vec3 diffuse = vec3(0.0);
    vec3 specular = vec3(0.0);
    addLights(diffuse, specular, m, s.position, s.faceNormal);

    // The environment: the surface reflects less of it where it is rough, and the dominant direction
    // of the reflection leans towards the normal.
    vec3 reflected = reflect(-m.view, m.normal);
    reflected = normalize(mix(m.normal, reflected, (1.0 - m.alpha) * (sqrt(1.0 - m.alpha) + m.alpha)));
    vec3 reflectance = environmentBrdf(m.f0, roughness, m.NoV);
    diffuse += m.diffuseColor * (1.0 - reflectance) * environmentDiffuse(m.normal) * s.occlusion;
    specular += reflectance * environmentSpecular(reflected, roughness)
            * specularOcclusion(m.NoV, s.occlusion, roughness);

    // Glass keeps its highlights and reflections whatever its opacity.
    fragColor = vec4((diffuse + s.emission) * s.opacity + specular, s.opacity);
}
