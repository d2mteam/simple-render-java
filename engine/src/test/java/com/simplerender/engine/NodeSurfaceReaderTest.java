package com.simplerender.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.MaterialData.AlphaMode;
import com.simplerender.asset.MaterialPreset;
import com.simplerender.asset.MeshData;
import com.simplerender.asset.SamplerData;
import com.simplerender.asset.TextureColorSpace;
import com.simplerender.asset.TextureData;
import com.simplerender.asset.TextureMap;
import com.simplerender.asset.TextureSlot;
import com.simplerender.asset.node.MaterialNodes;
import com.simplerender.asset.node.NodeGraph;
import com.simplerender.asset.node.NodeLink;
import com.simplerender.asset.node.NodeType;
import com.simplerender.asset.node.NodeValue;
import com.simplerender.asset.node.ShaderNode;
import com.simplerender.asset.node.SocketType;
import com.simplerender.math.Vector3f;
import com.simplerender.render.Renderer;
import com.simplerender.render.ShaderLibrary;
import com.simplerender.scene.CameraSnapshot;
import com.simplerender.scene.Environment;
import com.simplerender.scene.PostProcessSettings;
import com.simplerender.scene.SceneSnapshot;
import com.simplerender.trace.Image;
import com.simplerender.trace.Surface;
import com.simplerender.trace.SurfacePoint;
import com.simplerender.trace.nodes.NodeSurfaceReader;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Node materials on the CPU must give the numbers of their shaders. Every case shows one value as emission on a
 * square that fills the picture, and compares each pixel with {@link NodeSurfaceReader} at the same point. It lives
 * here because this module sees both the renderer and the path tracer.
 */
class NodeSurfaceReaderTest {
    private static final int SIZE = 32;
    /** The camera looks along -Z at the square from -1 to 1, which just fills its 60 degrees. */
    private static final float DISTANCE = (float) (1.0 / Math.tan(Math.toRadians(30)));
    private static final float SCALE = 0.5f;
    private static final Vector3f OFFSET = new Vector3f(0.2f, -0.3f, -0.17f);
    /** Steps of 8 bit sRGB that a channel may differ by. */
    private static final int TOLERANCE = 2;

    private final Map<TextureData, Image> images = new IdentityHashMap<>();
    private final List<String> failures = new ArrayList<>();
    private final TextureData picture = picture();

    @Test
    void cpuGivesTheNumbersOfTheGpu() {
        Renderer renderer = null;
        try {
            renderer = new Renderer(ShaderLibrary.DEFAULT_SCENE_SHADER);
        } catch (IllegalStateException e) {
            // Only a missing display or driver is a reason to skip; a broken shader is a failure.
            Assumptions.assumeFalse(String.valueOf(e.getMessage()).startsWith("Could not"), e.getMessage());
            throw e;
        }
        try (Renderer open = renderer) {
            open.resize(SIZE, SIZE);
            PostProcessSettings plain = new PostProcessSettings();
            plain.toneMapping = false;
            plain.bloom = false;
            plain.colorGrading = false;
            plain.vignette = false;
            plain.ssao = false;
            plain.antiAliasing = false;
            open.setPostProcessSettings(plain);
            inputs(open);
            shaders(open);
            textures(open);
            colors(open);
            vectors(open);
            converters(open);
        }
        assertTrue(failures.isEmpty(), String.join("\n", failures));
    }

    /** "Use Nodes" of every preset keeps its values. */
    @Test
    void presetsAsNodesKeepTheirValues() {
        SurfacePoint point = point(11, 7, false, true);
        for (MaterialPreset preset : MaterialPreset.values()) {
            MaterialData m = preset.material();
            Surface s = new NodeSurfaceReader(MaterialNodes.fromMaterial(m), this::image).read(point);
            String name = preset.name();
            assertClose(name, m.baseColor(), sample(m, TextureMap.BASE_COLOR, point), s.baseColor);
            assertEquals(m.metallic() * channel(m, TextureMap.METALLIC, point), s.metallic, 1e-5f, name);
            assertEquals(m.roughness() * channel(m, TextureMap.ROUGHNESS, point), s.roughness, 1e-5f, name);
            assertEquals(m.specular(), s.specular, name);
            assertEquals(m.specularTint(), s.specularTint, name);
            assertEquals(m.subsurface(), s.subsurface, name);
            assertEquals(m.anisotropic(), s.anisotropic, name);
            assertEquals(m.sheenRoughness(), s.sheenRoughness, name);
            assertEquals(m.clearcoat(), s.clearcoat, name);
            assertEquals(m.clearcoatRoughness(), s.clearcoatRoughness, name);
            assertEquals(m.transmission(), s.transmission, name);
            assertEquals(m.ior(), s.ior, name);
            assertClose(name, m.sheenColor().scale(m.sheen()), Vector3f.ONE, s.sheen);
            assertClose(name, m.emissiveColor().scale(m.emissiveStrength()), Vector3f.ONE, s.emission);
        }
    }

