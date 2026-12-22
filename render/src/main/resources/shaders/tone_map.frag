#version 330 core
// Turns the HDR image into one for a screen: adds the bloom, adjusts the colours, squeezes the
// brightness into 0..1 and applies the sRGB curve.
in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uImage;
uniform sampler2D uBloom;
uniform float uBloomStrength; // 0 = no bloom
uniform float uExposure;
uniform float uSaturation; // 1 = unchanged
uniform float uVignette; // 0 = none
uniform int uToneMapper; // PostProcessSettings.ToneMapper, or -1 to cut off everything above 1

/** The film curve of the Academy Color Encoding System; fitted by Stephen Hill. */
vec3 aces(vec3 color) {
    const mat3 toFilm = mat3(
            0.59719, 0.07600, 0.02840,
            0.35458, 0.90834, 0.13383,
            0.04823, 0.01566, 0.83777);
    const mat3 fromFilm = mat3(
            1.60475, -0.10208, -0.00327,
            -0.53108, 1.10813, -0.07276,
            -0.07367, -0.00605, 1.07602);
    color = toFilm * color;
    color = (color * (color + 0.0245786) - 0.000090537) / (color * (0.983729 * color + 0.4329510) + 0.238081);
    return fromFilm * color;
}

/** AgX by Troy Sobotka; matrices from Filament and Blender, curve fitted by Benjamin Wrensch. */
vec3 agx(vec3 color) {
    const mat3 toRec2020 = mat3(
            0.6274, 0.0691, 0.0164,
            0.3293, 0.9195, 0.0880,
            0.0433, 0.0113, 0.8956);
    const mat3 fromRec2020 = mat3(
            1.6605, -0.1246, -0.0182,
            -0.5876, 1.1329, -0.1006,
            -0.0728, -0.0083, 1.1187);
    const mat3 inset = mat3(
            0.856627153315983, 0.137318972929847, 0.11189821299995,
            0.0951212405381588, 0.761241990602591, 0.0767994186031903,
            0.0482516061458583, 0.101439036467562, 0.811302368396859);
    const mat3 outset = mat3(
            1.1271005818144368, -0.1413297634984383, -0.1413297634984383,
            -0.1106066430966032, 1.157823702216272, -0.1106066430966032,
            -0.0164939387178346, -0.0164939387178346, 1.2519364065950405);
    const float darkest = -12.47393; // powers of two
    const float brightest = 4.026069;
    color = inset * (toRec2020 * color);
    vec3 x = clamp((log2(max(color, 1e-10)) - darkest) / (brightest - darkest), 0.0, 1.0);
    vec3 x2 = x * x;
    vec3 x4 = x2 * x2;
    x = 15.5 * x4 * x2 - 40.14 * x4 * x + 31.96 * x4 - 6.868 * x2 * x + 0.4298 * x2 + 0.1191 * x - 0.00232;
    return fromRec2020 * pow(max(outset * x, 0.0), vec3(2.2));
}

vec3 reinhard(vec3 color) {
    return color / (1.0 + color);
}

vec3 toSrgb(vec3 linear) {
    return mix(linear * 12.92, 1.055 * pow(linear, vec3(1.0 / 2.4)) - 0.055, step(0.0031308, linear));
}

void main() {
    vec3 color = texture(uImage, vTexCoord).rgb * uExposure;
    if (uBloomStrength > 0.0) {
        color += texture(uBloom, vTexCoord).rgb * uBloomStrength;
    }
    vec2 fromCenter = vTexCoord * 2.0 - 1.0;
    color *= 1.0 - uVignette * smoothstep(0.2, 2.0, dot(fromCenter, fromCenter));
    color = max(mix(vec3(dot(color, vec3(0.2126, 0.7152, 0.0722))), color, uSaturation), 0.0);

    if (uToneMapper == 0) {
        color = aces(color);
    } else if (uToneMapper == 1) {
        color = agx(color);
    } else if (uToneMapper == 2) {
        color = reinhard(color);
    }
    fragColor = vec4(toSrgb(clamp(color, 0.0, 1.0)), 1.0);
}
