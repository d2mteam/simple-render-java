package com.simplerender.scene;

import com.simplerender.animation.Armature;
import com.simplerender.animation.Binding;
import com.simplerender.asset.MeshData;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;

/**
 * An object with its place in the world, which also depends on what it belongs to. See {@link SceneTree}.
 *
 * @param world column-major matrix from the space of the object to the world
 * @param bones the armature that bends this object, if it is a mesh bound to one, or {@code null}
 */
public record PlacedObject(SceneObject object, float[] world, PlacedObject bones) {
    public long id() {
        return object.id();
    }

    public ObjectContent content() {
        return object.content();
    }

    public Vector3f position() {
        return new Vector3f(world[12], world[13], world[14]);
    }

    /** Column-major matrix from the space of the mesh, or of the object if it has none, to the world. */
    public float[] modelMatrix() {
        return content() instanceof ObjectContent.Mesh mesh ? Matrix4f.multiply(world, mesh.localMatrix()) : world;
    }

    /** Column-major matrix from the space of the mesh to the space of the {@link #bones} that bend it. */
    public float[] matrixInBones() {
        return Matrix4f.multiply(Matrix4f.invert(bones.world), modelMatrix());
    }

    /**
     * The object as it looks at a time on the animation clock, with the mesh as the bones or clips have bent it.
     * Asking again gives the same mesh as long as nothing has changed. See also {@link Binding#bend}.
     */
    public PlacedObject shownAt(double seconds) {
        return at(seconds, true);
    }

    /** As {@link #shownAt}, for a view that must not stop, see {@link Binding#preview}. */
    public PlacedObject previewAt(double seconds) {
        return at(seconds, false);
    }

    private PlacedObject at(double seconds, boolean exactly) {
        if (bones == null) {
            return new PlacedObject(object.shownAt(seconds), world, null);
        }
        ObjectContent.Mesh mesh = (ObjectContent.Mesh) content();
        Armature armature = ((ObjectContent.Bones) bones.content()).armature();
        try {
            float[] place = matrixInBones();
            MeshData bent = exactly ? mesh.binding().bend(mesh.mesh(), armature, place)
                    : mesh.binding().preview(mesh.mesh(), armature, place);
            return new PlacedObject(object.withContent(mesh.withMesh(bent)), world, bones);
        } catch (ArithmeticException e) {
            return this; // the bones are scaled to nothing
        }
    }

    /**
     * The object with the pose of a time on the animation clock as its ordinary mesh, which neither clips nor bones
     * move any more. It stays where it is.
     */
    public SceneObject stillAt(double seconds) {
        if (object.motion() == null && object.binding() == null) {
            return object;
        }
        ObjectContent.Mesh shown = (ObjectContent.Mesh) shownAt(seconds).content();
        float[] matrix = Matrix4f.multiply(object.transform().matrix(), shown.localMatrix());
        MeshData still = shown.mesh().withKey(null);
        return object.withContent(new ObjectContent.Mesh(still, shown.material(), Matrix4f.identity()))
                .withMatrix(matrix);
    }
}
