package com.simplerender.ui.viewport;

/** What clicks and keys in the picture are about, with the names that Blender has for it. */
public enum EditorMode {
    /** Whole objects. */
    OBJECT,
    /** The shape of a mesh, or how the bones of an armature are built. */
    EDIT,
    /** How the bones of an armature are turned. */
    POSE
}
