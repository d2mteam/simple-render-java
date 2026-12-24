package com.simplerender.scene;

import java.util.List;

/**
 * Everything that a project file keeps.
 *
 * @param objects     in the order they are listed in the editor
 * @param postProcess the render settings; treat as read-only
 */
public record Project(List<SceneObject> objects, Environment environment, CameraPose camera,
        PostProcessSettings postProcess) {
}
