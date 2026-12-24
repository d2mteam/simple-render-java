package com.simplerender.asset.node;

import static com.simplerender.asset.node.NodeSocket.Implicit.NORMAL;
import static com.simplerender.asset.node.NodeSocket.Implicit.UV;
import static com.simplerender.asset.node.NodeSocket.color;
import static com.simplerender.asset.node.NodeSocket.implicit;
import static com.simplerender.asset.node.NodeSocket.number;
import static com.simplerender.asset.node.NodeSocket.out;
import static com.simplerender.asset.node.NodeSocket.shader;
import static com.simplerender.asset.node.NodeSocket.vector;
import static com.simplerender.asset.node.SocketType.COLOR;
import static com.simplerender.asset.node.SocketType.FLOAT;
import static com.simplerender.asset.node.SocketType.SHADER;
import static com.simplerender.asset.node.SocketType.VECTOR;

import java.util.List;
import java.util.function.Function;

/**
 * Every kind of node, with its sockets and settings, named as in Blender's shader editor. The Javadoc of
 * each constant says what the node computes; renderer and editor both follow it.
 *
 * <p>Texture nodes read their Vector in its own units: UVs run from 0 to 1 across an image, (0, 0) at the
 * image's top left corner, as on the meshes. Procedural textures work in 3D (all three parts of Vector).
 */
public enum NodeType {
    // ---- Input -------------------------------------------------------------------------------------------

    /** UV: (u, v, 0) of UV set 0. Normal: the world-space shading normal. Object: the position in the object's own space. */
    TEXTURE_COORDINATE("Texture Coordinate", NodeCategory.INPUT, 150, List.of(),
            List.of(out("UV", VECTOR), out("Normal", VECTOR), out("Object", VECTOR)), List.of()),
    /** (u, v, 0) of the chosen UV set. */
    UV_MAP("UV Map", NodeCategory.INPUT, 150, List.of(), List.of(out("UV", VECTOR)),
            List.of(NodeSetting.choice("UV Map", "UV", "UV 2"))),
    /**
     * Position: world space. Normal: as Texture Coordinate. Incoming: unit vector from the surface towards the
     * camera. Backfacing: 1 on the back of a triangle, else 0.
     */
    GEOMETRY("Geometry", NodeCategory.INPUT, 150, List.of(),
            List.of(out("Position", VECTOR), out("Normal", VECTOR), out("Incoming", VECTOR), out("Backfacing", FLOAT)),
            List.of()),
    /** Dielectric Fresnel reflectance for the IOR: low where the surface faces the camera, 1 at grazing angles. */
    FRESNEL("Fresnel", NodeCategory.INPUT, 150, List.of(number("IOR", 1.45f, 1, 5), implicit("Normal", NORMAL)),
            List.of(out("Fac", FLOAT)), List.of()),
    /** As in Blender. Fresnel: Fresnel with IOR = 1 / (1 - Blend). Facing: 1 - |N·V|, bent towards 1 by Blend. */
    LAYER_WEIGHT("Layer Weight", NodeCategory.INPUT, 150, List.of(number("Blend", 0.5f, 0, 1), implicit("Normal", NORMAL)),
            List.of(out("Fresnel", FLOAT), out("Facing", FLOAT)), List.of()),
    /** A number, typed into the node. */
    VALUE("Value", NodeCategory.INPUT, 140, List.of(), List.of(out("Value", FLOAT)),
            List.of(NodeSetting.number("Value", 0.5f, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY))),
    /** A colour, chosen in the node. */
    RGB("RGB", NodeCategory.INPUT, 150, List.of(), List.of(out("Color", COLOR)),
            List.of(NodeSetting.color("Color", 0.5f, 0.5f, 0.5f))),

    // ---- Output ------------------------------------------------------------------------------------------

    /** What the material looks like: the shader linked into Surface. Without a shader the surface is black. */
    MATERIAL_OUTPUT("Material Output", NodeCategory.OUTPUT, 150, List.of(shader("Surface")), List.of(), List.of()),

