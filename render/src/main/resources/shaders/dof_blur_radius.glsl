uniform float uFocus; // the distance that is sharp
uniform float uBlur; // blur radius of what is infinitely far away; image height = 1

/** Radius of the disc into which the lens spreads a point. Negative in front of the focus. */
float blurRadius(float distance) {
    return max(uBlur * (1.0 - uFocus / distance), -uBlur);
}
