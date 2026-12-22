// Shadows of the lights. Include after the Light struct of lighting.glsl. All shadow maps are layers of
// one depth texture; a layer covers the lower left corner of it. Which layers belong to which light
// is decided by ShadowMaps (Java).

const int MAX_SHADOW_LAYERS = 24;
const int SHADOW_TAPS = 16;
const int CASCADES = 4;

uniform sampler2DArrayShadow uShadowMap; // reading compares with a depth and gives 0..1
uniform sampler2DArray uShadowDepth;     // reading gives the stored depth
uniform mat4 uShadowMatrix[MAX_SHADOW_LAYERS]; // world to texture coordinates and depth; w is the distance to the light
uniform float uShadowTexel[MAX_SHADOW_LAYERS]; // size of one pixel, see ShadowView
uniform float uShadowBlur[MAX_SHADOW_LAYERS];
uniform float uShadowNear;
uniform float uShadowSize;                    // width of the texture in pixels
uniform float uCascadeEnd[CASCADES];
uniform vec3 uCameraForward;

float randomAngle() {
    // Different for each pixel, so that the blur turns into fine noise instead of visible bands.
    return 2.0 * PI * fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
}

/** Point number i of n on a disc of radius 1, spread evenly. */
vec2 diskPoint(int i, float angle) {
    float theta = float(i) * 2.399963 + angle;
    return sqrt((float(i) + 0.5) / float(SHADOW_TAPS)) * vec2(cos(theta), sin(theta));
}

/** Position in a map: xy in texture coordinates, z the depth to compare, w the distance to the light. */
vec4 shadowCoordinates(int layer, vec3 position) {
    vec4 clip = uShadowMatrix[layer] * vec4(position, 1.0);
    return vec4(clip.xyz / clip.w, clip.w);
}

int cascadeAt(vec3 position) {
    float depth = dot(position - uCameraPosition, uCameraForward);
    int cascade = 0;
    while (cascade < CASCADES - 1 && depth > uCascadeEnd[cascade]) {
        cascade++;
    }
    return cascade;
}

/** The side of the cube around a point light that a direction leaves through; same order as ShadowView. */
int cubeFace(vec3 d) {
    vec3 a = abs(d);
    if (a.x >= a.y && a.x >= a.z) {
        return d.x > 0.0 ? 0 : 1;
    }
    return a.y >= a.z ? (d.y > 0.0 ? 2 : 3) : (d.z > 0.0 ? 4 : 5);
}

/** Distance in metres from the light for a depth stored by a perspective view. */
float linearDepth(float stored, float far) {
    float ndc = 2.0 * stored - 1.0;
    return 2.0 * uShadowNear * far / (far + uShadowNear - ndc * (far - uShadowNear));
}

/**
 * Average distance of the things between the receiver and an area light, or -1 if nothing is in the way.
 * The wider this gap, the softer the shadow.
 */
float blockerDistance(int layer, vec4 coords, float radius, float far, float angle) {
    float sum = 0.0;
    float count = 0.0;
    for (int i = 0; i < SHADOW_TAPS; i++) {
        vec2 uv = coords.xy + diskPoint(i, angle) * radius;
        float stored = texture(uShadowDepth, vec3(uv, float(layer))).r;
        float distance = linearDepth(stored, far);
        if (stored < 1.0 && distance < coords.w - 2.0 * uShadowTexel[layer] * coords.w) {
            sum += distance;
            count += 1.0;
        }
    }
    return count > 0.0 ? sum / count : -1.0;
}

/**
 * How much of the light reaches a point: 1 = all, 0 = none.
 *
 * Before the lookup the point is pushed a little out of the surface along its normal, more where the
 * surface is seen at a flat angle from the light, which would otherwise shadow itself. The depth to
 * compare with follows the slope of the surface, so a wide blur does not shadow it either.
 */
float shadowVisibility(Light light, vec3 position, vec3 faceNormal, vec3 toLight) {
    if (light.shadowLayer < 0) {
        return 1.0;
    }
    int layer = light.shadowLayer;
    if (light.type == SUN) {
        layer += cascadeAt(position);
    } else if (light.type == POINT) {
        layer += cubeFace(position - light.position);
    }
    float cosAngle = clamp(dot(faceNormal, toLight), 0.0, 1.0);
    float sinAngle = sqrt(1.0 - cosAngle * cosAngle);
    float texel = uShadowTexel[layer] * shadowCoordinates(layer, position).w; // in metres
    vec3 base = position + faceNormal * (1.5 * texel * sinAngle) + toLight * texel;
    vec4 coords = shadowCoordinates(layer, base);

    // How the depth changes across the surface: look at two other points on it.
    vec3 helper = abs(faceNormal.y) < 0.9 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    vec3 tangent = normalize(cross(faceNormal, helper));
    vec3 a = shadowCoordinates(layer, base + tangent * 2.0 * texel).xyz - coords.xyz;
    vec3 b = shadowCoordinates(layer, base + cross(faceNormal, tangent) * 2.0 * texel).xyz - coords.xyz;
    float det = a.x * b.y - a.y * b.x;
    vec2 slope = abs(det) > 1e-12 ? vec2(a.z * b.y - a.y * b.z, a.x * b.z - a.z * b.x) / det : vec2(0.0);

    float angle = randomAngle();
    float radius = uShadowBlur[layer] / uShadowTexel[layer] / uShadowSize; // texture coordinates
    if (light.type == AREA) {
        // The shadow of a large lamp is sharp where the blocker is close to the receiver.
        float far = max(light.range, 2.0 * uShadowNear);
        float lampSize = 0.5 * (length(light.axisX) + length(light.axisZ));
        float scale = 2.0 * light.shadowSoftness * lampSize; // 1 = as wide as the lamp is
        float searchRadius = scale * (1.0 - uShadowNear / coords.w) / texel / uShadowSize;
        float blocker = blockerDistance(layer, coords, searchRadius, far, angle);
        if (blocker < 0.0) {
            return 1.0;
        }
        float penumbra = scale * (coords.w - blocker) / blocker; // metres
        radius = clamp(penumbra / texel, 1.5, 20.0) / uShadowSize;
    }
    float lit = 0.0;
    for (int i = 0; i < SHADOW_TAPS; i++) {
        vec2 offset = diskPoint(i, angle) * radius;
        lit += texture(uShadowMap, vec4(coords.xy + offset, float(layer), coords.z + dot(slope, offset)));
    }
    return lit / float(SHADOW_TAPS);
}