    // ---- Shader ------------------------------------------------------------------------------------------

    /**
     * Disney's principled BRDF, the same as a material without nodes; {@code MaterialData} explains the values.
     * Alpha is used as the material's Transparency setting says (ignored when opaque). Anisotropic Rotation is
     * in degrees (in Blender: in turns). The clearcoat ignores what is linked into Normal. Emission gives off
     * Emission Color × Emission Strength. Occlusion (not in Blender): 1 = open, 0 = no light from the
     * environment, like an occlusion map.
     */
    PRINCIPLED_BSDF("Principled BSDF", NodeCategory.SHADER, 240,
            List.of(color("Base Color", 0.8f, 0.8f, 0.8f), number("Metallic", 0, 0, 1), number("Roughness", 0.5f, 0, 1),
                    number("Alpha", 1, 0, 1), implicit("Normal", NORMAL), number("Subsurface", 0, 0, 1),
                    number("Specular", 0.5f, 0, 1), number("Specular Tint", 0, 0, 1), number("Anisotropic", 0, 0, 1),
                    number("Anisotropic Rotation", 0, -180, 180), number("Sheen", 0, 0, 1),
                    number("Sheen Roughness", 0.5f, 0, 1), color("Sheen Tint", 1, 1, 1), number("Clearcoat", 0, 0, 1),
                    number("Clearcoat Roughness", 0.03f, 0, 1), number("Transmission", 0, 0, 1),
                    number("IOR", 1.5f, 1, 3),
                    color("Emission Color", 1, 1, 1), number("Emission Strength", 0, 0, Float.POSITIVE_INFINITY),
                    number("Occlusion", 1, 0, 1)),
            List.of(out("BSDF", SHADER)), List.of()),
    /** A matt surface: Principled with this base colour, metallic 0 and roughness 1. */
    DIFFUSE_BSDF("Diffuse BSDF", NodeCategory.SHADER, 150, List.of(color("Color", 0.8f, 0.8f, 0.8f), implicit("Normal", NORMAL)),
            List.of(out("BSDF", SHADER)), List.of()),
    /** A metal-like mirror: Principled with Color as base colour, metallic 1 and this roughness. */
    GLOSSY_BSDF("Glossy BSDF", NodeCategory.SHADER, 150,
            List.of(color("Color", 0.8f, 0.8f, 0.8f), number("Roughness", 0.5f, 0, 1), implicit("Normal", NORMAL)),
            List.of(out("BSDF", SHADER)), List.of()),
    /** Glass or a liquid: Principled with Color as base colour, metallic 0, transmission 1, this roughness and IOR. */
    GLASS_BSDF("Glass BSDF", NodeCategory.SHADER, 150,
            List.of(color("Color", 1, 1, 1), number("Roughness", 0, 0, 1), number("IOR", 1.5f, 1, 3),
                    implicit("Normal", NORMAL)),
            List.of(out("BSDF", SHADER)), List.of()),
    /** Only light: a black, fully rough surface that gives off Color × Strength. */
    EMISSION("Emission", NodeCategory.SHADER, 150, List.of(color("Color", 1, 1, 1), number("Strength", 1, 0, Float.POSITIVE_INFINITY)),
            List.of(out("Emission", SHADER)), List.of()),
    /** Fully see-through (alpha 0); visible only when the material's Transparency is Blend or Mask. No tint. */
    TRANSPARENT_BSDF("Transparent BSDF", NodeCategory.SHADER, 150, List.of(), List.of(out("BSDF", SHADER)), List.of()),
    /**
     * Blends every value of the two surfaces (colours, metallic, roughness, alpha, emission, occlusion; normals
     * are blended and normalised) by Fac: 0 = the first, 1 = the second. An unlinked shader is a black matt surface.
     */
    MIX_SHADER("Mix Shader", NodeCategory.SHADER, 150, List.of(number("Fac", 0.5f, 0, 1), shader("Shader"), shader("Shader 2")),
            List.of(out("Shader", SHADER)), List.of()),

    // ---- Texture -----------------------------------------------------------------------------------------

