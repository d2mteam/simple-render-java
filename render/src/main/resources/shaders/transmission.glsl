// The light that comes through a transmissive surface: what the picture behind it shows, bent on the way in
// and, through a solid, on the way out (Wyman, "An approximate image-space approach for interactive
// refraction", 2005). Include after environment.glsl. The Java side is Refraction.

uniform sampler2D uSceneColor;     // what is drawn so far, with mipmaps
uniform sampler2D uSceneDepthCopy; // and its depth
uniform sampler2D uBackFaces;      // of this solid: outward normal and distance from the camera, 0 = none
uniform mat4 uViewProjection;
uniform vec2 uDepthTerms;          // of the projection matrix, to turn a depth into a distance
uniform float uFocalLength;        // pixels that 1 unit covers at a distance of 1 unit
uniform int uSolid;                // 0 = a thin sheet, which does not bend light

const int MARCH_STEPS = 24;
const int REFINE_STEPS = 5;
const float NOTHING = 1e30;
const float CONTACT = 0.004; // a gap of this part of the distance counts as touching
const float HIDDEN_BLUR = 24.0;

/** xy: where a point is seen in the picture, 0 to 1. z: how far it is from the camera, straight ahead. */
vec3 projected(vec3 point) {
    vec4 clip = uViewProjection * vec4(point, 1.0);
    return vec3(clip.xy / clip.w * 0.5 + 0.5, clip.w);
}

bool inPicture(vec3 seen) {
    return seen.z > 0.0 && all(greaterThanEqual(seen.xy, vec2(0.0))) && all(lessThanEqual(seen.xy, vec2(1.0)));
}

ivec2 pixelAt(vec2 uv) {
    ivec2 size = textureSize(uSceneDepthCopy, 0);
    return clamp(ivec2(uv * vec2(size)), ivec2(0), size - 1);
}

/** Distance, straight ahead, of what the copy shows there; NOTHING for the background. */
float sceneDistanceAt(vec2 uv) {
    float depth = texelFetch(uSceneDepthCopy, pixelAt(uv), 0).r;
    return depth < 1.0 ? uDepthTerms.y / (depth * 2.0 - 1.0 + uDepthTerms.x) : NOTHING;
}

/**
 * Follows a ray until it goes behind something of the picture, and finds the point where it does.
 * False if the ray leaves the picture or meets nothing within {@code reach}. If it then went past behind
 * something farther away than {@code nearest}, {@code hidden} is where: what the ray meets there cannot be
 * seen, and that something is the best guess for its colour.
 */
bool march(vec3 from, vec3 direction, float reach, float nearest, out vec3 hit, inout vec4 hidden) {
    float previous = 0.0;
    float previousDistance = projected(from).z;
    for (int i = 1; i <= MARCH_STEPS; i++) {
        float part = float(i) / float(MARCH_STEPS);
        float along = reach * part * part;
        vec3 seen = projected(from + direction * along);
        if (!inPicture(seen)) {
            return false;
        }
        float surface = sceneDistanceAt(seen.xy);
        if (seen.z > surface) {
            float low = previous;
            float high = along;
            for (int j = 0; j < REFINE_STEPS; j++) {
                float middle = 0.5 * (low + high);
                vec3 at = projected(from + direction * middle);
                if (at.z > sceneDistanceAt(at.xy)) {
                    high = middle;
                } else {
                    low = middle;
                }
            }
            vec3 at = projected(from + direction * high);
            // A wide gap means that the ray went past behind something, not into it.
            float gap = at.z - sceneDistanceAt(at.xy);
            if (gap < 0.02 * surface + 0.125 * abs(seen.z - previousDistance)) {
                hit = from + direction * high;
                return true;
            }
            if (hidden.w == 0.0 && surface > nearest) {
                hidden = vec4(from + direction * high, 1.0);
            }
        }
        previous = along;
        previousDistance = seen.z;
    }
    return false;
}

/** One mipmap level of the picture, filtered with a smooth curve (four bilinear reads of a cubic B-spline). */
vec3 bicubic(vec2 uv, float level) {
    vec2 size = vec2(textureSize(uSceneColor, int(level)));
    vec2 position = uv * size - 0.5;
    vec2 f = fract(position);
    vec2 base = position - f;
    vec2 w0 = (1.0 - f) * (1.0 - f) * (1.0 - f) / 6.0;
    vec2 w1 = (3.0 * f * f * f - 6.0 * f * f + 4.0) / 6.0;
    vec2 w3 = f * f * f / 6.0;
    vec2 first = w0 + w1;
    vec2 second = 1.0 - first;
    vec2 a = (base - 0.5 + w1 / first) / size;
    vec2 b = (base + 1.5 + w3 / second) / size;
    return first.y * (first.x * textureLod(uSceneColor, a, level).rgb
                    + second.x * textureLod(uSceneColor, vec2(b.x, a.y), level).rgb)
            + second.y * (first.x * textureLod(uSceneColor, vec2(a.x, b.y), level).rgb
                    + second.x * textureLod(uSceneColor, b, level).rgb);
}

