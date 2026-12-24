package com.simplerender.importer.gltf;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonSerializer;
import com.simplerender.animation.MeshMotion;
import com.simplerender.asset.HdrImage;
import com.simplerender.asset.MaterialData;
import com.simplerender.asset.MeshData;
import com.simplerender.asset.Shape;
import com.simplerender.importer.gltf.SavedAnimation.SavedPart;
import com.simplerender.importer.gltf.SavedAnimation.SavedRig;
import com.simplerender.math.Transform;
import com.simplerender.particle.EmitterPreset;
import com.simplerender.particle.EmitterSettings;
import com.simplerender.scene.Camera;
import com.simplerender.scene.CameraPose;
import com.simplerender.scene.Environment;
import com.simplerender.scene.Light;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.PostProcessSettings;
import com.simplerender.scene.Project;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.SceneTree;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;
import java.util.function.ToIntFunction;

/**
 * Project files ({@code .srp}). Such a file is a GLB with the visible meshes, as {@link GltfModelExporter} writes
 * them, so other programs can open it. The complete scene is in the {@code extras} of its root object.
 *
 * <p>Settings are written and read as whole records. A value that a file does not have gets its default.
 */
public final class ProjectFile {
    private static final String KEY = "simpleRender";
    private static final int VERSION = 2; // 1 had neither parents nor bones

    private ProjectFile() {
    }

    // ---- Saving -----------------------------------------------------------------------------

    /** Writes the project; an older file is only replaced once the new one is complete. Blocks. */
    public static void save(Project project, Path path) throws IOException {
        GltfModelExporter exporter = new GltfModelExporter();
        Gson gson = gson(image -> exporter.file.addBytes(image.toRadiance(), 0), null);
        SceneTree tree = new SceneTree(project.objects());
        List<Long> ids = project.objects().stream().map(SceneObject::id).toList();
        JsonArray objects = new JsonArray();
        GltfAnimationWriter animations = new GltfAnimationWriter(exporter);
        Map<Integer, JsonObject> animated = new LinkedHashMap<>(); // by the number of the animation writer
        for (SceneObject object : project.objects()) {
            JsonObject json = new JsonObject();
            json.addProperty("name", object.name());
            tree.parent(object).ifPresent(parent -> json.addProperty("parent", ids.indexOf(parent.id())));
            json.addProperty("visible", object.visible());
            json.add("transform", gson.toJsonTree(object.transform()));
            switch (object.content()) {
                case ObjectContent.Mesh content -> {
                    json.add("localMatrix", gson.toJsonTree(content.localMatrix()));
                    json.addProperty("material", exporter.materials.add(content.material()));
                    if (!GltfModelExporter.hasTriangles(object)) {
                        // What it was made from is still kept.
                        json.add("empty", GltfExtras.ofShape(content.mesh().shape(), new float[0]));
                    } else if (content.motion() != null) {
                        // The mesh, its skin and its morph targets are written once, not bent.
                        int[] written = animations.add(object, content, tree.isShown(object), true);
                        animated.put(written[0], json);
                        json.addProperty("mesh", written[1]);
                    } else {
                        json.addProperty("mesh", exporter.addMesh(object.name(), content));
                    }
                    if (content.binding() != null) {
                        json.add("binding", GltfBones.json(content.binding()));
                    }
                }
                case ObjectContent.Lamp lamp -> json.add("light", gson.toJsonTree(lamp.light()));
                case ObjectContent.Emitter emitter -> json.add("emitter", gson.toJsonTree(emitter.settings()));
                case ObjectContent.Bones bones -> json.add("armature", gson.toJsonTree(bones.armature()));
                case ObjectContent.Empty empty -> json.addProperty("group", true);
            }
            objects.add(json);
        }
        exporter.addScene(project.objects().stream().filter(tree::isShown).toList(), animations);

        JsonObject content = new JsonObject();
        if (!animated.isEmpty()) {
            animated.forEach((number, json) -> json.add("motion", gson.toJsonTree(animations.part(number, false))));
            content.add("rigs", gson.toJsonTree(animations.rigs()));
        }
        content.addProperty("version", VERSION);
        content.add("objects", objects);
        content.add("environment", gson.toJsonTree(project.environment()));
        content.add("camera", gson.toJsonTree(project.camera()));
        content.add("postProcess", gson.toJsonTree(project.postProcess()));
        JsonObject extras = new JsonObject();
        extras.add(KEY, content);
        exporter.file.root().add("extras", extras);
        exporter.file.save(path);
    }

