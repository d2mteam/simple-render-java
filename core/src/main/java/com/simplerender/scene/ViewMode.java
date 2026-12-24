package com.simplerender.scene;

/** How the scene is drawn. {@link #RENDERED} is the finished picture; the others show one side of a model clearly. */
public enum ViewMode {
    /** Only the edges, also those behind a surface. */
    WIREFRAME,
    /** Plain grey surfaces, lit from the camera: the shape, without materials and textures. */
    SOLID,
    /** Materials and textures in the even light of a studio, whatever lamps and environment the scene has. */
    MATERIAL,
    /** Everything: the lamps, the environment and the effects of the scene. */
    RENDERED,
    /** Which way the surfaces face, as colours, with the normal maps. */
    NORMALS;

    public boolean showsMaterials() {
        return this != WIREFRAME && this != SOLID;
    }
}
