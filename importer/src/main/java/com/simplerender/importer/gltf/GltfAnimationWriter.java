package com.simplerender.importer.gltf;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.simplerender.animation.Channel;
import com.simplerender.animation.Clip;
import com.simplerender.animation.MeshMotion;
import com.simplerender.animation.MorphTarget;
import com.simplerender.animation.Rig;
import com.simplerender.animation.Skin;
import com.simplerender.importer.gltf.SavedAnimation.SavedPart;
import com.simplerender.importer.gltf.SavedAnimation.SavedRig;
import com.simplerender.math.Matrix4f;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.SceneObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * Writes animated objects the way glTF has them: nodes, skins, morph targets and one animation for each clip.
 *
 * <p>Each rig is written below a node that places it as its objects are placed; parts that were moved away from the
 * others, or belong to another object, get a copy of the nodes with their own placement. {@link #finish} must be
 * called after the last object.
 */
final class GltfAnimationWriter {
    /** A copy of the nodes of a rig, at one placement. */
    private static final class Nodes {
        final Rig rig;
        final long parent; // the object that they are in, or SceneObject.NO_PARENT
        final float[] placement;
        int root;
        int[] numbers; // of each node of the rig
        final List<int[]> morphed = new ArrayList<>(); // mesh nodes with morph targets: {number, rig node}
        boolean shown;

        Nodes(Rig rig, long parent, float[] placement) {
            this.rig = rig;
            this.parent = parent;
            this.placement = placement;
        }
    }

    private record Part(Nodes nodes, int node, MeshMotion motion, int skin) {
    }

    private final GltfModelExporter exporter;
    private final GltfWriter file;
    private final Map<Rig, List<Nodes>> rigs = new LinkedHashMap<>(); // rigs compare by identity
    private final Map<List<Object>, Integer> meshes = new HashMap<>();
    private final Map<List<Object>, JsonObject> attributes = new HashMap<>();
    private final Map<List<Object>, Integer> skins = new HashMap<>();
    private final Map<float[][], Integer> inverseBinds = new HashMap<>(); // arrays compare by identity
    private final Map<float[], Integer> accessors = new IdentityHashMap<>();
    private final Map<Rig, int[]> animations = new LinkedHashMap<>();
    private final List<Part> parts = new ArrayList<>();
    private final List<Integer> skinnedNodes = new ArrayList<>();

    GltfAnimationWriter(GltfModelExporter exporter) {
        this.exporter = exporter;
        this.file = exporter.file;
    }

    /**
     * Writes an animated object.
     *
     * @param shown    whether other programs see it
     * @param forFirst whether its skin is also needed for the first copy of the nodes, see {@link #part}
     * @return its number for {@link #part}, and the number of its glTF mesh
     */
    int[] add(SceneObject object, ObjectContent.Mesh content, boolean shown, boolean forFirst) {
        MeshMotion motion = content.motion();
        Nodes nodes = nodesFor(motion.rig(), object, motion);
        int mesh = mesh(object.name(), content);
        int width = motion.rig().nodes().get(motion.node()).weights().length;
        boolean morphs = width > 0 && !motion.targets().isEmpty();
        int node = -1;
        // A hidden object only needs a node if morph weights have to move it.
        if (shown || morphs) {
            JsonObject json = new JsonObject();
            json.addProperty("name", object.name());
            json.addProperty("mesh", mesh);
            if (motion.skin() != null) {
                json.addProperty("skin", skin(nodes, motion.skin()));
            }
            if (morphs) {
                json.add("weights", numbers(motion.rig().nodes().get(motion.node()).weights()));
            }
            node = file.add("nodes", json);
            if (morphs) {
                nodes.morphed.add(new int[] { node, motion.node() });
            }
        }
        if (shown) {
            nodes.shown = true;
            if (motion.skin() != null) {
                skinnedNodes.add(node);
            } else {
                file.addChild(nodes.numbers[motion.node()], node);
            }
        }
        int skin = forFirst && motion.skin() != null ? skin(rigs.get(motion.rig()).getFirst(), motion.skin()) : -1;
        parts.add(new Part(nodes, node, motion, skin));
        return new int[] { parts.size() - 1, mesh };
    }

    /**
     * Writes a mesh with a skin whose node is written elsewhere, and that no clip moves.
     *
     * @return the numbers of its glTF mesh and of its skin
     */
    int[] addSkinned(SceneObject object, ObjectContent.Mesh content) {
        Nodes nodes = nodesFor(content.motion().rig(), object, content.motion());
        nodes.shown = true;
        return new int[] { mesh(object.name(), content), skin(nodes, content.motion().skin()) };
    }

    /**
     * Writes the animations.
     *
     * @param place gets the id of an object, or {@link SceneObject#NO_PARENT}, and a node that belongs in it
     */
    void finish(BiConsumer<Long, Integer> place) {
        // glTF places a skinned mesh by its joints alone.
        skinnedNodes.forEach(node -> place.accept(SceneObject.NO_PARENT, node));
        rigs.forEach((rig, copies) -> {
            int[] written = new int[rig.clips().size()];
            for (int i = 0; i < written.length; i++) {
                written[i] = animation(rig.clips().get(i), copies);
            }
            animations.put(rig, written);
            copies.stream().filter(nodes -> nodes.shown).forEach(nodes -> place.accept(nodes.parent, nodes.root));
        });
    }

    // ---- What the extras need ---------------------------------------------------------------

    /** One {@link SavedRig} for each rig, without the placement: a project has that in its objects. */
    List<SavedRig> rigs() {
        List<SavedRig> saved = new ArrayList<>();
        rigs.forEach((rig, copies) -> {
            List<int[]> aliases = copies.stream().flatMap(nodes -> nodes.morphed.stream()).toList();
            saved.add(new SavedRig(copies.getFirst().numbers, aliases.toArray(int[][]::new), weights(rig, 0),
                    animations.get(rig)));
        });
        return saved;
    }

    /** One {@link SavedRig} for each copy of the nodes, with the node that places it, as a GLB export needs. */
    List<SavedRig> placedRigs() {
        List<SavedRig> saved = new ArrayList<>();
        rigs.forEach((rig, copies) -> copies.forEach(nodes -> {
            int[] withRoot = new int[nodes.numbers.length + 1];
            withRoot[0] = nodes.root;
            System.arraycopy(nodes.numbers, 0, withRoot, 1, nodes.numbers.length);
            int[][] aliases = nodes.morphed.stream().map(alias -> new int[] { alias[0], alias[1] + 1 })
                    .toArray(int[][]::new);
            saved.add(new SavedRig(withRoot, aliases, weights(rig, 1), animations.get(rig)));
        }));
        return saved;
    }

    /**
     * How the object with this number moves.
     *
     * @param placed whether the rig is one of {@link #placedRigs}
     */
    SavedPart part(int number, boolean placed) {
        Part part = parts.get(number);
        int rig = 0;
        for (Map.Entry<Rig, List<Nodes>> entry : rigs.entrySet()) {
            if (entry.getKey() == part.nodes.rig) {
                rig += placed ? entry.getValue().indexOf(part.nodes) : 0;
                break;
            }
            rig += placed ? entry.getValue().size() : 1;
        }
        MeshMotion motion = part.motion;
        float[] origin = { motion.origin().x(), motion.origin().y(), motion.origin().z() };
        return new SavedPart(part.node, rig, motion.node() + (placed ? 1 : 0), motion.clip(), motion.copy(),
                part.skin, placed ? null : origin);
    }

    private static float[][] weights(Rig rig, int before) {
        float[][] weights = new float[rig.nodes().size() + before][];
        for (int i = 0; i < weights.length; i++) {
            weights[i] = i < before ? new float[0] : rig.nodes().get(i - before).weights();
        }
        return weights;
    }

    // ---- Nodes ------------------------------------------------------------------------------

    private Nodes nodesFor(Rig rig, SceneObject object, MeshMotion motion) {
        float[] back = Matrix4f.identity();
        back[12] = -motion.origin().x();
        back[13] = -motion.origin().y();
        back[14] = -motion.origin().z();
        float[] placement = Matrix4f.multiply(object.transform().matrix(), back);
        List<Nodes> copies = rigs.computeIfAbsent(rig, r -> new ArrayList<>());
        for (Nodes nodes : copies) {
            if (nodes.parent == object.parent() && same(nodes.placement, placement)) {
                return nodes;
            }
        }
        Nodes nodes = new Nodes(rig, object.parent(), placement);
        write(nodes);
        copies.add(nodes);
        return nodes;
    }

    /** Parts that were imported together differ only by rounding. */
    private static boolean same(float[] a, float[] b) {
        for (int i = 0; i < a.length; i++) {
            if (Math.abs(a[i] - b[i]) > 1e-5f * Math.max(1, Math.abs(a[i]))) {
                return false;
            }
        }
        return true;
    }

    private void write(Nodes nodes) {
        JsonObject root = new JsonObject();
        root.addProperty("name", "placement");
        root.add("matrix", numbers(nodes.placement));
        nodes.root = file.add("nodes", root);
        nodes.numbers = new int[nodes.rig.nodes().size()];
        for (int i = 0; i < nodes.numbers.length; i++) {
            Rig.Node node = nodes.rig.nodes().get(i);
            JsonObject json = new JsonObject();
            if (node.name() != null) {
                json.addProperty("name", node.name());
            }
            if (node.matrix() != null) {
                json.add("matrix", numbers(node.matrix()));
            } else {
                json.add("translation", numbers(node.translation()));
                json.add("rotation", numbers(node.rotation()));
                json.add("scale", numbers(node.scale()));
            }
            nodes.numbers[i] = file.add("nodes", json);
            file.addChild(node.parent() < 0 ? nodes.root : nodes.numbers[node.parent()], nodes.numbers[i]);
        }
    }

    private static JsonArray numbers(float[] values) {
        JsonArray array = new JsonArray();
        for (float value : values) {
            array.add(value);
        }
        return array;
    }

    // ---- Meshes and skins -------------------------------------------------------------------

    /** The mesh as it is stored: not bent, with what bends it. */
    private int mesh(String name, ObjectContent.Mesh content) {
        MeshMotion motion = content.motion();
        Object joints = motion.skin() == null ? "" : motion.skin().vertexJoints();
        int width = motion.targets().isEmpty() ? 0 : motion.rig().nodes().get(motion.node()).weights().length;
        return meshes.computeIfAbsent(List.of(motion.base(), content.material(), joints, motion.targets(), width),
                key -> {
                    JsonObject primitive = exporter.primitive(motion.base(), content.material());
                    if (motion.skin() != null) {
                        primitive.add("attributes", attributes.computeIfAbsent(List.of(motion.base(), joints),
                                k -> skinned(primitive.getAsJsonObject("attributes"), motion.skin())));
                    }
                    if (width > 0) {
                        primitive.add("targets", targets(motion.targets(), width, motion.base().vertexCount()));
                    }
                    return exporter.addMesh(name, motion.base(), primitive);
                });
    }

    /** {@code plain} with the joints and weights, four of each in one attribute. */
    private JsonObject skinned(JsonObject plain, Skin skin) {
        JsonObject all = plain.deepCopy();
        int vertexCount = file.root().getAsJsonArray("accessors").get(plain.get("POSITION").getAsInt())
                .getAsJsonObject().get("count").getAsInt();
        int perVertex = skin.weights().length / vertexCount;
        for (int set = 0; set * 4 < perVertex; set++) {
            int[] joints = new int[vertexCount * 4];
            float[] weights = new float[vertexCount * 4];
            for (int v = 0; v < vertexCount; v++) {
                for (int k = 0; k < 4 && set * 4 + k < perVertex; k++) {
                    joints[v * 4 + k] = skin.vertexJoints()[v * perVertex + set * 4 + k];
                    weights[v * 4 + k] = skin.weights()[v * perVertex + set * 4 + k];
                }
            }
            all.addProperty("JOINTS_" + set, file.addShorts(joints));
            all.addProperty("WEIGHTS_" + set, file.addFloats(weights, 4));
        }
        return all;
    }

    /** Every primitive needs as many targets as its node has weights; missing ones change nothing. */
    private JsonArray targets(List<MorphTarget> targets, int width, int vertexCount) {
        JsonArray array = new JsonArray();
        for (int i = 0; i < width; i++) {
            MorphTarget target = i < targets.size() ? targets.get(i)
                    : new MorphTarget(new float[vertexCount * 3], null, null);
            JsonObject json = new JsonObject();
            if (target.positions() != null) {
                json.addProperty("POSITION", accessors.computeIfAbsent(target.positions(), file::addPositions));
            }
            if (target.normals() != null) {
                json.addProperty("NORMAL",
                        accessors.computeIfAbsent(target.normals(), v -> file.addFloats(v, 3)));
            }
            if (target.tangents() != null) {
                json.addProperty("TANGENT",
                        accessors.computeIfAbsent(target.tangents(), v -> file.addFloats(v, 3)));
            }
            array.add(json);
        }
        return array;
    }

    private int skin(Nodes nodes, Skin skin) {
        return skins.computeIfAbsent(List.of(nodes.root, skin), key -> {
            JsonObject json = new JsonObject();
            json.addProperty("inverseBindMatrices", inverseBinds.computeIfAbsent(skin.inverseBind(), matrices -> {
                float[] all = new float[matrices.length * 16];
                for (int i = 0; i < matrices.length; i++) {
                    System.arraycopy(matrices[i], 0, all, i * 16, 16);
                }
                return file.addData(all, 16, false);
            }));
            JsonArray joints = new JsonArray();
            for (int joint : skin.joints()) {
                joints.add(nodes.numbers[joint]);
            }
            json.add("joints", joints);
            return file.add("skins", json);
        });
    }

    // ---- Animations -------------------------------------------------------------------------

    private int animation(Clip clip, List<Nodes> copies) {
        JsonArray samplers = new JsonArray();
        JsonArray channels = new JsonArray();
        for (Channel channel : clip.channels()) {
            List<Integer> targets = new ArrayList<>();
            for (Nodes nodes : copies) {
                if (channel.path() == Channel.Path.WEIGHTS) {
                    nodes.morphed.stream().filter(alias -> alias[1] == channel.node())
                            .forEach(alias -> targets.add(alias[0]));
                } else {
                    targets.add(nodes.numbers[channel.node()]);
                }
            }
            if (!targets.isEmpty()) {
                targets.forEach(node -> channels.add(channel(samplers.size(), node, channel.path())));
                samplers.add(sampler(channel.times(), channel.values(),
                        channel.path() == Channel.Path.WEIGHTS ? 1 : channel.width(), channel.interpolation()));
            }
        }
        if (channels.isEmpty()) {
            // The clip only moved what is not saved. It keeps its place with a channel for a node nobody uses.
            channels.add(channel(0, file.add("nodes", new JsonObject()), Channel.Path.TRANSLATION));
            samplers.add(sampler(new float[] { 0 }, new float[3], 3, Channel.Interpolation.LINEAR));
        }
        JsonObject json = new JsonObject();
        json.addProperty("name", clip.name());
        json.add("channels", channels);
        json.add("samplers", samplers);
        return file.add("animations", json);
    }

    private static JsonObject channel(int sampler, int node, Channel.Path path) {
        JsonObject target = new JsonObject();
        target.addProperty("node", node);
        target.addProperty("path", path.name().toLowerCase(Locale.ROOT));
        JsonObject channel = new JsonObject();
        channel.addProperty("sampler", sampler);
        channel.add("target", target);
        return channel;
    }

    private JsonObject sampler(float[] times, float[] values, int size, Channel.Interpolation interpolation) {
        JsonObject sampler = new JsonObject();
        sampler.addProperty("input", accessors.computeIfAbsent(times, t -> file.addData(t, 1, true)));
        sampler.addProperty("output", accessors.computeIfAbsent(values, v -> file.addData(v, size, false)));
        sampler.addProperty("interpolation", interpolation.name());
        return sampler;
    }
}
