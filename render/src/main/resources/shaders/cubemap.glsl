// For shaders that draw the faces of a cube map with screen.vert: the direction of each pixel.

in vec2 vTexCoord;
uniform vec3 uFaceForward;
uniform vec3 uFaceRight; // direction of increasing s
uniform vec3 uFaceUp;    // direction of increasing t

vec3 faceDirection() {
    vec2 p = vTexCoord * 2.0 - 1.0;
    return normalize(uFaceForward + p.x * uFaceRight + p.y * uFaceUp);
}