    /**
     * Reads the image at (x, y) of Vector. Without an image: magenta, alpha 1. Linear filters with mipmaps,
     * Closest takes the nearest pixel; Extension says what lies outside 0..1: the image again, its edge pixels
     * stretched, or the image mirrored.
     */
    IMAGE_TEXTURE("Image Texture", NodeCategory.TEXTURE, 220, List.of(implicit("Vector", UV)),
            List.of(out("Color", COLOR), out("Alpha", FLOAT)),
            List.of(NodeSetting.image("Image"), NodeSetting.choice("Interpolation", "Linear", "Closest"),
                    NodeSetting.choice("Extension", "Repeat", "Extend", "Mirror"))),
    /**
     * Smooth fractal noise of Vector × Scale: Detail octaves (a fraction blends in the last one), each next one
     * weaker by Roughness; Distortion first moves the point by more noise. Fac lies around 0.5 within 0..1,
     * Color is three independent noises.
     */
    NOISE_TEXTURE("Noise Texture", NodeCategory.TEXTURE, 160,
            List.of(implicit("Vector", UV), number("Scale", 5, 0, 1000), number("Detail", 2, 0, 15),
                    number("Roughness", 0.5f, 0, 1), number("Distortion", 0, 0, 100)),
            List.of(out("Fac", FLOAT), out("Color", COLOR)), List.of()),
    /**
     * Cells around random points in Vector × Scale; Randomness 0 puts the points on a regular grid. Distance:
     * to the nearest point (F1), the second nearest (F2) or the nearest cell edge. Color: random per cell.
     * Position: the cell's point, in Vector's units.
     */
    VORONOI_TEXTURE("Voronoi Texture", NodeCategory.TEXTURE, 160,
            List.of(implicit("Vector", UV), number("Scale", 5, 0, 1000), number("Randomness", 1, 0, 1)),
            List.of(out("Distance", FLOAT), out("Color", COLOR), out("Position", VECTOR)),
            List.of(NodeSetting.choice("Feature", "F1", "F2", "Distance to Edge"))),
    /**
     * Rows of bricks in x and y of Vector × Scale, Brick Width by Row Height, every other row moved by Offset of
     * a brick. Each brick gets its own blend of Color1 and Color2 (Bias pushes towards Color1 at -1 or Color2 at
     * 1); gaps of Mortar Size show Mortar. Fac is 1 on mortar, else 0.
     */
    BRICK_TEXTURE("Brick Texture", NodeCategory.TEXTURE, 180,
            List.of(implicit("Vector", UV), color("Color1", 0.8f, 0.8f, 0.8f), color("Color2", 0.2f, 0.2f, 0.2f),
                    color("Mortar", 0, 0, 0), number("Scale", 5, 0, 1000), number("Mortar Size", 0.02f, 0, 0.125f),
                    number("Bias", 0, -1, 1), number("Brick Width", 0.5f, 0.01f, 100), number("Row Height", 0.25f, 0.01f, 100)),
            List.of(out("Color", COLOR), out("Fac", FLOAT)), List.of(NodeSetting.number("Offset", 0.5f, 0, 1))),
    /** Alternating cubes of Color1 and Color2, 1 / Scale wide in Vector's units. Fac is 1 on Color1, else 0. */
    CHECKER_TEXTURE("Checker Texture", NodeCategory.TEXTURE, 160,
            List.of(implicit("Vector", UV), color("Color1", 0.8f, 0.8f, 0.8f), color("Color2", 0.2f, 0.2f, 0.2f),
                    number("Scale", 5, 0, 1000)),
            List.of(out("Color", COLOR), out("Fac", FLOAT)), List.of()),
    /**
     * Fac from Vector (x, y, z), clamped to 0..1. Linear: x. Quadratic: x². Easing: smooth step of x. Diagonal:
     * (x + y) / 2. Spherical: 1 - length. Radial: the angle around the z axis / 2π. Color: Fac as grey.
     */
    GRADIENT_TEXTURE("Gradient Texture", NodeCategory.TEXTURE, 160, List.of(implicit("Vector", UV)),
            List.of(out("Color", COLOR), out("Fac", FLOAT)),
            List.of(NodeSetting.choice("Type", "Linear", "Quadratic", "Easing", "Diagonal", "Spherical", "Radial"))),
    /**
     * Bands along x (or rings around the z axis) of Vector × Scale, wavy by noise: Distortion is its strength,
     * Detail its octaves and Detail Scale its size. Profile: the shape of one wave. Fac within 0..1, Color: grey.
     */
    WAVE_TEXTURE("Wave Texture", NodeCategory.TEXTURE, 160,
            List.of(implicit("Vector", UV), number("Scale", 5, 0, 1000), number("Distortion", 0, 0, 100),
                    number("Detail", 2, 0, 15), number("Detail Scale", 1, 0, 100)),
            List.of(out("Color", COLOR), out("Fac", FLOAT)),
            List.of(NodeSetting.choice("Type", "Bands", "Rings"), NodeSetting.choice("Profile", "Sine", "Saw", "Triangle"))),

