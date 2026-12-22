// Direct light: GGX specular with height-correlated Smith visibility and Schlick Fresnel, Lambert
// diffuse. The Java side is LightUniforms.

const float PI = 3.14159265;
const int MAX_LIGHTS = 16;
const int SUN = 0;
const int POINT = 1;
const int SPOT = 2;
const int AREA = 3;
const float MIN_ROUGHNESS = 0.045; // a perfect mirror would make a highlight of zero size

struct Light {
    int type;
    vec3 color;      // intensity * pi, for AREA also divided by the area: see LightUniforms
    vec3 position;
    vec3 direction;  // the way it shines
    float range;
    float cosOuterAngle;
    float cosInnerAngle;
    int shadowLayer; // -1 = no shadow
    float shadowSoftness;
    vec3 axisX;      // AREA: from the middle to the edge, along the lamp's X and Z
    vec3 axisZ;
};

uniform int uLightCount;
uniform Light uLights[MAX_LIGHTS];
uniform vec3 uCameraPosition;

#include "shadow.glsl"

/** What a light does to a surface and how the surface is seen. */
struct Shading {
    vec3 normal;
    vec3 view;           // towards the viewer
    float NoV;
    float alpha;         // GGX roughness: perceptual roughness squared
    vec3 f0;             // reflectance looking straight at the surface
    vec3 diffuseColor;   // base colour of a non-metal
};

float distributionGgx(float NoH, float alpha) {
    float a2 = alpha * alpha;
    float d = NoH * NoH * (a2 - 1.0) + 1.0;
    return a2 / (PI * d * d);
}

float visibilitySmith(float NoV, float NoL, float alpha) {
    float a2 = alpha * alpha;
    float v = NoL * sqrt(NoV * NoV * (1.0 - a2) + a2);
    float l = NoV * sqrt(NoL * NoL * (1.0 - a2) + a2);
    return 0.5 / max(v + l, 1e-5);
}

vec3 fresnelSchlick(vec3 f0, float VoH) {
    return f0 + (1.0 - f0) * pow(1.0 - VoH, 5.0);
}

/**
 * Adds the light that arrives from direction {@code l} (unit length) to the diffuse and specular sums.
 *
 * @param irradiance the light on a surface facing the light, times the cosine of the angle to {@code l}
 * @param alpha      roughness to use for the highlight: wider than the surface's own for a large lamp
 * @param energy     1, or less if {@code alpha} was widened
 */
void addLight(inout vec3 diffuse, inout vec3 specular, Shading m, vec3 l, vec3 irradiance, float alpha, float energy) {
    float NoL = dot(m.normal, l);
    vec3 h = normalize(m.view + l);
    float VoH = clamp(dot(m.view, h), 0.0, 1.0);
    vec3 fresnel = fresnelSchlick(m.f0, VoH);
    diffuse += m.diffuseColor * (1.0 - fresnel) / PI * irradiance;
    if (NoL > 0.0) {
        float NoH = clamp(dot(m.normal, h), 0.0, 1.0);
        specular += distributionGgx(NoH, alpha) * visibilitySmith(m.NoV, NoL, alpha) * energy * fresnel * irradiance;
    }
}

/** 1 up close, fading smoothly to 0 at the range of the light. */
float rangeWindow(float distance, float range) {
    float x = distance / max(range, 1e-3);
    float w = clamp(1.0 - x * x * x * x, 0.0, 1.0);
    return w * w;
}

