package com.simplerender.engine;

import com.simplerender.scene.CameraSnapshot;
import com.simplerender.scene.InputState;
import java.nio.ByteBuffer;

/**
 * What the engine needs from the program that hosts it (the JavaFX UI, a test, a video
 * recorder, ...). This is the whole contract in the engine-to-host direction.
 *
 * <p>All three methods are called on the engine's render thread. Implementations must be
 * quick and must not block; hand work over to your own thread if needed.
 */
public interface EngineHost {

    /** The input to apply this frame. Return {@link InputState#IDLE} if there is none. */
    InputState pollInput();

    /**
     * A frame is finished.
     *
     * @param bgraPixels {@code width * height * 4} bytes in BGRA order, <b>bottom row first</b>
     *                   (OpenGL convention). Only valid during this call: copy what you need.
     * @param camera     the camera this frame was drawn with, to draw something in the right place on top of it
     */
    void onFrame(ByteBuffer bgraPixels, int width, int height, CameraSnapshot camera);

    /** The render loop has ended. {@code error} is {@code null} for a normal stop. */
    default void engineStopped(Throwable error) {
    }
}
