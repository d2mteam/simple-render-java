package com.simplerender.ui.nodes;

import com.simplerender.asset.node.MaterialNodes;
import com.simplerender.asset.node.NodeGraph;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.SceneObject;
import com.simplerender.ui.edit.Document;
import java.util.Optional;

/** The node graph of the active object's material: reads it from the document and puts changed copies back. */
final class MaterialGraph {
    private final Document document;

    MaterialGraph(Document document) {
        this.document = document;
    }

    /** The active object if it is a mesh. */
    Optional<SceneObject> mesh() {
        return document.active().filter(object -> object.content() instanceof ObjectContent.Mesh);
    }

    /** The graph, or {@code null} when there is no mesh or its material does not use nodes. */
    NodeGraph graph() {
        return mesh().map(object -> ((ObjectContent.Mesh) object.content()).material().nodes()).orElse(null);
    }

    /** Swaps in a new graph, live. Does nothing without a mesh. */
    void set(NodeGraph graph) {
        mesh().ifPresent(object -> {
            ObjectContent.Mesh mesh = (ObjectContent.Mesh) object.content();
            document.change(object.withContent(mesh.withMaterial(mesh.material().with(d -> d.nodes = graph))));
        });
    }

    /** "Use Nodes": a graph that looks like the plain material. */
    void useNodes() {
        mesh().ifPresent(object -> {
            set(MaterialNodes.fromMaterial(((ObjectContent.Mesh) object.content()).material()));
            document.commit("Use nodes");
        });
    }

    void commit(String name) {
        document.commit(name);
    }
}
