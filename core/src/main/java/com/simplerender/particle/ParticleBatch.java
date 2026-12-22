package com.simplerender.particle;

/**
 * The living particles of one emitter at one moment, ready to upload to the GPU.
 *
 * @param settings the emitter they belong to (look, blending)
 * @param count    number of particles
 * @param data     {@value #FLOATS_PER_PARTICLE} floats per particle: position xyz, size,
 *                 colour rgba (brightness already applied), velocity xyz, age from 0 to 1, and a
 *                 random number from 0 to 1 that stays the same for the particle's whole life.
 *                 Not changed after creation.
 */
public record ParticleBatch(EmitterSettings settings, int count, float[] data) {
    public static final int FLOATS_PER_PARTICLE = 13;
}
