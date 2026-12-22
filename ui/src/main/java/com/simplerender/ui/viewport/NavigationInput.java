package com.simplerender.ui.viewport;

import com.simplerender.scene.InputState;
import java.util.EnumSet;
import java.util.Set;
import javafx.scene.input.KeyCode;

/**
 * Camera input gathered from the JavaFX thread and handed to the render thread once per frame.
 *
 * <p>The fly keys (W A S D, Q down, E up) only count while the right mouse button is held, so they
 * cannot get stuck and do not clash with the other shortcuts.
 */
final class NavigationInput {
    private final Set<KeyCode> flyKeys = EnumSet.noneOf(KeyCode.class);
    private boolean looking;
    private double lookX;
    private double lookY;
    private double orbitX;
    private double orbitY;
    private double panX;
    private double panY;
    private double zoom;

    /** Returns what happened since the last call. */
    synchronized InputState poll() {
        InputState state = new InputState(
                flyKeys.contains(KeyCode.W), flyKeys.contains(KeyCode.S),
                flyKeys.contains(KeyCode.A), flyKeys.contains(KeyCode.D),
                flyKeys.contains(KeyCode.E), flyKeys.contains(KeyCode.Q),
                lookX, lookY, orbitX, orbitY, panX, panY, zoom);
        lookX = 0.0;
        lookY = 0.0;
        orbitX = 0.0;
        orbitY = 0.0;
        panX = 0.0;
        panY = 0.0;
        zoom = 0.0;
        return state;
    }

    /** True while the right mouse button is held. */
    synchronized boolean isLooking() {
        return looking;
    }

    synchronized void setLooking(boolean looking) {
        this.looking = looking;
        if (!looking) {
            flyKeys.clear();
        }
    }

    synchronized void key(KeyCode code, boolean pressed) {
        if (pressed && looking) {
            flyKeys.add(code);
        } else if (!pressed) {
            flyKeys.remove(code);
        }
    }

    /** The mouse turned the camera on the spot by this many pixels. */
    synchronized void look(double dx, double dy) {
        lookX += dx;
        lookY += dy;
    }

    synchronized void orbit(double dx, double dy) {
        orbitX += dx;
        orbitY += dy;
    }

    /** Moves in units of the view's height. */
    synchronized void pan(double right, double down) {
        panX += right;
        panY += down;
    }

    synchronized void zoom(double steps) {
        zoom += steps;
    }

    /** Forgets everything held: the window lost focus, so no release would ever arrive. */
    synchronized void releaseAll() {
        looking = false;
        flyKeys.clear();
    }
}
