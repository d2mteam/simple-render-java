package com.simplerender.importer.gltf;

import java.util.List;

/**
 * What the {@code extras} of a file from this editor say about its animations. The data itself is in the standard
 * parts of glTF; these records only tell which of it belongs together.
 */
final class SavedAnimation {
    /** The key of this record in the extras of a GLB export. */
    static final String KEY = "animation";

    /**
     * One {@link com.simplerender.animation.Rig}.
     *
     * @param nodes      the glTF nodes that are its nodes, in order, parents before children
     * @param aliases    pairs of a glTF node and an index in {@code nodes}: mesh nodes that morph weights move
     * @param weights    the morph weights of each node at rest
     * @param animations the glTF animations that are its clips, in order
     */
    record SavedRig(int[] nodes, int[][] aliases, float[][] weights, int[] animations) {
    }

    /**
     * How one mesh object moves.
     *
     * @param node   the glTF node that shows it, or -1
     * @param rig    index of its rig
     * @param at     the rig's node that it hangs on
     * @param clip   the clip it plays, or -1
     * @param copy   the same for all parts of one copy of a model
     * @param skin   its glTF skin, or -1
     * @param origin see {@link com.simplerender.animation.MeshMotion}; not used by a GLB export
     */
    record SavedPart(int node, int rig, int at, int clip, long copy, int skin, float[] origin) {
    }

    /** The rigs and parts of a GLB export. */
    record Saved(List<SavedRig> rigs, List<SavedPart> parts) {
    }

    private SavedAnimation() {
    }
}