    // ---- Color -------------------------------------------------------------------------------------------

    /** B over A with the Blending mode, as much as Factor says (0 = A only), as Blender's Mix node for colours. */
    MIX_COLOR("Mix Color", NodeCategory.COLOR, 160,
            List.of(number("Factor", 0.5f, 0, 1), color("A", 0.5f, 0.5f, 0.5f), color("B", 0.5f, 0.5f, 0.5f)),
            List.of(out("Result", COLOR)),
            List.of(NodeSetting.choice("Blending", "Mix", "Darken", "Multiply", "Color Burn", "Lighten", "Screen",
                    "Color Dodge", "Add", "Overlay", "Soft Light", "Linear Light", "Difference", "Subtract", "Divide"),
                    NodeSetting.toggle("Clamp Result", false))),
    /** mix(Color, 1 - Color, Fac). */
    INVERT("Invert Color", NodeCategory.COLOR, 150, List.of(number("Fac", 1, 0, 1), color("Color", 0, 0, 0)),
            List.of(out("Color", COLOR)), List.of()),
    /** In HSV: hue moved by Hue - 0.5, saturation and value multiplied; the result mixed with Color by Fac. */
    HUE_SATURATION("Hue/Saturation/Value", NodeCategory.COLOR, 170,
            List.of(number("Hue", 0.5f, 0, 1), number("Saturation", 1, 0, 2), number("Value", 1, 0, 2),
                    number("Fac", 1, 0, 1), color("Color", 0.8f, 0.8f, 0.8f)),
            List.of(out("Color", COLOR)), List.of()),
    /** As in Blender: a = 1 + Contrast, b = Bright - Contrast / 2, result max(a × Color + b, 0). */
    BRIGHT_CONTRAST("Brightness/Contrast", NodeCategory.COLOR, 170,
            List.of(color("Color", 1, 1, 1), number("Bright", 0, -100, 100), number("Contrast", 0, -100, 100)),
            List.of(out("Color", COLOR)), List.of()),

    // ---- Vector ------------------------------------------------------------------------------------------

