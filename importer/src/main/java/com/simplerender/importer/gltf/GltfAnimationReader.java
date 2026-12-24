package com.simplerender.importer.gltf;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.simplerender.animation.Channel;
import com.simplerender.animation.Clip;
import com.simplerender.animation.Deformer;
import com.simplerender.animation.MeshMotion;
import com.simplerender.animation.MorphTarget;
import com.simplerender.animation.Rig;
import com.simplerender.animation.Skin;
import com.simplerender.asset.MeshData;
import com.simplerender.importer.gltf.SavedAnimation.Saved;
import com.simplerender.importer.gltf.SavedAnimation.SavedPart;
import com.simplerender.importer.gltf.SavedAnimation.SavedRig;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.IntStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reads what moves in a glTF file: the nodes and their animations, skins and morph targets. A file whose animation
 * data is damaged still opens, without the damaged part.
 */
final class GltfAnimationReader {
    private static final Logger logger = LoggerFactory.getLogger(GltfAnimationReader.class);

    /**
     * A primitive as it is put into the scene.
     *
     * @param mesh   in its rest pose
     * @param matrix column-major matrix that places it in its rest pose, in the node {@link #holder}, if joints or
     *               clips do that; {@code null} if it is where its own node is
     * @param motion {@code null} if nothing in the file moves it
     */
    record Result(MeshData mesh, float[] matrix, MeshMotion motion) {
    }

    /**
     * A rig as it was read.
     *
     * @param index  the number that each node of the file has in it, or -1
     * @param holder the node of the file that the rig is in, or -1
     */
    record Loaded(Rig rig, int[] index, int holder) {
    }

    private final GltfDocument document;
    private final Loaded whole; // the rig of all nodes; null if they are damaged or the file says otherwise
    private final List<Loaded> saved = new ArrayList<>(); // the rigs that a file from this editor names
    private final Map<Integer, SavedPart> parts = new HashMap<>(); // by the glTF node
    private final Map<Long, Long> copies = new HashMap<>(); // from the numbers in the file to new ones
    private final long copy = MeshMotion.newCopy();

    GltfAnimationReader(GltfDocument document) {
        this.document = document;
        readSaved();
        Loaded read = null;
        if (saved.isEmpty()) {
            try {
                read = readWhole();
            } catch (RuntimeException e) {
                logger.warn("Could not read the nodes of {}; it opens without its animation", document.name(), e);
            }
        }
        whole = read;
    }

    /** What a GLB that this editor exported says about its rigs. */
    private void readSaved() {
        try {
            if (document.root().get("extras") instanceof JsonObject extras
                    && extras.get(GltfExtras.KEY) instanceof JsonObject content
                    && content.get(SavedAnimation.KEY) instanceof JsonObject animation) {
                Saved read = new Gson().fromJson(animation, Saved.class);
                read.rigs().forEach(rig -> saved.add(load(rig)));
                read.parts().forEach(part -> parts.put(part.node(), part));
            }
        } catch (RuntimeException e) {
            logger.warn("What {} says about its animation makes no sense; reading it as any file", document.name(), e);
            saved.clear();
            parts.clear();
        }
    }

    /**
     * Adds skin, morph targets and animation to a primitive of the mesh of a node.
     *
     * @param base    the mesh as stored
     * @param decoded the attributes of a Draco primitive by name, or {@code null}
     */
    Result apply(int nodeIndex, JsonObject primitive, MeshData base, Map<String, float[]> decoded) {
        JsonObject file = document.object("nodes", nodeIndex);
        int skin = GltfDocument.intOr(file, "skin", -1);
        try {
            SavedPart part = parts.get(nodeIndex);
            if (part != null) {
                return bend(saved.get(part.rig()), part.at(), skin, primitive, base, decoded,
                        part.clip(), copies.computeIfAbsent(part.copy(), c -> MeshMotion.newCopy()), Vector3f.ZERO);
            }
            if (whole == null || whole.index()[nodeIndex] < 0) {
                return new Result(base, null, null);
            }
            int firstClip = whole.rig().clips().isEmpty() ? -1 : 0;
            Result result = bend(whole, whole.index()[nodeIndex], skin, primitive, base, decoded,
                    firstClip, copy, Vector3f.ZERO);
            MeshMotion motion = result.motion();
            boolean moves = motion != null && moves(motion.node(), motion.skin(), motion.targets());
            // The joints have placed a skinned mesh, also one that keeps still.
            return moves ? result : new Result(result.mesh(), skin < 0 ? null : result.matrix(), null);
        } catch (RuntimeException e) {
            logger.warn("Could not read how a mesh of {} moves; it does not", document.name(), e);
            return new Result(base, null, null);
        }
    }

