package com.simplerender.trace;

/**
 * A material that can be looked at in any point: {@code readSurface()} of the shaders on the CPU. Used by many
 * threads at once, so implementations keep no state between calls.
 */
public interface SurfaceReader {
    /**
     * The material at a point. Its opacity is the value itself, from 0 to 1: what the material's {@code AlphaMode}
     * makes of it is up to the caller.
     */
    Surface read(SurfacePoint point);

    /** Whether {@link #read} looks at {@link SurfacePoint#right} and {@link SurfacePoint#up}. */
    default boolean needsNeighbours() {
        return false;
    }
}
