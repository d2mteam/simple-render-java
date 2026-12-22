#version 330 core
// One mipmap level of the specular map: the environment blurred by the GGX lobe of one roughness,
// as seen from a surface that looks straight at the mirror direction. The samples are read from
// the source's mipmaps, where a single sample stands for the area it covers, so a few are enough.
#include "cubemap.glsl"

uniform samplerCube uSource; // on texture unit 1
uniform float uRoughness;
uniform int uSamples;
uniform float uSourceSize;

const float PI = 3.14159265;

out vec4 fragColor;

float radicalInverse(uint bits) {
    bits = (bits << 16u) | (bits >> 16u);
    bits = ((bits & 0x55555555u) << 1u) | ((bits & 0xAAAAAAAAu) >> 1u);
    bits = ((bits & 0x33333333u) << 2u) | ((bits & 0xCCCCCCCCu) >> 2u);
    bits = ((bits & 0x0F0F0F0Fu) << 4u) | ((bits & 0xF0F0F0F0u) >> 4u);
    bits = ((bits & 0x00FF00FFu) << 8u) | ((bits & 0xFF00FF00u) >> 8u);
    return float(bits) * 2.3283064365386963e-10;
}

void main() {
    vec3 normal = faceDirection();
    if (uRoughness == 0.0) {
        fragColor = textureLod(uSource, normal, 0.0);
        return;
    }
    float alpha = uRoughness * uRoughness;
    float alpha2 = alpha * alpha;
    vec3 helper = abs(normal.y) < 0.99 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    vec3 right = normalize(cross(helper, normal));
    vec3 up = cross(normal, right);
    float texelSolidAngle = 4.0 * PI / (6.0 * uSourceSize * uSourceSize);

    vec3 sum = vec3(0.0);
    float weight = 0.0;
    for (int i = 0; i < uSamples; i++) {
        float u = (float(i) + 0.5) / float(uSamples);
        float v = radicalInverse(uint(i));
        float cosTheta = sqrt((1.0 - u) / (1.0 + (alpha2 - 1.0) * u));
        float sinTheta = sqrt(1.0 - cosTheta * cosTheta);
        float phi = 2.0 * PI * v;
        vec3 halfway = right * (sinTheta * cos(phi)) + up * (sinTheta * sin(phi)) + normal * cosTheta;
        vec3 dir = 2.0 * cosTheta * halfway - normal;
        float cosLight = dot(normal, dir);
        if (cosLight > 0.0) {
            float d = alpha2 / (PI * pow(cosTheta * cosTheta * (alpha2 - 1.0) + 1.0, 2.0));
            float pdf = d / 4.0; // the surface looks along its normal, so the view and half vectors agree
            float sampleSolidAngle = 1.0 / (float(uSamples) * pdf + 1e-4);
            float lod = max(0.5 * log2(sampleSolidAngle / texelSolidAngle) + 1.0, 0.0);
            sum += textureLod(uSource, dir, lod).rgb * cosLight;
            weight += cosLight;
        }
    }
    fragColor = vec4(sum / max(weight, 1e-4), 1.0);
}