    /**
     * R turns by Rotation in degrees, X then Y then Z, as object rotations (R = Rz·Ry·Rx). Point:
     * R·(Vector × Scale) + Location. Texture: the inverse of Point. Vector: R·(Vector × Scale). Normal:
     * normalize(R·(Vector / Scale)). Point with Scale (tu, tv, 1), Rotation (0, 0, -θ) and Location (ou, ov, 0)
     * moves UVs exactly like a texture's UvTransform(ou, ov, tu, tv, θ).
     */
    MAPPING("Mapping", NodeCategory.VECTOR, 170,
            List.of(implicit("Vector", UV), vector("Location", 0, 0, 0), vector("Rotation", 0, 0, 0), vector("Scale", 1, 1, 1)),
            List.of(out("Vector", VECTOR)), List.of(NodeSetting.choice("Type", "Point", "Texture", "Vector", "Normal"))),
    /**
     * A tangent-space normal map image (OpenGL convention: green points to the top of the image) linked into
     * Color, bent by Strength exactly like a material's normal map with that Normal strength. Its tangents
     * belong to the chosen UV Map, so read the image with the same UVs, without rotation.
     */
    NORMAL_MAP("Normal Map", NodeCategory.VECTOR, 160, List.of(number("Strength", 1, 0, 10), color("Color", 0.5f, 0.5f, 1)),
            List.of(out("Normal", VECTOR)), List.of(NodeSetting.choice("UV Map", "UV", "UV 2"))),
    /**
     * Bumps from Height: Normal tilted by how fast Height × Distance changes across the surface (screen-space
     * derivatives), mixed with the unbent Normal by Strength. Invert turns bumps into dents.
     */
    BUMP("Bump", NodeCategory.VECTOR, 160,
            List.of(number("Strength", 1, 0, 1), number("Distance", 1, 0, 1000),
                    number("Height", 1, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY), implicit("Normal", NORMAL)),
            List.of(out("Normal", VECTOR)), List.of(NodeSetting.toggle("Invert", false))),
    /**
     * Per component on Vector and Vector 2, as Blender's Vector Math. Dot Product, Distance and Length give Value
     * (Vector is then 0); the others give Vector (Value is then 0). Scale multiplies Vector by Scale; division by
     * 0 gives 0.
     */
    VECTOR_MATH("Vector Math", NodeCategory.VECTOR, 160,
            List.of(vector("Vector", 0, 0, 0), vector("Vector 2", 0, 0, 0),
                    number("Scale", 1, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY)),
            List.of(out("Vector", VECTOR), out("Value", FLOAT)),
            List.of(NodeSetting.choice("Operation", "Add", "Subtract", "Multiply", "Divide", "Cross Product",
                    "Dot Product", "Distance", "Length", "Scale", "Normalize", "Absolute", "Minimum", "Maximum",
                    "Floor", "Fraction", "Sine", "Cosine"))),

    // ---- Converter ---------------------------------------------------------------------------------------