/** The picture at a point, blurred over {@code width} pixels. */
vec3 pictureAt(vec2 uv, float width) {
    float level = log2(max(width, 1.0));
    vec2 size = vec2(textureSize(uSceneColor, 0));
    level = min(level, floor(log2(min(size.x, size.y))) - 2.0);
    if (level <= 0.0) {
        return textureLod(uSceneColor, uv, 0.0).rgb;
    }
    float low = floor(level);
    vec3 sharper = low == 0.0 ? textureLod(uSceneColor, uv, 0.0).rgb : bicubic(uv, low);
    return mix(sharper, bicubic(uv, low + 1.0), level - low);
}

/** What lies far away in a direction: the background where the picture shows it, else the environment map. */
vec3 farAway(vec3 direction, float roughness, bool bent) {
    vec3 environment = environmentSpecular(direction, roughness);
    vec4 clip = uViewProjection * vec4(direction, 0.0);
    vec3 seen = vec3(clip.xy / clip.w * 0.5 + 0.5, clip.w);
    if (!inPicture(seen) || sceneDistanceAt(seen.xy) < NOTHING) {
        return environment;
    }
    vec2 toBorder = min(seen.xy, 1.0 - seen.xy);
    float inside = bent ? smoothstep(0.0, 0.04, min(toBorder.x, toBorder.y)) : 1.0;
    // The map is blurred properly, the picture is the sharper of the two.
    float sharpness = inside * (1.0 - smoothstep(0.0, 0.15, roughness));
    return mix(environment, textureLod(uSceneColor, seen.xy, 0.0).rgb, sharpness);
}

/** The light from behind the surface that reaches the viewer. */
vec3 transmitted(Surface s, Shading m) {
    float share = s.transmission * (1.0 - s.metallic);
    if (share <= 0.0) {
        return vec3(0.0);
    }
    vec3 incident = -m.toViewer;
    vec3 normal = dot(s.normal, incident) < 0.0 ? s.normal : s.faceNormal;
    float nearest = 1.0 / gl_FragCoord.w; // of this surface, straight ahead
    float front = distance(uCameraPosition, s.position);

    // Through a solid: bend at the front, find where the ray leaves and bend again.
    vec3 inside = incident;
    vec3 from = s.position;
    vec3 direction = incident;
    float thickness = 0.0;
    vec4 back = uSolid == 1 ? texelFetch(uBackFaces, ivec2(gl_FragCoord.xy), 0) : vec4(0.0);
    bool solid = back.a > front;
    if (solid) {
        inside = refract(incident, normal, 1.0 / s.ior);
        thickness = back.a - front;
        vec4 there = back;
        for (int i = 0; i < 4; i++) {
            vec3 end = s.position + inside * thickness;
            vec3 seen = projected(end);
            vec4 found = texelFetch(uBackFaces, pixelAt(seen.xy), 0);
            if (!inPicture(seen) || found.a <= 0.0) {
                break;
            }
            there = found;
            thickness = max(thickness + found.a - distance(uCameraPosition, end), 0.0);
        }
        from = s.position + inside * thickness;
        vec3 outward = normalize(there.xyz);
        outward = normalize(outward - inside * min(dot(outward, inside) - 0.001, 0.0));
        direction = refract(inside, -outward, s.ior);
        if (dot(direction, direction) == 0.0) {
            direction = reflect(inside, -outward); // total internal reflection
        }
    }

    float roughness = s.roughness * clamp(2.0 * s.ior - 2.0, 0.0, 1.0);
    bool bent = dot(direction, incident) < 0.9999;
    vec3 hit = s.position;
    bool found = false;
    vec4 hidden = vec4(0.0);
    float blur = 1.0; // pixels, on top of what the roughness asks for
    if (solid) {
        float reach = max(4.0 * front, 20.0);
        vec3 seen = projected(from);
        float behind = inPicture(seen) ? seen.z - sceneDistanceAt(seen.xy) : -NOTHING;
        if (abs(behind) < CONTACT * seen.z) {
            found = true; // something touches the glass where the ray leaves it, such as the floor
            hit = from;
        } else if (behind > 0.0) {
            found = march(s.position, inside, thickness, nearest, hit, hidden); // something inside the glass
        }
        if (!found) {
            found = march(from, direction, reach, nearest, hit, hidden);
        }
        if (!found && hidden.w > 0.0) {
            found = true;
            hit = hidden.xyz;
            blur = HIDDEN_BLUR; // a guess is better soft
        }
    } else {
        // Nothing is bent: what is behind is at the same pixel.
        float behind = sceneDistanceAt(gl_FragCoord.xy / vec2(textureSize(uSceneDepthCopy, 0)));
        found = behind < NOTHING;
        if (found) {
            hit = s.position + incident * front * max(behind / nearest - 1.0, 0.0);
        }
    }

    vec3 light;
    if (found) {
        vec3 seen = projected(hit);
        float spread = distance(hit, from);
        light = pictureAt(seen.xy, max(roughness * roughness * spread * uFocalLength / seen.z, blur));
        if (bent) {
            vec2 toBorder = min(seen.xy, 1.0 - seen.xy);
            light = mix(environmentSpecular(direction, roughness), light,
                    smoothstep(0.0, 0.04, min(toBorder.x, toBorder.y)));
        }
    } else {
        light = farAway(direction, roughness, bent);
    }

    vec3 reflectance = environmentBrdf(m.f0, m.f90, m.roughness, m.view.z);
    return light * s.baseColor * share * (1.0 - reflectance) * m.belowCoat * m.belowSheen;
}
