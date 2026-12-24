package com.simplerender.animation;

import com.simplerender.math.Matrix4f;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;

/**
 * The nodes of a model file and its animations. All meshes of a model share one rig, so the places of the nodes are
 * computed once for all of them. Thread-safe.
 */
public final class Rig {

    /**
     * A node at rest. The arrays must not be changed.
     *
     * @param name     the name in the file, or {@code null}
     * @param parent   index of the parent, which comes before this node, or -1
     * @param rotation quaternion (x, y, z, w)
     * @param matrix   replaces translation, rotation and scale if it is not {@code null}; such a node does not move
     * @param weights  of the morph targets of the node's mesh; empty without targets
     */
    public record Node(String name, int parent, float[] translation, float[] rotation, float[] scale, float[] matrix,
            float[] weights) {
    }

    /** The nodes at one moment: their matrices from the root of the file and their morph weights. */
    public record Pose(float[][] matrices, float[][] weights) {
    }

    private record Computed(float time, Pose pose) {
    }

    private final List<Node> nodes;
    private final List<Clip> clips;
    private final Map<Integer, Computed> latest = new HashMap<>(); // by clip

    public Rig(List<Node> nodes, List<Clip> clips) {
        this.nodes = List.copyOf(nodes);
        this.clips = List.copyOf(clips);
    }

    public List<Node> nodes() {
        return nodes;
    }

    public List<Clip> clips() {
        return clips;
    }

    /** The clip with this name, or else with this number, counted from 1. */
    public OptionalInt clipIndex(String nameOrNumber) {
        for (int i = 0; i < clips.size(); i++) {
            if (clips.get(i).name().equalsIgnoreCase(nameOrNumber)) {
                return OptionalInt.of(i);
            }
        }
        try {
            int number = Integer.parseInt(nameOrNumber.trim());
            return number >= 1 && number <= clips.size() ? OptionalInt.of(number - 1) : OptionalInt.empty();
        } catch (NumberFormatException e) {
            return OptionalInt.empty();
        }
    }

    /**
     * The nodes at a time on the clock.
     *
     * @param clip index in {@link #clips()}, or -1 for the rest pose
     */
    public synchronized Pose pose(int clip, double seconds) {
        float time = clip < 0 ? 0 : clips.get(clip).localTime(seconds);
        Computed computed = latest.get(clip);
        if (computed == null || computed.time() != time) {
            computed = new Computed(time, compute(clip < 0 ? List.of() : clips.get(clip).channels(), time));
            latest.put(clip, computed);
        }
        return computed.pose();
    }

    private Pose compute(List<Channel> channels, float time) {
        float[][][] moved = new float[Channel.Path.values().length][nodes.size()][];
        for (Channel channel : channels) {
            moved[channel.path().ordinal()][channel.node()] = channel.sample(time);
        }
        float[][] matrices = new float[nodes.size()][];
        float[][] weights = new float[nodes.size()][];
        for (int i = 0; i < nodes.size(); i++) {
            Node node = nodes.get(i);
            float[] local = node.matrix() != null ? node.matrix() : Matrix4f.fromQuaternion(
                    valueOr(moved[Channel.Path.TRANSLATION.ordinal()][i], node.translation()),
                    valueOr(moved[Channel.Path.ROTATION.ordinal()][i], node.rotation()),
                    valueOr(moved[Channel.Path.SCALE.ordinal()][i], node.scale()));
            matrices[i] = node.parent() < 0 ? local : Matrix4f.multiply(matrices[node.parent()], local);
            weights[i] = valueOr(moved[Channel.Path.WEIGHTS.ordinal()][i], node.weights());
        }
        return new Pose(matrices, weights);
    }

    private static float[] valueOr(float[] value, float[] rest) {
        return value != null ? value : rest;
    }
}
