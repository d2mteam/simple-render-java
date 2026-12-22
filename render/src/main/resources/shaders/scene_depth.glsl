// Reads the depth image of the finished scene. Distances are in world units.
uniform sampler2D uSceneDepth;
uniform mat4 uProjection;

/** Distance from the camera to what a pixel shows, measured straight ahead (not along the view ray). */
float sceneDistance(ivec2 pixel) {
    float depth = texelFetch(uSceneDepth, pixel, 0).r * 2.0 - 1.0;
    return uProjection[3][2] / (depth + uProjection[2][2]);
}

/** Position in camera space of what a pixel shows. */
vec3 scenePosition(ivec2 pixel) {
    float distance = sceneDistance(pixel);
    vec2 onScreen = (vec2(pixel) + 0.5) / vec2(textureSize(uSceneDepth, 0)) * 2.0 - 1.0;
    return vec3(onScreen * distance / vec2(uProjection[0][0], uProjection[1][1]), -distance);
}
