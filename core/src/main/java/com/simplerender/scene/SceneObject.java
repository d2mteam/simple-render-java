package com.simplerender.scene;

import com.simplerender.animation.MeshMotion;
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
 * <p>An object can belong to another one, its parent, which then takes it along when it moves, turns, scales or
 * hides. {@link SceneTree} knows where that puts it in the world.
 *
 * <p>Holds plain CPU data only; the renderer uploads what it needs when the object is drawn.
 *
 * @param id        unique for as long as the program runs
 * @param parent    the id of the object that this one belongs to, or {@link #NO_PARENT}
 * @param transform its place in the parent, or without one, in the world
 */
public record SceneObject(long id, long parent, String name, boolean visible, Transform transform,
        ObjectContent content) {
    public static final long NO_PARENT = 0;
    private static final AtomicLong NEXT_ID = new AtomicLong(1);

    /** An object that belongs to no other. */
    public static SceneObject create(String name, Transform transform, ObjectContent content) {
        return new SceneObject(NEXT_ID.getAndIncrement(), NO_PARENT, name, true, transform, content);
    }

    /**
     * A mesh that does not move by itself.
     *
     * @param matrix places it (column-major), or {@code null} for the origin
     */
    public static SceneObject mesh(String name, MeshData mesh, MaterialData material, float[] matrix) {
        SceneObject object = create(name, Transform.IDENTITY,
                new ObjectContent.Mesh(mesh, material, Matrix4f.identity()));
        return matrix == null ? object : object.withMatrix(matrix);
    }

    /**
     * A mesh that moves as {@code motion} says. Its clips turn and scale it, so the object itself only gets the
     * position.
     *
     * @param matrix places it in its rest pose
     */
    public static SceneObject animated(String name, MeshData mesh, MaterialData material, float[] matrix,
            MeshMotion motion) {
        Vector3f position = new Vector3f(matrix[12], matrix[13], matrix[14]);
        return create(name, Transform.IDENTITY.withPosition(position), new ObjectContent.Mesh(mesh, material,
                withoutTranslation(matrix), motion.withOrigin(position)));
    }

    public static SceneObject light(String name, Transform transform, Light light) {
        return create(name, transform, new ObjectContent.Lamp(light));
    }

    public static SceneObject emitter(String name, Transform transform, EmitterSettings settings) {
        return create(name, transform, new ObjectContent.Emitter(settings));
    }

    /** Nothing by itself: it holds other objects together, see {@link ObjectContent.Empty}. */
    public static SceneObject empty(String name, Transform transform) {
        return create(name, transform, new ObjectContent.Empty());
    }

    /** A second object with the same settings and the same parent. */
    public SceneObject duplicate(String name) {
        return new SceneObject(NEXT_ID.getAndIncrement(), parent, name, visible, transform, content);
    }

    /** Belongs to another object from now on, with the same transform; see also {@link SceneTree#moveTo}. */
    public SceneObject withParent(long parent) {
        return new SceneObject(id, parent, name, visible, transform, content);
    }

    public SceneObject withName(String name) {
        return new SceneObject(id, parent, name, visible, transform, content);
    }

    public SceneObject withVisible(boolean visible) {
        return new SceneObject(id, parent, name, visible, transform, content);
    }

    public SceneObject withTransform(Transform transform) {
        return new SceneObject(id, parent, name, visible, transform, content);
    }

    public SceneObject withContent(ObjectContent content) {
        return new SceneObject(id, parent, name, visible, transform, content);
    }

    /**
     * Placed by a matrix. A {@link Transform} cannot slant things, which happens where a parent is stretched and
     * this object is turned in it; a mesh that keeps still has that in its local matrix, anything else loses it.
     */
    public SceneObject withMatrix(float[] matrix) {
        Transform placed = Transform.of(matrix, transform.rotationDegrees());
        SceneObject result = withTransform(placed);
        if (content instanceof ObjectContent.Mesh mesh && mesh.motion() == null) {
            float[] rest = placed.remainder(matrix);
            if (rest != null) {
                return result.withContent(mesh.withLocalMatrix(Matrix4f.multiply(rest, mesh.localMatrix())));
            }
        }
        return result;
    }

    /** How an animated mesh moves, or {@code null}. */
    public MeshMotion motion() {
        return content instanceof ObjectContent.Mesh mesh ? mesh.motion() : null;
    }

    /** Whether this is a mesh that a clip moves. */
    public boolean isAnimated() {
        return content instanceof ObjectContent.Mesh mesh && mesh.motion() != null && mesh.motion().clip() >= 0;
    }

    /**
     * This object as it looks at a time on the animation clock: an animated mesh is deformed and moved, so that the
     * mesh and its local matrix are those of that moment. Anything else is returned unchanged.
     */
    public SceneObject shownAt(double seconds) {
        if (!isAnimated()) {
            return this;
        }
        ObjectContent.Mesh mesh = (ObjectContent.Mesh) content;
        MeshMotion.Posed posed = mesh.motion().pose(seconds);
        MeshData shown = posed.mesh() == null ? mesh.mesh() : posed.mesh();
        return withContent(new ObjectContent.Mesh(shown, mesh.material(), posed.matrix(), mesh.motion()));
    }

    /**
     * This object with the pose of a time on the animation clock as its ordinary mesh, which does not move any more.
     * It stays where it is.
     */
    public SceneObject stillAt(double seconds) {
        if (motion() == null) {
            return this;
        }
        ObjectContent.Mesh shown = (ObjectContent.Mesh) shownAt(seconds).content;
        float[] matrix = Matrix4f.multiply(transform.matrix(), shown.localMatrix());
        return withContent(new ObjectContent.Mesh(shown.mesh().still(), shown.material(), Matrix4f.identity()))
                .withMatrix(matrix);
    }

    private static float[] withoutTranslation(float[] matrix) {
        float[] result = matrix.clone();
        result[12] = 0.0f;
        result[13] = 0.0f;
        result[14] = 0.0f;
        return result;
    }
}
