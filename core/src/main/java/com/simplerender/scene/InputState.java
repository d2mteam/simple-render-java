package com.simplerender.scene;

/**
 * What the user did to the camera since the last frame.
 *
 * <p>The front-end (JavaFX, a test, ...) produces these; {@link CameraController} consumes them.
 *
 * @param forward whether the "fly forward" key is held; the other five directions likewise
 * @param lookX   mouse movement in pixels that turns the camera on the spot
 * @param orbitX  mouse movement in pixels that swings the camera around its pivot
 * @param panX    mouse movement that shifts the camera sideways, as a fraction of the view's height
 * @param zoom    mouse wheel steps, positive = forward
 */
public record InputState(
        boolean forward,
        boolean backward,
        boolean left,
        boolean right,
        boolean up,
        boolean down,
        double lookX,
        double lookY,
        double orbitX,
        double orbitY,
        double panX,
        double panY,
        double zoom) {

    /** No keys held, no mouse movement. */
    public static final InputState IDLE =
            new InputState(false, false, false, false, false, false, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0);
}
