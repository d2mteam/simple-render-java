package com.simplerender.render.gl;

import com.simplerender.asset.MeshData;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/**
 * A mesh uploaded to the GPU: one interleaved vertex buffer, one index buffer and the
 * vertex array object that describes them.
 *
 * <p>Vertex layout (attribute location: contents):
 * <pre>
 *   0: position   vec3      3: uv1        vec2
 *   1: normal     vec3      4: tangent    vec3
 *   2: uv0        vec2      5: bitangent  vec3
 * </pre>
 */
public final class GpuMesh implements AutoCloseable {
    private static final int[] ATTRIBUTE_SIZES = { 3, 3, 2, 2, 3, 3 };
    private static final int FLOATS_PER_VERTEX = 16;

    private final int vertexArray;
    private final int vertexBuffer;
    private final int indexBuffer;
    private final long bytes;
    private int indexCount;
    private int lineBuffer; // 0 until the mesh is drawn as lines
    private int lineIndexCount;
    private boolean linesOutdated = true;
    private MeshData loaded;

    public GpuMesh(MeshData mesh) {
        loaded = mesh;
        int[] indices = mesh.indices();
        indexCount = indices.length;
        bytes = (long) mesh.vertexCount() * FLOATS_PER_VERTEX * Float.BYTES + (long) indexCount * Integer.BYTES;

        vertexArray = GL30.glGenVertexArrays();
        GL30.glBindVertexArray(vertexArray);

        vertexBuffer = GL15.glGenBuffers();
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vertexBuffer);
        GL15.glBufferData(GL15.GL_ARRAY_BUFFER, mesh.interleaved(), GL15.GL_STATIC_DRAW);

        indexBuffer = GL15.glGenBuffers();
        GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, indexBuffer);
        GL15.glBufferData(GL15.GL_ELEMENT_ARRAY_BUFFER, indices, GL15.GL_STATIC_DRAW);

        int stride = FLOATS_PER_VERTEX * Float.BYTES;
        int offset = 0;
        for (int location = 0; location < ATTRIBUTE_SIZES.length; location++) {
            GL20.glEnableVertexAttribArray(location);
            GL20.glVertexAttribPointer(location, ATTRIBUTE_SIZES[location], GL11.GL_FLOAT, false, stride,
                    (long) offset * Float.BYTES);
            offset += ATTRIBUTE_SIZES[location];
        }
        GL30.glBindVertexArray(0);
    }

    /** Writes another mesh over the old one; nothing to do if it is there already. */
    public void update(MeshData mesh) {
        if (mesh == loaded) {
            return;
        }
        // New stores, usually of the same size: then the driver need not wait for draws that still read the old ones.
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vertexBuffer);
        GL15.glBufferData(GL15.GL_ARRAY_BUFFER, mesh.interleaved(), GL15.GL_STREAM_DRAW);
        if (!mesh.hasIndicesOf(loaded)) {
            int[] indices = mesh.indices();
            indexCount = indices.length;
            GL30.glBindVertexArray(vertexArray); // which remembers the index buffer
            GL15.glBufferData(GL15.GL_ELEMENT_ARRAY_BUFFER, indices, GL15.GL_STREAM_DRAW);
            GL30.glBindVertexArray(0);
            linesOutdated = true;
        }
        loaded = mesh;
    }

    /** GPU memory used when this was made. */
    public long bytes() {
        return bytes;
    }

    public void draw() {
        if (indexCount == 0) {
            return;
        }
        GL30.glBindVertexArray(vertexArray);
        GL11.glDrawElements(GL11.GL_TRIANGLES, indexCount, GL11.GL_UNSIGNED_INT, 0);
        GL30.glBindVertexArray(0);
    }

    /** Draws only the edges, see {@link MeshData#lines}. */
    public void drawLines() {
        GL30.glBindVertexArray(vertexArray);
        if (lineBuffer == 0) {
            lineBuffer = GL15.glGenBuffers();
        }
        GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, lineBuffer);
        if (linesOutdated) {
            int[] lines = loaded.lines();
            lineIndexCount = lines.length;
            GL15.glBufferData(GL15.GL_ELEMENT_ARRAY_BUFFER, lines, GL15.GL_STATIC_DRAW);
            linesOutdated = false;
        }
        GL11.glDrawElements(GL11.GL_LINES, lineIndexCount, GL11.GL_UNSIGNED_INT, 0);
        GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, indexBuffer); // the vertex array remembers it for draw()
        GL30.glBindVertexArray(0);
    }

    @Override
    public void close() {
        GL30.glDeleteVertexArrays(vertexArray);
        GL15.glDeleteBuffers(vertexBuffer);
        GL15.glDeleteBuffers(indexBuffer);
        GL15.glDeleteBuffers(lineBuffer); // 0 is ignored
    }
}
