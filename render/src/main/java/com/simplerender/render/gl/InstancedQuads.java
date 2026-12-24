package com.simplerender.render.gl;

import java.nio.FloatBuffer;
import java.util.Arrays;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL32;
import org.lwjgl.opengl.GL33;

/**
 * Draws many quads with one call. The vertex shader gets the attributes of one quad and places its corners,
 * numbered 0 to 3 by {@code gl_VertexID}.
 *
 * <p>Quads that change all the time are written with {@link #begin} and {@link #draw} for every frame; others are
 * sent once with {@link #load} and then drawn with {@link #drawAgain}.
 */
public final class InstancedQuads implements AutoCloseable {
    private final int floatsPerQuad;
    private final int vertexArray;
    private final int buffer;
    private FloatBuffer data = BufferUtils.createFloatBuffer(0);
    private int count; // of the quads that the GPU has

    /** @param attributeSizes how many floats the attribute at location 0, 1, 2, ... has */
    public InstancedQuads(int... attributeSizes) {
        floatsPerQuad = Arrays.stream(attributeSizes).sum();
        vertexArray = GL30.glGenVertexArrays();
        GL30.glBindVertexArray(vertexArray);
        buffer = GL15.glGenBuffers();
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, buffer);
        long offset = 0;
        for (int location = 0; location < attributeSizes.length; location++) {
            GL20.glEnableVertexAttribArray(location);
            GL20.glVertexAttribPointer(location, attributeSizes[location], GL11.GL_FLOAT, false,
                    floatsPerQuad * Float.BYTES, offset * Float.BYTES);
            GL33.glVertexAttribDivisor(location, 1); // advance once per quad, not per corner
            offset += attributeSizes[location];
        }
        GL30.glBindVertexArray(0);
    }

    /** An empty buffer with room for {@code quads}; write their attributes into it, then call {@link #draw}. */
    public FloatBuffer begin(int quads) {
        int floats = quads * floatsPerQuad;
        if (data.capacity() < floats) {
            data = BufferUtils.createFloatBuffer(floats + floats / 2);
        }
        return data.clear();
    }

    /** Draws the quads written since {@link #begin}. */
    public void draw() {
        data.flip();
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, buffer);
        GL15.glBufferData(GL15.GL_ARRAY_BUFFER, data, GL15.GL_STREAM_DRAW);
        count = data.limit() / floatsPerQuad;
        drawAgain();
    }

    /** Sends the attributes of all quads, without drawing them yet. */
    public void load(float[] attributes) {
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, buffer);
        GL15.glBufferData(GL15.GL_ARRAY_BUFFER, attributes, GL15.GL_DYNAMIC_DRAW);
        count = attributes.length / floatsPerQuad;
    }

    /** Draws the quads that were sent last. */
    public void drawAgain() {
        draw(GL11.GL_TRIANGLE_STRIP, 4);
    }

    /** As {@link #drawAgain}, but only a line of one pixel for each quad, from corner 0 to 1: much less work. */
    public void drawLines() {
        draw(GL11.GL_LINES, 2);
    }

    /** As {@link #drawAgain}, but a point at corner 0, as large as the shader says. Also less work than a quad. */
    public void drawPoints() {
        GL11.glEnable(GL32.GL_PROGRAM_POINT_SIZE);
        draw(GL11.GL_POINTS, 1);
        GL11.glDisable(GL32.GL_PROGRAM_POINT_SIZE);
    }

    private void draw(int shape, int corners) {
        GL30.glBindVertexArray(vertexArray);
        GL31.glDrawArraysInstanced(shape, 0, corners, count);
        GL30.glBindVertexArray(0);
    }

    @Override
    public void close() {
        GL30.glDeleteVertexArrays(vertexArray);
        GL15.glDeleteBuffers(buffer);
    }
}
