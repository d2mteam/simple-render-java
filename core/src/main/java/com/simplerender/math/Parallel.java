package com.simplerender.math;

import java.util.stream.IntStream;

/** Shares work on many numbered things, such as the vertices of a mesh, among the cores of the processor. */
public final class Parallel {
    /** So many things are done in one go; fewer are not worth sharing. */
    private static final int PART = 4096;

    /** Does the things from {@code from} up to the one before {@code to}. */
    @FunctionalInterface
    public interface Work {
        void run(int from, int to);
    }

    private Parallel() {
    }

    /** Returns when all is done. The parts run at the same time, so none may write what another one reads. */
    public static void inParts(int count, Work work) {
        IntStream parts = IntStream.range(0, (count + PART - 1) / PART);
        (count > PART ? parts.parallel() : parts)
                .forEach(part -> work.run(part * PART, Math.min(count, (part + 1) * PART)));
    }
}
