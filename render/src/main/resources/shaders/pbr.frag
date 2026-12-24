#version 330 core
// Physically based shading: direct light from the lights of the scene plus light from the environment.
#include "material.glsl"
#include "lighting.glsl"
#include "environment.glsl"
#ifdef TRANSMISSION
#include "transmission.glsl"
#endif

uniform bool uShowNormals; // for the view mode NORMALS: which way the surface faces, instead of its light

out vec4 fragColor; // linear HDR, premultiplied alpha; tone mapping happens in the post-process pass

void main() {
    Surface s = readSurface();
    if (uShowNormals) {
        fragColor = vec4(s.normal * 0.5 + 0.5, 1.0);
        return;
    }
    Shading m = prepareShading(s, normalize(uCameraPosition - s.position));
    vec3 diffuse = vec3(0.0);
    vec3 specular = vec3(0.0);
    addLights(diffuse, specular, m, s.position, s.faceNormal);
    float mirror = addEnvironment(diffuse, specular, m, s.occlusion);
#ifdef TRANSMISSION
    diffuse += transmitted(s, m); // in place of the part of the diffuse light that goes through
#endif

    // Glass keeps its highlights and reflections whatever its opacity; light it reflects does not pass through.
    float opacity = 1.0 - (1.0 - s.opacity) * (1.0 - mirror);
    fragColor = vec4((diffuse + m.belowCoat * s.emission) * s.opacity + specular, opacity);
}
