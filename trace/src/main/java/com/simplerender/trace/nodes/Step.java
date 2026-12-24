package com.simplerender.trace.nodes;

import com.simplerender.trace.SurfacePoint;

/** One piece of a {@link Program}: reads some registers and writes others. */
interface Step {
    void run(SurfacePoint point, Registers registers);
}
