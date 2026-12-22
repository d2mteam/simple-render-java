package com.simplerender.scene;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.MeshData;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import com.simplerender.particle.EmitterSettings;
import java.util.concurrent.atomic.AtomicLong;

/**
 * One thing in the scene. Immutable: to edit an object, make a changed copy with a
 * {@code with...} method and hand it to {@link Scene#replace}. Copies keep the {@code id}, so
 * undo is just replacing the new version with the old one.
 *
 * <p>Holds plain CPU data only; the renderer uploads what it needs when the object is drawn.
 *
 * @param id unique for as long as the program runs
 */
public record SceneObject(long id, String name, boolean visible, Transform transform, ObjectContent content) {
    private static final AtomicLong NEXT_ID = new AtomicLong(1);

    public static SceneObject create(String name, Transform transform, ObjectContent content) {
        return new SceneObject(NEXT_ID.getAndIncrement(), name, true, transform, content);
    }

    /**
     * A mesh from a model file. The object is placed at the position stored in the file, so it
     * turns and scales around its own origin.
     *
     * @param importedMatrix the object's transform from the model file, or {@code null}
     */
    public static SceneObject mesh(String name, MeshData mesh, MaterialData material, float[] importedMatrix) {
        float[] local = importedMatrix == null ? Matrix4f.identity() : importedMatrix.clone();
        Vector3f position = new Vector3f(local[12], local[13], local[14]);
        local[12] = 0.0f;
        local[13] = 0.0f;
        local[14] = 0.0f;
        return create(name, Transform.IDENTITY.withPosition(position), new ObjectContent.Mesh(mesh, material, local));
    }

    public static SceneObject light(String name, Transform transform, Light light) {
        return create(name, transform, new ObjectContent.Lamp(light));
    }

    public static SceneObject emitter(String name, Transform transform, EmitterSettings settings) {
        return create(name, transform, new ObjectContent.Emitter(settings));
    }

    /** A second object with the same settings. */
    public SceneObject duplicate(String name) {
        return new SceneObject(NEXT_ID.getAndIncrement(), name, visible, transform, content);
    }

    public SceneObject withName(String name) {
        return new SceneObject(id, name, visible, transform, content);
    }

    public SceneObject withVisible(boolean visible) {
        return new SceneObject(id, name, visible, transform, content);
    }

    public SceneObject withTransform(Transform transform) {
        return new SceneObject(id, name, visible, transform, content);
    }

    public SceneObject withContent(ObjectContent content) {
        return new SceneObject(id, name, visible, transform, content);
    }

    /** Column-major matrix from the object's (or mesh's) local space to the world. */
    public float[] modelMatrix() {
        float[] matrix = transform.matrix();
        return content instanceof ObjectContent.Mesh mesh ? Matrix4f.multiply(matrix, mesh.localMatrix()) : matrix;
    }
}