/** ∫ cos(angle to n) dω over a rectangle (Lambert's formula): the part above the horizon of n only. */
float polygonCosine(vec3 v0, vec3 v1, vec3 v2, vec3 v3, vec3 n) {
    vec3 corner[4] = vec3[4](v0, v1, v2, v3);
    vec3 clipped[5];
    int count = 0;
    for (int i = 0; i < 4; i++) {
        vec3 current = corner[i];
        vec3 next = corner[(i + 1) % 4];
        float dc = dot(current, n);
        float dn = dot(next, n);
        if (dc >= 0.0) {
            clipped[count++] = current;
        }
        if ((dc >= 0.0) != (dn >= 0.0)) {
            clipped[count++] = current + (next - current) * (dc / (dc - dn));
        }
    }
    float sum = 0.0;
    for (int i = 0; i < count; i++) {
        vec3 a = normalize(clipped[i]);
        vec3 b = normalize(clipped[(i + 1) % count]);
        vec3 side = cross(a, b);
        float len = length(side);
        if (len > 1e-6) {
            sum += acos(clamp(dot(a, b), -1.0, 1.0)) * dot(side / len, n);
        }
    }
    return abs(sum) * 0.5;
}

/**
 * A lamp is a rectangle that shines on one side. Diffuse light is the exact integral over it. For the
 * highlight, the point of the lamp that the surface mirrors best stands for all of it.
 */
void addAreaLight(inout vec3 diffuse, inout vec3 specular, Shading m, Light light, vec3 position, float shadowFactor) {
    vec3 toSurface = position - light.position;
    float distance = length(toSurface);
    if (dot(toSurface, light.direction) <= 0.0 || distance >= light.range) {
        return;
    }
    vec3 c = light.position - position;
    float cosine = polygonCosine(c - light.axisX - light.axisZ, c + light.axisX - light.axisZ,
            c + light.axisX + light.axisZ, c - light.axisX + light.axisZ, m.normal);
    vec3 irradiance = light.color * cosine * rangeWindow(distance, light.range) * shadowFactor;

    vec3 mirrored = reflect(-m.view, m.normal);
    float along = dot(mirrored, light.direction);
    float t = along < -1e-4 ? dot(c, light.direction) / along : distance;
    vec3 onPlane = position + mirrored * t - light.position;
    float halfX = length(light.axisX);
    float halfZ = length(light.axisZ);
    vec3 axisX = light.axisX / halfX;
    vec3 axisZ = light.axisZ / halfZ;
    vec3 nearest = light.position + axisX * clamp(dot(onPlane, axisX), -halfX, halfX)
            + axisZ * clamp(dot(onPlane, axisZ), -halfZ, halfZ);
    vec3 l = nearest - position;
    float lampDistance = length(l);
    float alpha = clamp(m.alpha + 0.25 * (halfX + halfZ) / max(lampDistance, 1e-3), 0.0, 1.0);
    addLight(diffuse, specular, m, l / lampDistance, irradiance, alpha, pow(m.alpha / alpha, 2.0));
}

/** Adds all lights that shine on a point. {@code faceNormal} is the real normal of the triangle. */
void addLights(inout vec3 diffuse, inout vec3 specular, Shading m, vec3 position, vec3 faceNormal) {
    for (int i = 0; i < uLightCount; i++) {
        Light light = uLights[i];
        vec3 l;
        float attenuation = 1.0;
        if (light.type == SUN) {
            l = -light.direction;
        } else {
            vec3 toLight = light.position - position;
            float distance = length(toLight);
            l = toLight / max(distance, 1e-4);
            attenuation = rangeWindow(distance, light.range) / max(distance * distance, 1e-2);
            if (light.type == SPOT) {
                float t = clamp((dot(-l, light.direction) - light.cosOuterAngle)
                        / (light.cosInnerAngle - light.cosOuterAngle), 0.0, 1.0);
                attenuation *= t * t;
            }
        }
        if (light.type == AREA) {
            // It needs to know whether the light is hidden before it can find out how much it shines.
            float visible = 1.0;
            if (light.shadowLayer >= 0 && dot(position - light.position, light.direction) > 0.0) {
                visible = shadowVisibility(light, position, faceNormal, l);
            }
            addAreaLight(diffuse, specular, m, light, position, visible);
            continue;
        }
        if (attenuation <= 0.0 || dot(m.normal, l) <= 0.0) {
            continue;
        }
        float visible = shadowVisibility(light, position, faceNormal, l);
        addLight(diffuse, specular, m, l, light.color * (attenuation * dot(m.normal, l) * visible), m.alpha, 1.0);
    }
}