    /** The fields that the emission of the comparison above cannot show. */
    @Test
    void shadersFillTheirFields() {
        Graph graph = new Graph();
        long glass = graph.add(NodeType.GLASS_BSDF, "Color", new Vector3f(0.2f, 0.4f, 0.6f), "Roughness", 0.25f,
                "IOR", 1.33f);
        long glossy = graph.add(NodeType.GLOSSY_BSDF, "Color", new Vector3f(0.6f, 0.4f, 0.2f), "Roughness", 0.75f);
        long mix = graph.add(NodeType.MIX_SHADER, "Fac", 0.25f);
        graph.link(glass, "BSDF", mix, "Shader").link(glossy, "BSDF", mix, "Shader 2").show(mix, "Shader");
        Surface s = new NodeSurfaceReader(graph.graph, this::image).read(point(3, 4, false, false));
        assertClose("mix", new Vector3f(0.3f, 0.4f, 0.5f), Vector3f.ONE, s.baseColor);
        assertEquals(0.375f, s.roughness, 1e-6f);
        assertEquals(0.25f, s.metallic, 1e-6f);
        assertEquals(0.75f, s.transmission, 1e-6f);
        assertEquals(0.75f * 1.33f + 0.25f * 1.5f, s.ior, 1e-6f);
    }

    private void inputs(Renderer renderer) {
        for (String output : new String[] {"UV", "Normal", "Object"}) {
            node(renderer, output, NodeType.TEXTURE_COORDINATE, output, true);
        }
        node(renderer, "uv2", NodeType.UV_MAP, "UV", true, "UV Map", "UV 2");
        for (String output : new String[] {"Position", "Normal", "Incoming", "Backfacing"}) {
            node(renderer, "geometry " + output, NodeType.GEOMETRY, output, true);
        }
        compare(renderer, "backfacing", single(NodeType.GEOMETRY, "Backfacing", true), true);
        compare(renderer, "back normal", single(NodeType.GEOMETRY, "Normal", true), true);
        node(renderer, "fresnel", NodeType.FRESNEL, "Fac", false, "IOR", 2.5f);
        for (float blend : new float[] {0.2f, 0.5f, 0.9f}) {
            node(renderer, "layer fresnel " + blend, NodeType.LAYER_WEIGHT, "Fresnel", false, "Blend", blend);
            node(renderer, "layer facing " + blend, NodeType.LAYER_WEIGHT, "Facing", false, "Blend", blend);
        }
        node(renderer, "value", NodeType.VALUE, "Value", true, "Value", -1.3f);
        node(renderer, "rgb", NodeType.RGB, "Color", false, "Color", new Vector3f(0.1f, 0.5f, 0.9f));
    }

    private void shaders(Renderer renderer) {
        Graph principled = new Graph();
        long uv = principled.add(NodeType.TEXTURE_COORDINATE);
        long bsdf = principled.add(NodeType.PRINCIPLED_BSDF, "Base Color", Vector3f.ZERO, "Specular", 0.0f,
                "Emission Strength", 0.7f);
        principled.link(uv, "UV", bsdf, "Emission Color").link(uv, "UV", bsdf, "Alpha").show(bsdf, "BSDF");
        compare(renderer, "principled", principled.graph, false);

        for (NodeType dark : new NodeType[] {NodeType.DIFFUSE_BSDF, NodeType.GLOSSY_BSDF, NodeType.GLASS_BSDF,
                NodeType.TRANSPARENT_BSDF}) {
            Graph graph = new Graph();
            long coordinates = graph.add(NodeType.TEXTURE_COORDINATE);
            long light = graph.add(NodeType.EMISSION, "Strength", 0.8f);
            long other = dark == NodeType.TRANSPARENT_BSDF
                    ? graph.add(dark) : graph.add(dark, "Color", Vector3f.ZERO);
            long mix = graph.add(NodeType.MIX_SHADER);
            graph.link(coordinates, "UV", light, "Color").link(coordinates, "UV", mix, "Fac")
                    .link(light, "Emission", mix, "Shader").link(other, outputOf(dark), mix, "Shader 2")
                    .show(mix, "Shader");
            if (dark == NodeType.TRANSPARENT_BSDF) {
                compare(renderer, "transparent", graph.graph, false);
            } else {
                // Glossy and glass reflect, so only their numbers on the CPU are checked, in the other test.
                new NodeSurfaceReader(graph.graph, this::image).read(point(1, 1, false, false));
            }
            if (dark == NodeType.DIFFUSE_BSDF) {
                compare(renderer, "diffuse", graph.graph, false);
            }
        }
    }

