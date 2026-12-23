// Light that comes straight from the lights of the scene. The Java side is LightUniforms.

#include "principled.glsl"

const int MAX_LIGHTS = 16;
const int SUN = 0;
const int POINT = 1;
const int SPOT = 2;
const int AREA = 3;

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

/** polygonCosine for a lamp seen from a point. */
float lampCosine(Light light, vec3 position, vec3 normal) {
    vec3 c = light.position - position;
    return polygonCosine(c - light.axisX - light.axisZ, c + light.axisX - light.axisZ,
            c + light.axisX + light.axisZ, c - light.axisX + light.axisZ, normal);
}

/** From a point to that part of a lamp that is nearest to what a mirror there shows in direction {@code seen}. */
vec3 toMirroredPart(Light light, vec3 position, vec3 seen) {
    vec3 c = light.position - position;
    float along = dot(seen, light.direction);
    float t = along < -1e-4 ? dot(c, light.direction) / along : length(c);
    vec3 onPlane = seen * t - c;
    float halfX = length(light.axisX);
    float halfZ = length(light.axisZ);
    vec3 axisX = light.axisX / halfX;
    vec3 axisZ = light.axisZ / halfZ;
    return c + axisX * clamp(dot(onPlane, axisX), -halfX, halfX) + axisZ * clamp(dot(onPlane, axisZ), -halfZ, halfZ);
}

/**
 * A lamp is a rectangle that shines on one side. Diffuse light is the exact integral over it. For a
 * highlight, the part of the lamp that the surface mirrors best stands for all of it.
 */
void addAreaLight(inout vec3 diffuse, inout vec3 specular, Shading m, Light light, vec3 position, float shadowFactor) {
    vec3 toLamp = light.position - position;
    float distance = length(toLamp);
    if (dot(toLamp, light.direction) >= 0.0 || distance >= light.range) {
        return;
    }
    vec3 color = light.color * (rangeWindow(distance, light.range) * shadowFactor);
    float size = 0.25 * (length(light.axisX) + length(light.axisZ));

    vec3 irradiance = color * lampCosine(light, position, m.frame[2]);
    diffuse += irradiance * diffuseBrdf(m, toLamp / distance * m.frame);
    vec3 l = toMirroredPart(light, position, mirrored(m.frame, m.view));
    specular += irradiance * specularBrdf(m, normalize(l) * m.frame, size / max(length(l), 1e-3));
    if (m.clearcoat > 0.0) {
        l = toMirroredPart(light, position, reflect(-m.toViewer, m.coatNormal));
        specular += color * lampCosine(light, position, m.coatNormal)
                * coatBrdf(m, normalize(l), size / max(length(l), 1e-3));
    }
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
        vec3 inFrame = l * m.frame;
        float cosine = max(inFrame.z, 0.0);
        float coatCosine = m.clearcoat > 0.0 ? max(dot(m.coatNormal, l), 0.0) : 0.0;
        if (attenuation <= 0.0 || cosine + coatCosine <= 0.0) {
            continue;
        }
        vec3 color = light.color * (attenuation * shadowVisibility(light, position, faceNormal, l));
        diffuse += color * cosine * diffuseBrdf(m, inFrame);
        specular += color * cosine * specularBrdf(m, inFrame, 0.0);
        if (coatCosine > 0.0) {
            specular += color * coatCosine * coatBrdf(m, l, 0.0);
        }
    }
}
