// What the environment looks like in every direction: a plain colour, a procedural sky or an HDR image.

const float PI = 3.14159265;

uniform int uEnvKind;        // 0 = COLOR, 1 = SKY, 2 = HDRI
uniform vec3 uEnvColor;
uniform vec3 uSunDirection;  // towards the sun
uniform float uHaze;
uniform float uHdriRotation; // radians
uniform sampler2D uHdri;     // equirectangular, on texture unit 0

/** How many times the vertical thickness of the atmosphere a ray has to cross (Kasten and Young). */
float airMass(float cosZenith) {
    float zenithDegrees = degrees(acos(clamp(cosZenith, 0.0, 1.0)));
    return 1.0 / (cosZenith + 0.50572 * pow(96.07995 - zenithDegrees, -1.6364));
}

/** Optical depth of the air straight up for red, green and blue: blue is scattered the most. */
const vec3 RAYLEIGH = vec3(0.046, 0.108, 0.265);

float mieDepth() {
    return 0.01 + 0.25 * uHaze;
}

/** Light of the sky that reaches the ground, 0 at night. */
float daylight() {
    return smoothstep(-0.12, 0.05, uSunDirection.y);
}

/** Colour of the sunlight after crossing the atmosphere: red at the horizon. */
vec3 sunTransmittance() {
    return exp(-(RAYLEIGH + mieDepth()) * airMass(max(uSunDirection.y, 0.0)));
}

/**
 * Sky in a direction above the horizon, with single scattering: the air scatters blue light most,
 * and looking towards the horizon through more air all colours saturate to white. Haze adds white
 * scattering that is strongest around the sun.
 */
vec3 skyAbove(vec3 dir) {
    float mie = mieDepth();
    vec3 depth = RAYLEIGH + mie;
    float cosSun = dot(dir, uSunDirection);
    float g = 0.76;
    float phaseMie = (1.0 - g * g) / pow(1.0 + g * g - 2.0 * g * cosSun, 1.5);
    float phaseRayleigh = 0.75 * (1.0 + cosSun * cosSun);
    vec3 scattered = (RAYLEIGH * phaseRayleigh + mie * phaseMie) / depth;
    float path = min(airMass(dir.y), 6.0);
    vec3 inScattered = scattered * (1.0 - exp(-depth * path));
    return 1.0 * daylight() * sunTransmittance() * inScattered + vec3(0.002, 0.004, 0.01);
}

vec3 sky(vec3 dir, bool withSun) {
    vec3 horizon = skyAbove(normalize(vec3(dir.x, 0.02, dir.z)));
    if (dir.y >= 0.0) {
        vec3 color = skyAbove(dir);
        if (withSun) {
            float angle = acos(clamp(dot(dir, uSunDirection), -1.0, 1.0));
            color += (1.0 - smoothstep(0.0085, 0.0110, angle)) * 30.0 * daylight() * sunTransmittance();
        }
        return color;
    }
    // Ground: lit by the sun and the sky, and hazing into the colour of the horizon far away.
    vec3 lit = 0.3 * (2.0 * max(uSunDirection.y, 0.0) * sunTransmittance() + 1.5 * skyAbove(vec3(0.0, 1.0, 0.0)))
            * daylight();
    vec3 ground = lit + vec3(0.001, 0.002, 0.004);
    return mix(ground, horizon, exp(-(-dir.y) * (30.0 - 22.0 * uHaze)));
}

/** The image looks the same from everywhere; mipmaps keep it smooth where it is smaller than the screen. */
vec3 hdri(vec3 dir) {
    float c = cos(uHdriRotation);
    float s = sin(uHdriRotation);
    vec3 d = vec3(c * dir.x - s * dir.z, dir.y, s * dir.x + c * dir.z);
    vec2 uv = vec2(atan(d.x, -d.z) / (2.0 * PI) + 0.5, acos(clamp(d.y, -1.0, 1.0)) / PI);
    // Where u wraps around from 1 to 0, it jumps by 1 between two pixels. The GPU would pick the smallest mipmap.
    vec2 toRight = dFdx(uv);
    vec2 toTop = dFdy(uv);
    toRight.x -= round(toRight.x);
    toTop.x -= round(toTop.x);
    return textureGrad(uHdri, uv, toRight, toTop).rgb;
}

/** @param withSun false for lighting: the sun is a light of the scene and must not be counted twice */
vec3 environmentRadiance(vec3 dir, bool withSun) {
    if (uEnvKind == 1) {
        return sky(dir, withSun);
    }
    return uEnvKind == 2 ? hdri(dir) : uEnvColor;
}