    private static String outputOf(NodeType shader) {
        return shader.outputs().getFirst().name();
    }

    private void textures(Renderer renderer) {
        for (String interpolation : new String[] {"Linear", "Closest"}) {
            for (String extension : new String[] {"Repeat", "Extend", "Mirror"}) {
                textured(renderer, NodeType.IMAGE_TEXTURE, "Color", "Image", new NodeValue.Image(picture, "p"),
                        "Interpolation", interpolation, "Extension", extension);
            }
        }
        textured(renderer, NodeType.IMAGE_TEXTURE, "Alpha", "Image", new NodeValue.Image(picture, "p"));
        textured(renderer, NodeType.IMAGE_TEXTURE, "Color");
        textured(renderer, NodeType.NOISE_TEXTURE, "Fac", "Scale", 3.0f, "Detail", 0.0f);
        textured(renderer, NodeType.NOISE_TEXTURE, "Color", "Scale", 2.5f, "Detail", 2.5f, "Roughness", 0.7f);
        textured(renderer, NodeType.NOISE_TEXTURE, "Color", "Scale", 2.0f, "Detail", 4.0f, "Distortion", 1.5f);
        for (String feature : new String[] {"F1", "F2", "Distance to Edge"}) {
            textured(renderer, NodeType.VORONOI_TEXTURE, "Distance", "Scale", 3.0f, "Feature", feature);
        }
        textured(renderer, NodeType.VORONOI_TEXTURE, "Color", "Scale", 3.0f, "Randomness", 0.6f);
        textured(renderer, NodeType.VORONOI_TEXTURE, "Position", "Scale", 3.0f);
        Object[] brick = {"Scale", 2.3f, "Mortar Size", 0.04f, "Bias", 0.2f, "Offset", 0.3f, "Brick Width", 0.7f,
                "Row Height", 0.35f};
        textured(renderer, NodeType.BRICK_TEXTURE, "Color", brick);
        textured(renderer, NodeType.BRICK_TEXTURE, "Fac", brick);
        textured(renderer, NodeType.CHECKER_TEXTURE, "Color", "Scale", 2.3f);
        textured(renderer, NodeType.CHECKER_TEXTURE, "Fac", "Scale", 1.7f);
        for (String type : NodeType.GRADIENT_TEXTURE.setting("Type").options()) {
            textured(renderer, NodeType.GRADIENT_TEXTURE, "Fac", "Type", type);
        }
        textured(renderer, NodeType.GRADIENT_TEXTURE, "Color", "Type", "Radial");
        for (String type : new String[] {"Bands", "Rings"}) {
            for (String profile : new String[] {"Sine", "Saw", "Triangle"}) {
                textured(renderer, NodeType.WAVE_TEXTURE, "Fac", "Scale", 0.7f, "Distortion", 3.0f, "Type", type,
                        "Profile", profile);
            }
        }
        textured(renderer, NodeType.WAVE_TEXTURE, "Color", "Scale", 0.6f);
    }

