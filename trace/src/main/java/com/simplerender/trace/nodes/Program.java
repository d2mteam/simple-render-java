package com.simplerender.trace.nodes;

import com.simplerender.trace.Surface;
import com.simplerender.trace.SurfacePoint;

/**
 * A node graph as a list of steps, each after the ones it reads. Running it changes nothing here.
 *
 * @param initial  the registers before the first step, with the constants in place
 * @param surfaces how many shader registers the steps need
 * @param result   the register of what was asked for: a shader register, or a place in the values
 */
record Program(Step[] steps, float[] initial, int surfaces, int result) {
    Registers run(SurfacePoint point) {
        Registers registers = new Registers(initial.clone(), new Surface[surfaces]);
        for (Step step : steps) {
            step.run(point, registers);
        }
        return registers;
    }
}
