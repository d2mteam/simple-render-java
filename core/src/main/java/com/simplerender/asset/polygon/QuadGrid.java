package com.simplerender.asset.polygon;

import java.util.ArrayList;
import java.util.List;

/** Rows of vertices connected by smooth quads: the round part of primitives, tubes and patches. */
public final class QuadGrid {
    private QuadGrid() {
    }

    /**
     * The faces between the rows. Seen from the front, the first row is at the top and starts at the left.
     *
     * <p>The number of image lines tells whether the grid is closed: with one more than there are columns, the last
     * column is connected to the first one again; it is the same with the rows.
     *
     * @param first   number of the first vertex; the others follow row by row
     * @param columns how many vertices a row has
     * @param us      where in the image each column is, from 0 at the left to 1 at the right
     * @param vs      where in the image each row is, from 0 at the top to 1 at the bottom
     */
    public static List<Face> connect(int first, int columns, int rows, float[] us, float[] vs) {
        List<Face> faces = new ArrayList<>();
        for (int row = 0; row + 1 < vs.length; row++) {
            int upper = first + row * columns;
            int lower = first + (row + 1) % rows * columns;
            for (int column = 0; column + 1 < us.length; column++) {
                int next = (column + 1) % columns;
                float[] uvs = { us[column], vs[row], us[column], vs[row + 1], us[column + 1], vs[row + 1],
                        us[column + 1], vs[row] };
                faces.add(Face.withImage(true, uvs, upper + column, lower + column, lower + next, upper + next));
            }
        }
        return faces;
    }

    /** {@code count + 1} lines, evenly spaced. */
    public static float[] lines(float from, float to, int count) {
        float[] lines = new float[count + 1];
        for (int i = 0; i <= count; i++) {
            lines[i] = from + (to - from) * i / count;
        }
        return lines;
    }
}