    private void colors(Renderer renderer) {
        List<String> modes = NodeType.MIX_COLOR.setting("Blending").options();
        for (int i = 0; i < modes.size(); i++) {
            Graph graph = new Graph();
            long a = graph.add(NodeType.IMAGE_TEXTURE, "Image", new NodeValue.Image(picture, "p"));
            long b = graph.add(NodeType.TEXTURE_COORDINATE);
            long mix = graph.add(NodeType.MIX_COLOR, "Blending", modes.get(i), "Factor", 0.8f,
                    "Clamp Result", i % 2 == 0);
            graph.link(a, "Color", mix, "A").link(b, "UV", mix, "B").show(mix, "Result");
            compare(renderer, "mix " + modes.get(i), graph.graph, false);
        }
        colored(renderer, NodeType.INVERT, "Color", "Fac", 0.7f);
        colored(renderer, NodeType.HUE_SATURATION, "Color", "Hue", 0.8f, "Saturation", 1.6f, "Value", 1.2f,
                "Fac", 0.9f);
        colored(renderer, NodeType.HUE_SATURATION, "Color", "Hue", 0.1f, "Saturation", 0.4f);
        colored(renderer, NodeType.BRIGHT_CONTRAST, "Color", "Bright", 0.2f, "Contrast", 0.8f);
    }

    private void vectors(Renderer renderer) {
        for (String type : NodeType.MAPPING.setting("Type").options()) {
            textured(renderer, NodeType.MAPPING, "Vector", "Type", type, "Location", new Vector3f(0.3f, -0.6f, 0.2f),
                    "Rotation", new Vector3f(30, -45, 70), "Scale", new Vector3f(1.5f, 0.5f, 2));
        }
        Graph turned = new Graph();
        long uv = turned.add(NodeType.TEXTURE_COORDINATE);
        long angles = turned.add(NodeType.VECTOR_MATH, "Operation", "Scale", "Scale", 90.0f);
        long mapping = turned.add(NodeType.MAPPING, "Scale", new Vector3f(1.2f, 0.8f, 1));
        turned.link(uv, "UV", angles, "Vector").link(angles, "Vector", mapping, "Rotation")
                .link(uv, "Object", mapping, "Vector").showRemapped(mapping, "Vector");
        compare(renderer, "mapping linked rotation", turned.graph, false);

        for (String map : new String[] {"UV", "UV 2"}) {
            Graph graph = new Graph();
            long image = graph.add(NodeType.IMAGE_TEXTURE, "Image", new NodeValue.Image(picture, "p"));
            long normal = graph.add(NodeType.NORMAL_MAP, "UV Map", map, "Strength", 1.5f);
            graph.link(image, "Color", normal, "Color").showRemapped(normal, "Normal");
            compare(renderer, "normal map " + map, graph.graph, false);
            compare(renderer, "normal map back " + map, graph.graph, true);
        }
        // Gentle heights: the GPU takes one derivative for a block of 2 x 2 pixels, the CPU one for each.
        for (boolean invert : new boolean[] {false, true}) {
            Graph graph = new Graph();
            long noise = graph.add(NodeType.NOISE_TEXTURE, "Scale", 0.3f, "Detail", 0.0f);
            long coordinates = graph.add(NodeType.TEXTURE_COORDINATE);
            long bump = graph.add(NodeType.BUMP, "Invert", invert, "Strength", 0.8f, "Distance", 0.5f);
            graph.link(coordinates, "Object", noise, "Vector").link(noise, "Fac", bump, "Height")
                    .showRemapped(bump, "Normal");
            compare(renderer, "bump " + invert, graph.graph, false);
        }
        Graph sloped = new Graph();
        long coordinates = sloped.add(NodeType.TEXTURE_COORDINATE);
        long parts = sloped.add(NodeType.SEPARATE_XYZ);
        long distance = sloped.add(NodeType.MATH, "Operation", "Multiply", "Value 2", 0.1f);
        long bump = sloped.add(NodeType.BUMP);
        sloped.link(coordinates, "Object", parts, "Vector").link(parts, "X", bump, "Height")
                .link(parts, "Y", distance, "Value").link(distance, "Value", bump, "Distance")
                .showRemapped(bump, "Normal");
        compare(renderer, "bump with a changing distance", sloped.graph, false);
        node(renderer, "flat bump", NodeType.BUMP, "Normal", true);
        for (String operation : NodeType.VECTOR_MATH.setting("Operation").options()) {
            Graph graph = new Graph();
            long uvs = graph.add(NodeType.TEXTURE_COORDINATE);
            long math = graph.add(NodeType.VECTOR_MATH, "Operation", operation);
            ShaderNode node = graph.graph.node(math).orElseThrow();
            graph.link(uvs, "Object", math, "Vector");
            if (node.shownInputs().stream().anyMatch(socket -> socket.name().equals("Vector 2"))) {
                graph.link(uvs, "UV", math, "Vector 2");
            }
            if (operation.equals("Scale")) {
                graph.link(uvs, "UV", math, "Scale");
            }
            graph.showRemapped(math, node.shownOutputs().getFirst().name());
            compare(renderer, "vector " + operation, graph.graph, false);
        }
    }

