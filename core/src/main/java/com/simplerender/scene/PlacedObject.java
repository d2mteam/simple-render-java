package com.simplerender.scene;

import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;

/**
 * An object with its place in the world, which also depends on what it belongs to. See {@link SceneTree}.
 *
 * @param world column-major matrix from the space of the object to the world
 */
public record PlacedObject(SceneObject object, float[] world) {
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

    /** See {@link SceneObject#shownAt}. */
    public PlacedObject shownAt(double seconds) {
        return new PlacedObject(object.shownAt(seconds), world);
    }
}
