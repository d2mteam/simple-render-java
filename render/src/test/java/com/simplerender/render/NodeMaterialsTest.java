package com.simplerender.render;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.MaterialData.AlphaMode;
import com.simplerender.asset.PrimitiveMeshes;
import com.simplerender.asset.TextureColorSpace;
import com.simplerender.asset.TextureData;
import com.simplerender.asset.TextureMap;
import com.simplerender.asset.TextureSlot;
import com.simplerender.asset.TextureSlot.Channel;
import com.simplerender.asset.UvTransform;
import com.simplerender.asset.node.MaterialNodes;
import com.simplerender.asset.node.NodeGraph;
import com.simplerender.asset.node.NodeLink;
import com.simplerender.asset.node.NodeType;
import com.simplerender.asset.node.NodeValue;
import com.simplerender.asset.node.ShaderNode;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.Camera;
import com.simplerender.scene.Environment;
import com.simplerender.scene.Light;
import com.simplerender.scene.Scene;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.SceneSnapshot;
import com.simplerender.scene.Transform;
import java.awt.image.BufferedImage;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Draws node materials: one must look like the plain material it came from, shadows included, the other is a
 * procedural graph.
 */
class NodeMaterialsTest {
    private static final int SIZE = 256;
    /** The sphere (radius 1, seen from 3 metres with a 60 degree view) covers about 74 pixels around the centre. */
    private static final int SPHERE_RADIUS = 74;

    @Test
    void useNodesLooksLikeThePlainMaterial() {
        TextureData colours = texture(64, TextureColorSpace.SRGB, (x, y) -> new int[] {
                128 + (int) (100 * Math.sin(x * 0.3)), 90 + y * 2, 200 - x * 2, Math.abs(x - y) < 6 ? 0 : 255 });
        TextureData packed = texture(32, TextureColorSpace.LINEAR, (x, y) -> new int[] {
                255, 60 + y * 5, x * 7, 255 }); // green = roughness, blue = metallic
        TextureData bumps = texture(32, TextureColorSpace.LINEAR, (x, y) -> new int[] {
                128 + (int) (90 * Math.sin(x * 0.8)), 128 + (int) (90 * Math.cos(y * 0.8)), 220, 255 });
        UvTransform tiling = new UvTransform(0.1f, 0.2f, 2, 3, 0);
        MaterialData plain = MaterialData.DEFAULT.with(m -> {
            m.baseColor = new Vector3f(0.9f, 0.8f, 0.7f);
            m.opacity = 0.9f;
            m.alphaMode = AlphaMode.MASK;
            m.alphaCutoff = 0.5f;
            m.normalStrength = 1.5f;
            m.specular = 0.8f;
            m.specularTint = 0.5f;
            m.subsurface = 0.4f;
            m.anisotropic = 0.7f;
            m.anisotropicRotation = 30;
            m.sheen = 0.5f;
            m.sheenColor = new Vector3f(1, 0.6f, 0.4f);
            m.sheenRoughness = 0.4f;
            m.clearcoat = 0.6f;
            m.clearcoatRoughness = 0.2f;
        }).withTexture(TextureMap.BASE_COLOR, TextureSlot.of(colours).withUvTransform(tiling))
                .withTexture(TextureMap.ROUGHNESS, TextureSlot.of(packed).withChannel(Channel.GREEN))
                .withTexture(TextureMap.METALLIC, TextureSlot.of(packed).withChannel(Channel.BLUE))
                .withTexture(TextureMap.NORMAL, TextureSlot.of(bumps));
        MaterialData withNodes = plain.with(m -> m.nodes = MaterialNodes.fromMaterial(plain));

        try (TestRenderer renderer = new TestRenderer(SIZE, SIZE)) {
            BufferedImage expected = renderer.render(sphereScene(plain), "node-material-plain");
            BufferedImage actual = renderer.render(sphereScene(withNodes), "node-material-nodes");
            int different = 0;
            long total = 0;
            for (int y = 0; y < SIZE; y++) {
                for (int x = 0; x < SIZE; x++) {
                    int difference = Math.abs(luminance(expected.getRGB(x, y)) - luminance(actual.getRGB(x, y)));
                    total += difference;
                    different += difference > 12 ? 1 : 0;
                }
            }
            assertTrue(total / (double) (SIZE * SIZE) < 1.0, "mean difference " + total / (double) (SIZE * SIZE));
            assertTrue(different < SIZE * SIZE / 200, different + " pixels differ");
        }
    }