    private void converters(Renderer renderer) {
        for (String operation : NodeType.MATH.setting("Operation").options()) {
            math(renderer, operation, false);
        }
        math(renderer, "Add", true);
        for (String interpolation : NodeType.MAP_RANGE.setting("Interpolation").options()) {
            scalars(renderer, NodeType.MAP_RANGE, "Result", "Value", null, "From Min", -1.0f, "From Max", 1.5f,
                    "To Min", 1.0f, "To Max", -0.5f, "Interpolation", interpolation, "Clamp", false);
            scalars(renderer, NodeType.MAP_RANGE, "Result", "Value", null, "From Min", 0.5f, "From Max", -0.5f,
                    "Interpolation", interpolation);
        }
        scalars(renderer, NodeType.CLAMP, "Result", "Value", null, "Min", -0.5f, "Max", 0.75f);
        List<NodeValue.Ramp.Stop> stops = List.of(new NodeValue.Ramp.Stop(0.2f, new Vector3f(0.9f, 0.1f, 0), 1),
                new NodeValue.Ramp.Stop(0.5f, new Vector3f(0, 0.8f, 0.2f), 0.2f),
                new NodeValue.Ramp.Stop(0.8f, new Vector3f(0.1f, 0.2f, 1), 0.7f));
        for (String interpolation : NodeValue.Ramp.INTERPOLATIONS) {
            NodeValue.Ramp ramp = new NodeValue.Ramp(stops, interpolation);
            scalars(renderer, NodeType.COLOR_RAMP, "Color", "Fac", null, "Ramp", ramp);
            scalars(renderer, NodeType.COLOR_RAMP, "Alpha", "Fac", null, "Ramp", ramp);
        }
        colored(renderer, NodeType.RGB_TO_BW, "Val");
        for (String channel : new String[] {"Red", "Green", "Blue"}) {
            colored(renderer, NodeType.SEPARATE_COLOR, channel);
        }
        for (String part : new String[] {"X", "Y", "Z"}) {
            textured(renderer, NodeType.SEPARATE_XYZ, part);
        }
        scalars(renderer, NodeType.COMBINE_COLOR, "Color", "Red", null, "Green", 0.3f, "Blue", 0.8f);
        scalars(renderer, NodeType.COMBINE_XYZ, "Vector", "Y", null, "X", -0.3f, "Z", 0.8f);
        // A vector and a colour into a number.
        Graph graph = new Graph();
        long coordinates = graph.add(NodeType.TEXTURE_COORDINATE);
        long image = graph.add(NodeType.IMAGE_TEXTURE, "Image", new NodeValue.Image(picture, "p"));
        long add = graph.add(NodeType.MATH);
        graph.link(coordinates, "Object", add, "Value").link(image, "Color", add, "Value 2")
                .showRemapped(add, "Value");
        compare(renderer, "conversions", graph.graph, false);
    }

    private void math(Renderer renderer, String operation, boolean clamp) {
        Graph graph = new Graph();
        long coordinates = graph.add(NodeType.TEXTURE_COORDINATE);
        long parts = graph.add(NodeType.SEPARATE_XYZ);
        long math = graph.add(NodeType.MATH, "Operation", operation, "Clamp", clamp, "Value 3", -0.4f);
        graph.link(coordinates, "Object", parts, "Vector");
        boolean two = graph.graph.node(math).orElseThrow().shownInputs().size() > 1;
        // Whole exponents, so that a negative base of Power has a value.
        if (operation.equals("Power")) {
            long whole = graph.add(NodeType.MATH, "Operation", "Round");
            graph.link(parts, "Y", whole, "Value").link(whole, "Value", math, "Value 2");
        } else if (two) {
            graph.link(parts, "Y", math, "Value 2");
        }
        graph.link(parts, "X", math, "Value").showRemapped(math, "Value");
        compare(renderer, "math " + operation + (clamp ? " clamped" : ""), graph.graph, false);
    }