    /**
     * As Blender's Math node: Multiply Add is Value × Value 2 + Value 3, Logarithm takes Value 2 as the base,
     * Less Than and Greater Than give 1 or 0, Modulo keeps the sign of Value (fmod), angles are in radians, and
     * an undefined result (dividing by 0, root of a negative number) is 0. Clamp limits the result to 0..1.
     */
    MATH("Math", NodeCategory.CONVERTER, 150,
            List.of(number("Value", 0.5f, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY),
                    number("Value 2", 0.5f, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY),
                    number("Value 3", 0, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY)),
            List.of(out("Value", FLOAT)),
            List.of(NodeSetting.choice("Operation", "Add", "Subtract", "Multiply", "Divide", "Multiply Add", "Power",
                    "Logarithm", "Square Root", "Absolute", "Minimum", "Maximum", "Less Than", "Greater Than", "Sign",
                    "Round", "Floor", "Ceil", "Fraction", "Modulo", "Sine", "Cosine", "Tangent"),
                    NodeSetting.toggle("Clamp", false))),
    /**
     * Value moved from From Min..From Max to To Min..To Max; the smooth steps ease in and out between them.
     * Clamp keeps the result within the To range.
     */
    MAP_RANGE("Map Range", NodeCategory.CONVERTER, 160,
            List.of(number("Value", 1, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY),
                    number("From Min", 0, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY),
                    number("From Max", 1, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY),
                    number("To Min", 0, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY),
                    number("To Max", 1, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY)),
            List.of(out("Result", FLOAT)),
            List.of(NodeSetting.choice("Interpolation", "Linear", "Smooth Step", "Smoother Step"),
                    NodeSetting.toggle("Clamp", true))),
    /** Value limited to Min..Max. */
    CLAMP("Clamp", NodeCategory.CONVERTER, 150,
            List.of(number("Value", 1, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY),
                    number("Min", 0, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY),
                    number("Max", 1, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY)),
            List.of(out("Result", FLOAT)), List.of()),
    /**
     * The ramp's colour and alpha at Fac (clamped to 0..1). Linear blends neighbouring stops, Constant keeps
     * the colour of the stop on the left, Ease blends with a smooth step. Outside the stops: the nearest one.
     */
    COLOR_RAMP("Color Ramp", NodeCategory.CONVERTER, 240, List.of(number("Fac", 0.5f, 0, 1)),
            List.of(out("Color", COLOR), out("Alpha", FLOAT)), List.of(NodeSetting.ramp("Ramp"))),
    /** Luminance: 0.2126 R + 0.7152 G + 0.0722 B. */
    RGB_TO_BW("RGB to BW", NodeCategory.CONVERTER, 150, List.of(color("Color", 0.5f, 0.5f, 0.5f)),
            List.of(out("Val", FLOAT)), List.of()),
    /** The three channels of a linear colour. */
    SEPARATE_COLOR("Separate Color", NodeCategory.CONVERTER, 150, List.of(color("Color", 0.8f, 0.8f, 0.8f)),
            List.of(out("Red", FLOAT), out("Green", FLOAT), out("Blue", FLOAT)), List.of()),
    /** A linear colour from three channels. */
    COMBINE_COLOR("Combine Color", NodeCategory.CONVERTER, 150,
            List.of(number("Red", 0, 0, 1), number("Green", 0, 0, 1), number("Blue", 0, 0, 1)),
            List.of(out("Color", COLOR)), List.of()),
    /** The three parts of a vector. */
    SEPARATE_XYZ("Separate XYZ", NodeCategory.CONVERTER, 150, List.of(vector("Vector", 0, 0, 0)),
            List.of(out("X", FLOAT), out("Y", FLOAT), out("Z", FLOAT)), List.of()),
    /** A vector from three parts. */
    COMBINE_XYZ("Combine XYZ", NodeCategory.CONVERTER, 150,
            List.of(number("X", 0, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY),
                    number("Y", 0, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY),
                    number("Z", 0, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY)),
            List.of(out("Vector", VECTOR)), List.of());

    private final String label;
    private final NodeCategory category;
    private final int width;
    private final List<NodeSocket> inputs;
    private final List<NodeSocket> outputs;
    private final List<NodeSetting> settings;

    NodeType(String label, NodeCategory category, int width, List<NodeSocket> inputs, List<NodeSocket> outputs,
            List<NodeSetting> settings) {
        this.label = label;
        this.category = category;
        this.width = width;
        this.inputs = inputs;
        this.outputs = outputs;
        this.settings = settings;
    }

    /** The title of the node, as in Blender. */
    public String label() {
        return label;
    }

    public NodeCategory category() {
        return category;
    }

    /** How wide the editor should draw the node, in pixels at 100 % zoom. */
    public int width() {
        return width;
    }

    public List<NodeSocket> inputs() {
        return inputs;
    }

    public List<NodeSocket> outputs() {
        return outputs;
    }

    public List<NodeSetting> settings() {
        return settings;
    }

    /** The input with this name; throws if there is none. */
    public NodeSocket input(String name) {
        return find(inputs, name, NodeSocket::name, "input");
    }

    /** The output with this name; throws if there is none. */
    public NodeSocket output(String name) {
        return find(outputs, name, NodeSocket::name, "output");
    }

    /** The setting with this name; throws if there is none. */
    public NodeSetting setting(String name) {
        return find(settings, name, NodeSetting::name, "setting");
    }

    public boolean hasInput(String name) {
        return inputs.stream().anyMatch(socket -> socket.name().equals(name));
    }

    public boolean hasOutput(String name) {
        return outputs.stream().anyMatch(socket -> socket.name().equals(name));
    }

    private <T> T find(List<T> items, String name, Function<T, String> nameOf, String kind) {
        for (T item : items) {
            if (nameOf.apply(item).equals(name)) {
                return item;
            }
        }
        throw new IllegalArgumentException(label + " has no " + kind + " named '" + name + "'");
    }
}