    /** The node of the file that the mesh of a node is placed in if joints or clips place it, or -1. */
    int holder(int nodeIndex) {
        SavedPart part = parts.get(nodeIndex);
        return part == null ? -1 : saved.get(part.rig()).holder();
    }

    /** Whether some rig is in this node. */
    boolean isHolder(int nodeIndex) {
        return saved.stream().anyMatch(rig -> rig.holder() == nodeIndex);
    }

    /**
     * A mesh of a project with its motion.
     *
     * @param rig       the rig that {@code part} names
     * @param primitive holds the morph targets and, with a skin, the joints and weights
     */
    Result restore(Loaded rig, SavedPart part, JsonObject primitive, MeshData base, long copy) {
        float[] origin = part.origin();
        return bend(rig, part.at(), part.skin(), primitive, base, null, part.clip(), copy,
                new Vector3f(origin[0], origin[1], origin[2]));
    }

    private Result bend(Loaded loaded, int node, int skinIndex, JsonObject primitive, MeshData base,
            Map<String, float[]> decoded, int clip, long copy, Vector3f origin) {
        Rig rig = loaded.rig();
        if (node < 0 || node >= rig.nodes().size() || clip >= rig.clips().size()) {
            throw new IllegalArgumentException("The mesh names a node or a clip that is not there");
        }
        Skin skin = skinIndex < 0 ? null : readSkin(loaded.index(), skinIndex, primitive, base, decoded);
        List<MorphTarget> targets = readTargets(primitive, base.vertexCount());
        MeshMotion motion = rig.clips().isEmpty() ? null
                : new MeshMotion(rig, node, base, skin, targets, clip, origin, copy);
        Rig.Pose rest = rig.pose(-1, 0);
        MeshData shown = skin == null && targets.isEmpty() ? base
                : Deformer.deform(base, targets, skin, rest, node, null);
        return new Result(shown, skin == null ? rest.matrices()[node] : Matrix4f.identity(), motion);
    }

    /** Whether a channel of some clip changes where the mesh is or what it looks like. */
    private boolean moves(int node, Skin skin, List<MorphTarget> targets) {
        Rig rig = whole.rig();
        boolean[] placing = new boolean[rig.nodes().size()]; // nodes whose place matters
        for (int joint : skin == null ? new int[] { node } : skin.joints()) {
            for (int i = joint; i >= 0; i = rig.nodes().get(i).parent()) {
                placing[i] = true;
            }
        }
        return rig.clips().stream().flatMap(clip -> clip.channels().stream()).anyMatch(channel ->
                channel.path() == Channel.Path.WEIGHTS
                        ? channel.node() == node && !targets.isEmpty()
                        : placing[channel.node()]);
    }

    // ---- Nodes and clips --------------------------------------------------------------------

