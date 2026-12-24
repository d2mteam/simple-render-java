package com.simplerender.importer.gltf;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.simplerender.animation.Armature;
import com.simplerender.animation.Binding;
import com.simplerender.animation.Bone;
import com.simplerender.animation.MeshMotion;
import com.simplerender.animation.Rig;
import com.simplerender.asset.MaterialData;
import com.simplerender.asset.MeshData;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Transform;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.PlacedObject;
import com.simplerender.scene.SceneObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Armatures and the meshes that they bend. For other programs these are joints and skins, in the present pose. What
 * those cannot say, such as where a bone ends, is in the extras of the nodes, which only count in files from here.
 */
final class GltfBones {
    private static final String ARMATURE = "armature";
    private static final String BINDING = "binding";
    private static final String LOCAL_MATRIX = "localMatrix";

    /** A {@link Binding} as it is written. */
    private record SavedBinding(float[] place, int bone) {
    }

    private final GltfAnimationWriter animations;
    private final Map<Long, Rig> rigs = new HashMap<>(); // by the id of the object with the bones

    /** @param animations writes the joints and skins */
    GltfBones(GltfAnimationWriter animations) {
        this.animations = animations;
    }

    // ---- Writing ----------------------------------------------------------------------------

    static void keep(JsonObject node, Armature armature) {
        GltfExtras.keep(node, ARMATURE, new Gson().toJsonTree(armature));
    }

    /** Writes a mesh that is bound to bones, with its skin, and lets a node show it. */
    void addBound(PlacedObject object, JsonObject node) {
        ObjectContent.Mesh content = (ObjectContent.Mesh) object.content();
        Armature armature = ((ObjectContent.Bones) object.bones().content()).armature();
        // The same mesh, as if it had come from a file: moved by the nodes of a rig, which is where the bones are.
        MeshMotion motion = new MeshMotion(rigs.computeIfAbsent(object.bones().id(), id -> rig(armature)), 0,
                content.mesh(), content.binding().skin(content.mesh(), armature, object.matrixInBones()), List.of(),
                -1, Vector3f.ZERO, 0);
        int[] written = animations.addSkinned(object.object().withParent(object.bones().id())
                .withTransform(Transform.IDENTITY), content.withMotion(motion));
        node.addProperty("mesh", written[0]);
        node.addProperty("skin", written[1]);
        GltfExtras.keep(node, BINDING, json(content.binding()));
        GltfExtras.keep(node, LOCAL_MATRIX, new Gson().toJsonTree(content.localMatrix()));
    }

    static JsonElement json(Binding binding) {
        return new Gson().toJsonTree(new SavedBinding(binding.placeAtBinding(), binding.bone()));
    }

    /** A node for each bone, which rests where the pose has put it. */
    private static Rig rig(Armature armature) {
        Map<Integer, Integer> numbers = new HashMap<>();
        List<Rig.Node> nodes = new ArrayList<>();
        for (Bone bone : armature.bones()) {
            Vector3f from = armature.find(bone.parent()).map(Bone::head).orElse(Vector3f.ZERO);
            float[] matrix = Matrix4f.multiply(
                    Transform.IDENTITY.withPosition(bone.head().subtract(from)).matrix(), bone.pose().matrix());
            numbers.put(bone.id(), nodes.size());
            nodes.add(new Rig.Node(bone.name(), numbers.getOrDefault(bone.parent(), -1), null, null, null, matrix,
                    new float[0]));
        }
        return new Rig(nodes, List.of());
    }

    // ---- Reading ----------------------------------------------------------------------------

    /** The bones that were kept with a node, or {@code null}. */
    static ObjectContent.Bones bones(JsonObject node) {
        JsonObject kept = GltfExtras.kept(node);
        return kept.has(ARMATURE)
                ? new ObjectContent.Bones(armature(new Gson(), kept.getAsJsonObject(ARMATURE))) : null;
    }

    static Armature armature(Gson gson, JsonObject json) {
        Armature armature = gson.fromJson(json, Armature.class);
        for (Bone bone : armature.bones()) {
            if (bone.name() == null || bone.head() == null || bone.tail() == null || bone.pose() == null
                    || bone.pose().position() == null || bone.pose().rotationDegrees() == null
                    || bone.pose().scale() == null) {
                throw new IllegalArgumentException("A bone is incomplete");
            }
        }
        return armature;
    }

    static boolean isBound(JsonObject node) {
        return GltfExtras.kept(node).has(BINDING);
    }

    /** The mesh of a node for which {@link #isBound} holds, not bent, but bound as it was. */
    static ObjectContent.Mesh bound(JsonObject node, MeshData mesh, MaterialData material) {
        JsonObject kept = GltfExtras.kept(node);
        float[] localMatrix = new Gson().fromJson(kept.get(LOCAL_MATRIX), float[].class);
        return new ObjectContent.Mesh(mesh, material, localMatrix).withBinding(binding(kept.get(BINDING)));
    }

    static Binding binding(JsonElement json) {
        SavedBinding saved = new Gson().fromJson(json, SavedBinding.class);
        if (saved.place().length != 16) {
            throw new IllegalArgumentException("The place of a mesh is incomplete");
        }
        return new Binding(saved.place(), saved.bone());
    }
}
