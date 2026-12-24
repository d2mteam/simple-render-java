#version 330 core
// Puts a picture that the path tracer made over the scene. Its rows run from top to bottom.

uniform sampler2D uImage;

out vec4 fragColor;

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    fragColor = vec4(texelFetch(uImage, ivec2(pixel.x, textureSize(uImage, 0).y - 1 - pixel.y), 0).rgb, 1.0);
}