    /** The rig of all nodes and animations of the file. */
    private Loaded readWhole() {
        JsonArray nodes = GltfDocument.array(document.root(), "nodes");
        int[] parents = parents(nodes);
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < nodes.size(); i++) {
            if (parents[i] < 0) {
                order.add(i);
            }
        }
        for (int next = 0; next < order.size(); next++) {
            int index = order.get(next);
            for (JsonElement child : GltfDocument.array(nodes.get(index).getAsJsonObject(), "children")) {
                if (parents[child.getAsInt()] == index) {
                    order.add(child.getAsInt());
                }
            }
        }
        float[][] weights = order.stream().map(i -> restWeights(nodes.get(i).getAsJsonObject()))
                .toArray(float[][]::new);
        int[] animations = IntStream.range(0, GltfDocument.array(document.root(), "animations").size()).toArray();
        return load(order.stream().mapToInt(i -> i).toArray(), new int[0][], weights, animations, false);
    }

    /** A rig as a file from this editor describes it. */
    Loaded load(SavedRig rig) {
        return load(rig.nodes(), rig.aliases(), rig.weights(), rig.animations(), true);
    }

    private static int[] parents(JsonArray nodes) {
        int[] parents = new int[nodes.size()];
        Arrays.fill(parents, -1);
        for (int i = 0; i < nodes.size(); i++) {
            for (JsonElement child : GltfDocument.array(nodes.get(i).getAsJsonObject(), "children")) {
                parents[child.getAsInt()] = i;
            }
        }
        return parents;
    }

    private Loaded load(int[] order, int[][] aliases, float[][] weights, int[] animations, boolean allClips) {
        JsonArray nodes = GltfDocument.array(document.root(), "nodes");
        int[] parents = parents(nodes);
        int[] index = new int[nodes.size()];
        Arrays.fill(index, -1);
        List<Rig.Node> result = new ArrayList<>();
        for (int i = 0; i < order.length; i++) {
            JsonObject node = nodes.get(order[i]).getAsJsonObject();
            int parent = parents[order[i]] < 0 ? -1 : index[parents[order[i]]];
            index[order[i]] = i;
            result.add(new Rig.Node(node.has("name") ? node.get("name").getAsString() : null, parent,
                    floats(node, "translation", 0, 0, 0),
                    floats(node, "rotation", 0, 0, 0, 1),
                    floats(node, "scale", 1, 1, 1),
                    node.has("matrix") ? floats(node, "matrix") : null,
                    weights[i]));
        }
        int[] targeted = index.clone(); // channels may also name the mesh nodes
        for (int[] alias : aliases) {
            targeted[alias[0]] = alias[1];
        }
        return new Loaded(new Rig(result, readClips(result, targeted, animations, allClips)), index,
                order.length == 0 ? -1 : parents[order[0]]);
    }

    /** The morph weights of the node, or else of its mesh, or else zero for every target. */
    private float[] restWeights(JsonObject node) {
        JsonObject mesh = node.has("mesh") ? document.object("meshes", node.get("mesh").getAsInt()) : null;
        if (mesh == null) {
            return new float[0];
        }
        int count = 0;
        for (JsonElement primitive : GltfDocument.array(mesh, "primitives")) {
            count = Math.max(count, GltfDocument.array(primitive.getAsJsonObject(), "targets").size());
        }
        return Arrays.copyOf(floats(node.has("weights") ? node : mesh, "weights"), count);
    }

    private static float[] floats(JsonObject owner, String name, float... fallback) {
        if (!owner.has(name)) {
            return fallback;
        }
        JsonArray array = owner.getAsJsonArray(name);
        float[] values = new float[array.size()];
        for (int i = 0; i < values.length; i++) {
            values[i] = array.get(i).getAsFloat();
        }
        return values;
    }

    /** @param allClips keeps a clip even without a channel, so that the numbers of the clips stay */
    private List<Clip> readClips(List<Rig.Node> nodes, int[] index, int[] numbers, boolean allClips) {
        List<Clip> clips = new ArrayList<>();
        JsonArray animations = GltfDocument.array(document.root(), "animations");
        for (int i : numbers) {
            try {
                JsonObject animation = animations.get(i).getAsJsonObject();
                Map<List<Object>, Channel> channels = new LinkedHashMap<>(); // one for each node and property
                for (JsonElement channel : GltfDocument.array(animation, "channels")) {
                    Channel read = readChannel(animation, channel.getAsJsonObject(), nodes, index);
                    if (read != null) {
                        channels.putIfAbsent(List.of(read.node(), read.path()), read);
                    }
                }
                String name = animation.has("name") ? animation.get("name").getAsString() : "Clip " + (i + 1);
                if (allClips || !channels.isEmpty()) {
                    clips.add(new Clip(name, List.copyOf(channels.values())));
                }
            } catch (RuntimeException e) {
                logger.warn("Leaving out animation {} of {}, which is damaged", i + 1, document.name(), e);
            }
        }
        return clips;
    }

    /** {@code null} for a channel that moves nothing this program knows. */
    private Channel readChannel(JsonObject animation, JsonObject channel, List<Rig.Node> nodes, int[] index) {
        JsonObject target = channel.getAsJsonObject("target");
        if (!target.has("node")) {
            return null; // an extension says what it moves
        }
        int node = index[target.get("node").getAsInt()];
        if (node < 0) {
            return null; // not a node of this rig
        }
        Channel.Path path = switch (target.get("path").getAsString()) {
            case "translation" -> Channel.Path.TRANSLATION;
            case "rotation" -> Channel.Path.ROTATION;
            case "scale" -> Channel.Path.SCALE;
            case "weights" -> Channel.Path.WEIGHTS;
            default -> null;
        };
        if (path == null || path != Channel.Path.WEIGHTS && nodes.get(node).matrix() != null) {
            return null; // glTF does not allow to animate a node with a matrix
        }
        JsonObject sampler = GltfDocument.array(animation, "samplers").get(channel.get("sampler").getAsInt())
                .getAsJsonObject();
        Channel.Interpolation interpolation = sampler.has("interpolation")
                ? Channel.Interpolation.valueOf(sampler.get("interpolation").getAsString().toUpperCase(Locale.ROOT))
                : Channel.Interpolation.LINEAR;
        int width = switch (path) {
            case ROTATION -> 4;
            case WEIGHTS -> nodes.get(node).weights().length;
            default -> 3;
        };
        if (width == 0) {
            return null; // weights for a mesh without targets
        }
        float[] times = document.readFloats(sampler.get("input").getAsInt(), 1);
        int output = sampler.get("output").getAsInt();
        float[] values = document.readFloats(output,
                GltfDocument.componentCount(document.object("accessors", output)));
        int perKey = interpolation == Channel.Interpolation.CUBICSPLINE ? 3 : 1;
        if (times.length == 0 || values.length != times.length * width * perKey) {
            throw new IllegalArgumentException(
                    "A sampler has " + values.length + " numbers for " + times.length + " keys");
        }
        for (int i = 0; i < times.length; i++) {
            if (!Float.isFinite(times[i]) || i > 0 && times[i] < times[i - 1]) {
                throw new IllegalArgumentException("The key times are not in order");
            }
        }
        return new Channel(node, path, interpolation, times, values);
    }

    // ---- Skin and morph targets -------------------------------------------------------------

    /** {@code null} if the primitive has no joints and weights. */
    private Skin readSkin(int[] rigIndex, int index, JsonObject primitive, MeshData mesh,
            Map<String, float[]> decoded) {
        int vertexCount = mesh.vertexCount();
        List<float[]> jointSets = new ArrayList<>();
        List<float[]> weightSets = new ArrayList<>();
        for (int set = 0; ; set++) {
            float[] joints = attribute(primitive, "JOINTS_" + set, decoded);
            float[] weights = attribute(primitive, "WEIGHTS_" + set, decoded);
            if (joints == null || weights == null) {
                break;
            }
            if (joints.length != vertexCount * 4 || weights.length != vertexCount * 4) {
                throw new IllegalArgumentException("Joints and weights do not fit the vertices");
            }
            jointSets.add(joints);
            weightSets.add(weights);
        }
        if (jointSets.isEmpty()) {
            return null;
        }

        JsonObject skin = document.object("skins", index);
        JsonArray nodes = skin.getAsJsonArray("joints");
        int[] joints = new int[nodes.size()];
        float[][] inverseBind = new float[nodes.size()][];
        float[] matrices = skin.has("inverseBindMatrices")
                ? document.readFloats(skin.get("inverseBindMatrices").getAsInt(), 16) : null;
        for (int j = 0; j < joints.length; j++) {
            joints[j] = rigIndex[nodes.get(j).getAsInt()];
            if (joints[j] < 0) {
                throw new IllegalArgumentException("A joint is not a node of the model");
            }
            inverseBind[j] = matrices == null ? Matrix4f.identity()
                    : Arrays.copyOfRange(matrices, j * 16, j * 16 + 16);
        }

        int perVertex = jointSets.size() * 4;
        int[] vertexJoints = new int[vertexCount * perVertex];
        float[] weights = new float[vertexCount * perVertex];
        for (int v = 0; v < vertexCount; v++) {
            int start = v * perVertex;
            float sum = 0;
            for (int k = 0; k < perVertex; k++) {
                float weight = Math.max(weightSets.get(k / 4)[v * 4 + k % 4], 0);
                if (weight > 0) {
                    vertexJoints[start + k] = (int) jointSets.get(k / 4)[v * 4 + k % 4];
                    if (vertexJoints[start + k] < 0 || vertexJoints[start + k] >= joints.length) {
                        throw new IllegalArgumentException("A vertex names a joint that the skin does not have");
                    }
                    weights[start + k] = weight;
                    sum += weight;
                }
            }
            if (sum > 0 && Math.abs(sum - 1) < 1e-6f) {
                continue; // as good as it gets; dividing again would only change the last digit
            }
            if (sum > 0) {
                for (int k = start; k < start + perVertex; k++) {
                    weights[k] /= sum;
                }
            } else {
                weights[start] = 1; // a vertex without weights follows the first joint
            }
        }
        return new Skin(joints, inverseBind, vertexJoints, weights);
    }

    private float[] attribute(JsonObject primitive, String name, Map<String, float[]> decoded) {
        if (decoded != null && decoded.containsKey(name)) {
            return decoded.get(name);
        }
        JsonObject attributes = primitive.getAsJsonObject("attributes");
        return attributes.has(name) ? document.readFloats(attributes.get(name).getAsInt(), 4) : null;
    }

    private List<MorphTarget> readTargets(JsonObject primitive, int vertexCount) {
        List<MorphTarget> targets = new ArrayList<>();
        for (JsonElement element : GltfDocument.array(primitive, "targets")) {
            JsonObject target = element.getAsJsonObject();
            targets.add(new MorphTarget(differences(target, "POSITION", vertexCount),
                    differences(target, "NORMAL", vertexCount), differences(target, "TANGENT", vertexCount)));
        }
        return targets;
    }

    private float[] differences(JsonObject target, String name, int vertexCount) {
        if (!target.has(name)) {
            return null;
        }
        float[] values = document.readFloats(target.get(name).getAsInt(), 3);
        if (values.length != vertexCount * 3) {
            throw new IllegalArgumentException("A morph target does not fit the vertices");
        }
        return values;
    }
}