    /** The node with its settings and unlinked values, one output shown. */
    private void node(Renderer renderer, String name, NodeType type, String output, boolean remapped,
            Object... values) {
        Graph graph = new Graph();
        long node = graph.add(type, values);
        if (remapped) {
            graph.showRemapped(node, output);
        } else {
            graph.show(node, output);
        }
        compare(renderer, name, graph.graph, false);
    }

    private static NodeGraph single(NodeType type, String output, boolean remapped) {
        Graph graph = new Graph();
        long node = graph.add(type);
        graph.showRemapped(node, output);
        return graph.graph;
    }

    /** A node whose Vector is the object coordinates, which have negative parts and a Z. */
    private void textured(Renderer renderer, NodeType type, String output, Object... values) {
        Graph graph = new Graph();
        long coordinates = graph.add(NodeType.TEXTURE_COORDINATE);
        long node = graph.add(type, values);
        graph.link(coordinates, type == NodeType.IMAGE_TEXTURE ? "UV" : "Object", node, "Vector");
        boolean unit = type.output(output).type() == SocketType.COLOR || type == NodeType.IMAGE_TEXTURE
                || type == NodeType.GRADIENT_TEXTURE || type == NodeType.WAVE_TEXTURE;
        if (unit) {
            graph.show(node, output);
        } else {
            graph.showRemapped(node, output);
        }
        compare(renderer, type + " " + output + " " + List.of(values), graph.graph, false);
    }

    /** A node whose Color is a picture. */
    private void colored(Renderer renderer, NodeType type, String output, Object... values) {
        Graph graph = new Graph();
        long image = graph.add(NodeType.IMAGE_TEXTURE, "Image", new NodeValue.Image(picture, "p"));
        long node = graph.add(type, values);
        graph.link(image, "Color", node, "Color").show(node, output);
        compare(renderer, type + " " + output + " " + List.of(values), graph.graph, false);
    }

    /** A node whose input given as {@code name, null} goes over the object's X. */
    private void scalars(Renderer renderer, NodeType type, String output, String input, Object none,
            Object... values) {
        Graph graph = new Graph();
        long coordinates = graph.add(NodeType.TEXTURE_COORDINATE);
        long parts = graph.add(NodeType.SEPARATE_XYZ);
        long node = graph.add(type, values);
        graph.link(coordinates, "Object", parts, "Vector").link(parts, "X", node, input).showRemapped(node, output);
        compare(renderer, type + " " + output + " " + List.of(values), graph.graph, false);
    }

