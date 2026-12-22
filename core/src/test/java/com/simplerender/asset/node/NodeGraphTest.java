package com.simplerender.asset.node;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.TextureData;
import com.simplerender.asset.TextureMap;
import com.simplerender.asset.TextureSlot;
import com.simplerender.math.Vector3f;
import java.util.List;
import org.junit.jupiter.api.Test;

class NodeGraphTest {
    @Test
    void linksReplaceTheOldOneAndRefuseLoopsAndShadersIntoValues() {
        NodeGraph graph = NodeGraph.EMPTY
                .withNode(ShaderNode.of(1, NodeType.VALUE, 0, 0))
                .withNode(ShaderNode.of(2, NodeType.MATH, 200, 0))
                .withNode(ShaderNode.of(3, NodeType.MATH, 400, 0))
                .withNode(ShaderNode.of(4, NodeType.PRINCIPLED_BSDF, 600, 0))
                .withNode(ShaderNode.of(5, NodeType.MATERIAL_OUTPUT, 900, 0))
                .withLink(new NodeLink(1, "Value", 2, "Value"))
                .withLink(new NodeLink(2, "Value", 3, "Value"));

        assertFalse(graph.canLink(new NodeLink(3, "Value", 2, "Value 2")), "a loop");
        assertFalse(graph.canLink(new NodeLink(4, "BSDF", 2, "Value 2")), "a shader into a number");
        assertFalse(graph.canLink(new NodeLink(1, "Value", 5, "Surface")), "a number into a shader");
        assertTrue(graph.canLink(new NodeLink(3, "Value", 4, "Base Color")), "numbers turn into colours");

        graph = graph.withLink(new NodeLink(1, "Value", 3, "Value"));
        assertEquals(1, graph.linkInto(3, "Value").orElseThrow().fromNode());
        assertEquals(2, graph.links().size());
        assertEquals(List.of(new NodeLink(1, "Value", 2, "Value")), graph.withoutNodes(List.of(3L)).links());
    }

    @Test
    void useNodesKeepsValuesTexturesAndChannels() {
        TextureData color = new TextureData(1, 1, new byte[4]);
        TextureData packed = new TextureData(1, 1, new byte[4]); // glTF style: roughness in green, metallic in blue
        TextureData normals = new TextureData(1, 1, new byte[4]);
        MaterialData material = MaterialData.DEFAULT.with(d -> {
            d.baseColor = new Vector3f(0.5f, 0.5f, 0.5f);
            d.roughness = 0.7f;
            d.metallic = 1;
            d.normalStrength = 0.5f;
            d.textures.put(TextureMap.BASE_COLOR, TextureSlot.of(color));
            d.textures.put(TextureMap.ROUGHNESS, TextureSlot.of(packed).withChannel(TextureSlot.Channel.GREEN));
            d.textures.put(TextureMap.METALLIC, TextureSlot.of(packed).withChannel(TextureSlot.Channel.BLUE));
            d.textures.put(TextureMap.NORMAL, TextureSlot.of(normals));
        });
        NodeGraph graph = MaterialNodes.fromMaterial(material);

        ShaderNode bsdf = only(graph, NodeType.PRINCIPLED_BSDF);
        assertEquals(bsdf.id(), graph.linkInto(graph.output().orElseThrow().id(), "Surface").orElseThrow().fromNode());
        assertEquals(3, graph.nodes().stream().filter(node -> node.type() == NodeType.IMAGE_TEXTURE).count(),
                "the packed image is read once for both maps");
        ShaderNode separate = only(graph, NodeType.SEPARATE_COLOR);
        assertEquals(new NodeLink(separate.id(), "Blue", bsdf.id(), "Metallic"),
                graph.linkInto(bsdf.id(), "Metallic").orElseThrow(), "metallic 1 needs no multiply");
        ShaderNode multiply = graph.node(graph.linkInto(bsdf.id(), "Roughness").orElseThrow().fromNode()).orElseThrow();
        assertEquals(new NodeValue.Scalar(0.7f), multiply.input("Value 2"));
        assertEquals("Green", graph.linkInto(multiply.id(), "Value").orElseThrow().fromSocket());
        assertEquals(NodeType.MIX_COLOR,
                graph.node(graph.linkInto(bsdf.id(), "Base Color").orElseThrow().fromNode()).orElseThrow().type());
        assertEquals(new NodeValue.Scalar(0.5f), only(graph, NodeType.NORMAL_MAP).input("Strength"));
        assertTrue(graph.linkInto(bsdf.id(), "Alpha").isEmpty(), "an opaque material has no alpha links");
    }

    private static ShaderNode only(NodeGraph graph, NodeType type) {
        List<ShaderNode> found = graph.nodes().stream().filter(node -> node.type() == type).toList();
        assertEquals(1, found.size(), type.label());
        return found.getFirst();
    }
}
