#version 330 core
// Bloom, second half: enlarges an image to twice its size and blurs it a little. The result is mixed
// into the image of that size, with uSpread as its share.
in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uImage;
uniform float uSpread;

void main() {
    vec2 pixel = 1.0 / vec2(textureSize(uImage, 0));
    vec3 sum = vec3(0.0);
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            float weight = (2.0 - abs(float(x))) * (2.0 - abs(float(y))) / 16.0;
            sum += texture(uImage, vTexCoord + vec2(x, y) * pixel).rgb * weight;
        }
    }
    fragColor = vec4(sum, uSpread);
}