    // ---- Loading ----------------------------------------------------------------------------

    /** Reads a project. Blocks. The message of the exception is meant for the user. */
    public static Project load(Path path) throws IOException {
        String name = path.getFileName().toString();
        byte[] bytes = Files.readAllBytes(path);
        ByteBuffer header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if (bytes.length < 4 || header.getInt() != GltfDocument.GLB_MAGIC) {
            throw new IOException(name + " is not a Simple Render project");
        }
        try {
            GltfDocument document = GltfDocument.loadGlb(bytes, path);
            if (!(document.root().get("extras") instanceof JsonObject extras)
                    || !(extras.get(KEY) instanceof JsonObject content)) {
                throw new IOException(name + " is a model, not a project; use \"Open model…\" for it");
            }
            if (content.get("version").getAsInt() > VERSION) {
                throw new IOException(name + " was saved by a newer version of Simple Render; update to open it");
            }
            return read(document, content);
        } catch (RuntimeException e) {
            throw new IOException(name + " is damaged and cannot be opened", e);
        }
    }

    private static Project read(GltfDocument document, JsonObject content) {
        // Written again only to see which values were understood; then no picture needs a place.
        Gson gson = gson(image -> 0, document::bufferViewBytes);
        GltfModelImporter importer = new GltfModelImporter();
        GltfMaterialLoader materials = new GltfMaterialLoader(document);
        Map<Integer, MeshData> meshes = new HashMap<>(); // by the accessor of their indices
        GltfAnimationReader animations = new GltfAnimationReader(document);
        List<GltfAnimationReader.Loaded> rigs = new ArrayList<>(); // parts of a model share one
        for (JsonElement rig : content.has("rigs") ? content.getAsJsonArray("rigs") : new JsonArray()) {
            rigs.add(animations.load(gson.fromJson(rig, SavedRig.class)));
        }
        Map<Long, Long> copies = new HashMap<>();
        List<SceneObject> objects = new ArrayList<>();
        for (JsonElement element : content.getAsJsonArray("objects")) {
            JsonObject json = element.getAsJsonObject();
            ObjectContent what;
            if (json.has("light")) {
                JsonObject light = json.getAsJsonObject("light");
                Light.Type type = gson.fromJson(light.get("type"), Light.Type.class);
                what = new ObjectContent.Lamp(settings(gson, light, Light.defaults(type), Light.class));
            } else if (json.has("emitter")) {
                what = new ObjectContent.Emitter(settings(gson, json.getAsJsonObject("emitter"),
                        EmitterPreset.FIRE.settings(), EmitterSettings.class));
            } else if (json.has("armature")) {
                what = new ObjectContent.Bones(GltfBones.armature(gson, json.getAsJsonObject("armature")));
            } else if (json.has("group")) {
                what = new ObjectContent.Empty();
            } else {
                MeshData data = json.has("mesh")
                        ? mesh(document, importer, json.get("mesh").getAsInt(), meshes)
                        : emptyMesh(json.get("empty"));
                MaterialData material = materials.load(json.get("material").getAsInt(), 1.0f);
                float[] localMatrix = gson.fromJson(json.get("localMatrix"), float[].class);
                require(localMatrix.length == 16);
                MeshMotion motion = null;
                if (json.has("motion")) {
                    SavedPart part = gson.fromJson(json.get("motion"), SavedPart.class);
                    JsonObject primitive = document.object("meshes", json.get("mesh").getAsInt())
                            .getAsJsonArray("primitives").get(0).getAsJsonObject();
                    GltfAnimationReader.Result moving = animations.restore(rigs.get(part.rig()), part, primitive, data,
                            copies.computeIfAbsent(part.copy(), c -> MeshMotion.newCopy()));
                    data = moving.mesh();
                    motion = moving.motion();
                    require(motion != null);
                }
                ObjectContent.Mesh still = new ObjectContent.Mesh(data, material, localMatrix);
                what = json.has("binding") ? still.withBinding(GltfBones.binding(json.get("binding")))
                        : still.withMotion(motion);
            }
            Transform transform = settings(gson, json.getAsJsonObject("transform"), Transform.IDENTITY,
                    Transform.class);
            objects.add(SceneObject.create(json.get("name").getAsString(), transform, what)
                    .withVisible(json.get("visible").getAsBoolean()));
        }
        for (int i = 0; i < objects.size(); i++) {
            int parent = GltfDocument.intOr(content.getAsJsonArray("objects").get(i).getAsJsonObject(), "parent", -1);
            if (parent >= 0) {
                objects.set(i, objects.get(i).withParent(objects.get(parent).id()));
            }
        }
        require(new SceneTree(objects).isComplete());
        Environment environment = settings(gson, content.getAsJsonObject("environment"), Environment.DEFAULT,
                Environment.class);
        CameraPose camera = settings(gson, content.getAsJsonObject("camera"), new Camera().pose(), CameraPose.class);
        PostProcessSettings postProcess = settings(gson, content.getAsJsonObject("postProcess"),
                new PostProcessSettings(), PostProcessSettings.class);
        return new Project(objects, environment, camera, postProcess);
    }