    private void compare(Renderer renderer, String name, NodeGraph graph, boolean back) {
        MaterialData material = MaterialData.DEFAULT.with(m -> {
            m.nodes = graph;
            m.alphaMode = name.equals("transparent") ? AlphaMode.BLEND : AlphaMode.OPAQUE;
        });
        int[] pixels = new int[SIZE * SIZE * 3];
        renderer.render(scene(material, back), (buffer, width, height) -> {
            for (int i = 0; i < SIZE * SIZE; i++) {
                for (int c = 0; c < 3; c++) {
                    pixels[i * 3 + c] = buffer.get(i * 4 + 2 - c) & 255;
                }
            }
        });
        NodeSurfaceReader reader = new NodeSurfaceReader(graph, this::image);
        int outliers = 0;
        int worst = 0;
        String example = "";
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                Surface surface = reader.read(point(x, y, back, reader.needsNeighbours()));
                float opacity = material.alphaMode() == AlphaMode.BLEND ? surface.opacity : 1.0f;
                Vector3f emission = surface.emission.scale(opacity);
                int[] expected = {srgb(emission.x()), srgb(emission.y()), srgb(emission.z())};
                int difference = 0;
                for (int c = 0; c < 3; c++) {
                    difference = Math.max(difference, Math.abs(expected[c] - pixels[(y * SIZE + x) * 3 + c]));
                }
                if (difference > TOLERANCE) {
                    outliers++;
                    if (difference > worst) {
                        worst = difference;
                        int at = (y * SIZE + x) * 3;
                        example = "CPU " + List.of(expected[0], expected[1], expected[2]) + ", GPU "
                                + List.of(pixels[at], pixels[at + 1], pixels[at + 2]) + " at " + x + "," + y;
                    }
                }
            }
        }
        // A few pixels on hard edges fall on the other side.
        if (outliers > SIZE * SIZE / 50) {
            failures.add(name + ": " + outliers + " pixels differ, " + example);
        }
    }

    private static int srgb(float linear) {
        float value = linear > 0.0f ? Math.min(linear, 1.0f) : 0.0f;
        double coded = value < 0.0031308 ? value * 12.92 : 1.055 * Math.pow(value, 1.0 / 2.4) - 0.055;
        return (int) Math.round(coded * 255);
    }

    // The square: every value of its vertices is a linear function of x and y, so a point can be computed directly.

    private static float[] uv0(float x, float y) {
        return new float[] {-0.7f + 1.3f * (x + 1), -0.4f + 1.1f * (1 - y)};
    }

    private static float[] uv1(float x, float y) {
        return new float[] {0.3f * x - 0.9f * y + 0.4f, 0.8f * x + 0.2f * y + 0.6f};
    }

    private static Vector3f normal(float x, float y, boolean back) {
        return new Vector3f(0.6f * x + 0.1f, 0.5f * y, back ? -1 : 1);
    }

    private static SceneSnapshot scene(MaterialData material, boolean back) {
        float[][] corners = {{-1, -1}, {1, -1}, {1, 1}, {-1, 1}};
        float[] positions = new float[12];
        float[] normals = new float[12];
        float[] tangents = new float[12];
        float[] bitangents = new float[12];
        float[] first = new float[8];
        float[] second = new float[8];
        for (int i = 0; i < 4; i++) {
            float x = corners[i][0];
            float y = corners[i][1];
            Vector3f object = new Vector3f(x, y, 0).subtract(OFFSET).scale(1 / SCALE);
            Vector3f normal = normal(x, y, back);
            put(positions, i, object);
            put(normals, i, normal);
            put(tangents, i, new Vector3f(1, 0.2f, 0));
            put(bitangents, i, new Vector3f(-0.2f, 1, 0));
            System.arraycopy(uv0(x, y), 0, first, i * 2, 2);
            System.arraycopy(uv1(x, y), 0, second, i * 2, 2);
        }
        MeshData mesh = new MeshData(positions, normals, tangents, bitangents, first, second,
                new int[] {0, 1, 2, 0, 2, 3});
        float[] model = {SCALE, 0, 0, 0, 0, SCALE, 0, 0, 0, 0, SCALE, 0, OFFSET.x(), OFFSET.y(), OFFSET.z(), 1};
        CameraSnapshot camera = new CameraSnapshot(new Vector3f(0, 0, DISTANCE), new Vector3f(0, 0, -1),
                new Vector3f(0, 1, 0), 60, 0.1f, 100);
        Environment black = Environment.DEFAULT.with(e -> {
            e.kind = Environment.Kind.COLOR;
            e.color = Vector3f.ZERO;
        });
        return new SceneSnapshot(camera, black, List.of(),
                List.of(new SceneSnapshot.MeshItem(mesh, material, model)), List.of(), null);
    }

    private static void put(float[] values, int vertex, Vector3f value) {
        values[vertex * 3] = value.x();
        values[vertex * 3 + 1] = value.y();
        values[vertex * 3 + 2] = value.z();
    }

    /** The point seen at a pixel, counted from the bottom left corner as the renderer's rows are. */
    private static SurfacePoint point(int column, int row, boolean back, boolean neighbours) {
        float x = (column + 0.5f) / SIZE * 2 - 1;
        float y = (row + 0.5f) / SIZE * 2 - 1;
        float step = 2.0f / SIZE;
        return point(x, y, back, neighbours ? point(x + step, y, back, null, null) : null,
                neighbours ? point(x, y + step, back, null, null) : null);
    }

    private static SurfacePoint point(float x, float y, boolean back, SurfacePoint right, SurfacePoint up) {
        Vector3f position = new Vector3f(x, y, 0);
        float[] first = uv0(x, y);
        float[] second = uv1(x, y);
        return new SurfacePoint(position, position.subtract(OFFSET).scale(1 / SCALE), normal(x, y, back).normalize(),
                new Vector3f(1, 0.2f, 0).scale(SCALE), new Vector3f(-0.2f, 1, 0).scale(SCALE), back ? -1 : 1,
                first[0], first[1], second[0], second[1],
                new Vector3f(0, 0, DISTANCE).subtract(position).normalize(), right, up);
    }

    private Image image(TextureData texture) {
        return images.computeIfAbsent(texture, Image::new);
    }

    /** 8 x 8 pixels, so that the image is magnified and the GPU reads no mipmap. */
    private static TextureData picture() {
        byte[] rgba = new byte[8 * 8 * 4];
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                int i = (y * 8 + x) * 4;
                rgba[i] = (byte) (x * 36);
                rgba[i + 1] = (byte) (y * 36);
                rgba[i + 2] = (byte) ((x + y) % 3 * 110 + 20);
                rgba[i + 3] = (byte) (40 + x * 20 + y * 8);
            }
        }
        return new TextureData(8, 8, rgba, TextureColorSpace.SRGB);
    }

    private Vector3f sample(MaterialData material, TextureMap map, SurfacePoint point) {
        float[] texel = texel(material, map, point);
        return new Vector3f(texel[0], texel[1], texel[2]);
    }

    private float channel(MaterialData material, TextureMap map, SurfacePoint point) {
        float[] texel = texel(material, map, point);
        return texel[material.texture(map).map(slot -> slot.channel().ordinal()).orElse(0)];
    }

    /** White without a texture, as in {@code material.glsl}. */
    private float[] texel(MaterialData material, TextureMap map, SurfacePoint point) {
        float[] texel = {1, 1, 1, 1};
        TextureSlot slot = material.texture(map).orElse(null);
        if (slot != null) {
            float[] rows = slot.uvTransform().rows();
            SamplerData sampler = slot.sampler();
            image(slot.texture()).sample(sampler, rows[0] * point.u0() + rows[1] * point.v0() + rows[2],
                    rows[3] * point.u0() + rows[4] * point.v0() + rows[5], texel);
        }
        return texel;
    }

    private static void assertClose(String name, Vector3f factor, Vector3f texture, Vector3f actual) {
        assertEquals(factor.x() * texture.x(), actual.x(), 1e-5f, name);
        assertEquals(factor.y() * texture.y(), actual.y(), 1e-5f, name);
        assertEquals(factor.z() * texture.z(), actual.z(), 1e-5f, name);
    }

    /** Builds a graph; values are given as pairs of an input or setting name and its value. */
    private static final class Graph {
        private NodeGraph graph = NodeGraph.EMPTY;

        long add(NodeType type, Object... values) {
            ShaderNode node = ShaderNode.of(graph.nextId(), type, 0, 0);
            for (int i = 0; i < values.length; i += 2) {
                String name = (String) values[i];
                Object value = values[i + 1];
                boolean setting = type.settings().stream().anyMatch(s -> s.name().equals(name));
                NodeValue wrapped = switch (value) {
                    case Float number -> new NodeValue.Scalar(number);
                    case Boolean on -> new NodeValue.Toggle(on);
                    case String option -> new NodeValue.Choice(option);
                    case Vector3f v -> (setting ? type.setting(name).defaultValue() : type.input(name).defaultValue())
                            instanceof NodeValue.Rgb ? new NodeValue.Rgb(v) : new NodeValue.Xyz(v);
                    default -> (NodeValue) value;
                };
                node = setting ? node.withSetting(name, wrapped) : node.withInput(name, wrapped);
            }
            graph = graph.withNode(node);
            return node.id();
        }

        Graph link(long from, String output, long to, String input) {
            graph = graph.withLink(new NodeLink(from, output, to, input));
            return this;
        }

        /** Shows an output: a shader as it is, a value as emission. */
        void show(long node, String output) {
            NodeType type = graph.node(node).orElseThrow().type();
            long result = node;
            String socket = output;
            if (type.output(output).type() != SocketType.SHADER) {
                result = add(NodeType.EMISSION);
                socket = "Emission";
                link(node, output, result, "Color");
            }
            long out = add(NodeType.MATERIAL_OUTPUT);
            link(result, socket, out, "Surface");
        }

        /** Shows value / 4 + 0.5, so that values from -2 to 2 can be told apart. */
        void showRemapped(long node, String output) {
            long scale = add(NodeType.VECTOR_MATH, "Operation", "Scale", "Scale", 0.25f);
            long shift = add(NodeType.VECTOR_MATH, "Vector 2", new Vector3f(0.5f, 0.5f, 0.5f));
            link(node, output, scale, "Vector");
            link(scale, "Vector", shift, "Vector");
            show(shift, "Vector");
        }
    }
}