    @Test
    void proceduralGraphIsDrawnWithoutHoles() {
        NodeGraph graph = proceduralGraph();
        MaterialData material = MaterialData.DEFAULT.with(m -> m.nodes = graph);
        try (TestRenderer renderer = new TestRenderer(SIZE, SIZE)) {
            BufferedImage image = renderer.render(sphereScene(material), "node-material-procedural");
            double sum = 0;
            double sumOfSquares = 0;
            int count = 0;
            int dark = 0;
            for (int y = 0; y < SIZE; y++) {
                for (int x = 0; x < SIZE; x++) {
                    double dx = x - SIZE / 2.0;
                    double dy = y - SIZE / 2.0;
                    if (dx * dx + dy * dy < 0.7 * 0.7 * SPHERE_RADIUS * SPHERE_RADIUS) {
                        int value = luminance(image.getRGB(x, y));
                        sum += value;
                        sumOfSquares += value * value;
                        count++;
                        dark += value < 4 ? 1 : 0;
                    }
                }
            }
            double mean = sum / count;
            double deviation = Math.sqrt(sumOfSquares / count - mean * mean);
            assertTrue(dark == 0, dark + " black pixels on the sphere");
            assertTrue(deviation > 8, "the sphere is nearly uniform: " + deviation);
        }
    }

    /** Noise through a Color Ramp into Base Color, Voronoi through Bump into Normal, Layer Weight mixing glow in. */
    private static NodeGraph proceduralGraph() {
        List<NodeValue.Ramp.Stop> stops = List.of(
                new NodeValue.Ramp.Stop(0.3f, new Vector3f(0.05f, 0.1f, 0.5f), 1),
                new NodeValue.Ramp.Stop(0.7f, new Vector3f(0.9f, 0.5f, 0.1f), 1));
        NodeGraph graph = NodeGraph.EMPTY
                .withNode(ShaderNode.of(1, NodeType.MATERIAL_OUTPUT, 0, 0))
                .withNode(ShaderNode.of(2, NodeType.MIX_SHADER, 0, 0))
                .withNode(ShaderNode.of(3, NodeType.PRINCIPLED_BSDF, 0, 0).withInput("Roughness", scalar(0.35f)))
                .withNode(ShaderNode.of(4, NodeType.EMISSION, 0, 0)
                        .withInput("Color", new NodeValue.Rgb(new Vector3f(1, 0.4f, 0.1f)))
                        .withInput("Strength", scalar(2)))
                .withNode(ShaderNode.of(5, NodeType.LAYER_WEIGHT, 0, 0))
                .withNode(ShaderNode.of(6, NodeType.NOISE_TEXTURE, 0, 0).withInput("Scale", scalar(6)))
                .withNode(ShaderNode.of(7, NodeType.COLOR_RAMP, 0, 0)
                        .withSetting("Ramp", new NodeValue.Ramp(stops, "Ease")))
                .withNode(ShaderNode.of(8, NodeType.VORONOI_TEXTURE, 0, 0).withInput("Scale", scalar(8)))
                .withNode(ShaderNode.of(9, NodeType.BUMP, 0, 0).withInput("Distance", scalar(0.3f)));
        for (NodeLink link : List.of(
                new NodeLink(2, "Shader", 1, "Surface"), new NodeLink(3, "BSDF", 2, "Shader"),
                new NodeLink(4, "Emission", 2, "Shader 2"), new NodeLink(5, "Facing", 2, "Fac"),
                new NodeLink(6, "Fac", 7, "Fac"), new NodeLink(7, "Color", 3, "Base Color"),
                new NodeLink(8, "Distance", 9, "Height"), new NodeLink(9, "Normal", 3, "Normal"))) {
            graph = graph.withLink(link);
        }
        return graph;
    }

    private static SceneSnapshot sphereScene(MaterialData material) {
        Scene scene = new Scene(new Camera(new Vector3f(0, 0, 3)));
        scene.setEnvironment(Environment.DEFAULT.with(e -> e.kind = Environment.Kind.COLOR));
        scene.add(SceneObject.light("Sun", Transform.IDENTITY.withRotation(new Vector3f(45, 40, 0)),
                Light.defaults(Light.Type.SUN)));
        scene.add(SceneObject.mesh("sphere", PrimitiveMeshes.sphere(1), material, null));
        // The floor shows the shadow of the sphere, which has holes where a MASK material is cut out.
        scene.add(SceneObject.mesh("floor", PrimitiveMeshes.plane(8), MaterialData.DEFAULT, null)
                .withTransform(Transform.IDENTITY.withPosition(new Vector3f(0, -1.3f, 0))));
        return scene.snapshot();
    }

    private static NodeValue scalar(float value) {
        return new NodeValue.Scalar(value);
    }

    private static int luminance(int rgb) {
        return ((rgb >> 16 & 255) + (rgb >> 8 & 255) + (rgb & 255)) / 3;
    }

    private interface Pixel {
        int[] at(int x, int y);
    }

    private static TextureData texture(int size, TextureColorSpace colorSpace, Pixel pixel) {
        byte[] rgba = new byte[size * size * 4];
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int[] value = pixel.at(x, y);
                for (int c = 0; c < 4; c++) {
                    rgba[(y * size + x) * 4 + c] = (byte) Math.clamp(value[c], 0, 255);
                }
            }
        }
        return new TextureData(size, size, rgba, colorSpace);
    }
}