    private static MeshData mesh(GltfDocument document, GltfModelImporter importer, int number,
            Map<Integer, MeshData> known) {
        JsonObject mesh = document.object("meshes", number);
        JsonObject primitive = mesh.getAsJsonArray("primitives").get(0).getAsJsonObject();
        return known.computeIfAbsent(primitive.get("indices").getAsInt(), indices -> {
            GltfModelImporter.ReadPrimitive read = importer.readPrimitive(document, primitive, mesh);
            require(read != null);
            return read.mesh();
        });
    }

    /** A mesh without triangles, which may still have something to edit. */
    private static MeshData emptyMesh(JsonElement kept) {
        Shape shape = kept != null && kept.isJsonObject()
                ? GltfExtras.shape(kept.getAsJsonObject(), new float[0]) : null;
        float[] none = new float[0];
        return shape != null ? shape.toMeshData() : new MeshData(none, none, none, new int[0]);
    }

    /** The saved values on top of the default ones. */
    private static <T> T settings(Gson gson, JsonObject saved, T defaults, Class<T> type) {
        JsonObject values = gson.toJsonTree(defaults).getAsJsonObject();
        List<String> expected = List.copyOf(values.keySet());
        saved.asMap().forEach(values::add);
        T result = gson.fromJson(values, type);
        // A value that means nothing, such as an unknown kind, is read as null and would be missing now.
        require(gson.toJsonTree(result).getAsJsonObject().keySet().containsAll(expected));
        return result;
    }

    /** The picture of an environment is written as the number of the buffer view with its {@code .hdr} file. */
    private static Gson gson(ToIntFunction<HdrImage> store, IntFunction<byte[]> views) {
        JsonSerializer<HdrImage> write = (image, type, context) -> context.serialize(store.applyAsInt(image));
        JsonDeserializer<HdrImage> read = (json, type, context) -> {
            try {
                return HdrImage.read(new ByteArrayInputStream(views.apply(json.getAsInt())));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        };
        return new GsonBuilder()
                .registerTypeAdapter(HdrImage.class, write).registerTypeAdapter(HdrImage.class, read)
                .create();
    }

    private static void require(boolean condition) {
        if (!condition) {
            throw new IllegalArgumentException("The project makes no sense");
        }
    }
}
