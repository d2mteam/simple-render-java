package com.simplerender.render.nodes;

import com.simplerender.asset.SamplerData;
import com.simplerender.asset.node.NodeValue;

/** GLSL for the Texture nodes; the patterns themselves are in {@code shaders/nodes}. */
final class TextureNodes {
    private TextureNodes() {
    }

    static void write(NodeContext c) {
        switch (c.node().type()) {
            case IMAGE_TEXTURE -> image(c);
            case NOISE_TEXTURE -> {
                c.use("nodes/noise.glsl");
                String noise = c.temporary("noise");
                c.line("vec3 %s = nodeNoiseTexture(%s, %s, %s, %s, %s);", noise, c.in("Vector"), c.in("Scale"),
                        c.in("Detail"), c.in("Roughness"), c.in("Distortion"));
                c.out("Fac", noise + ".x");
                c.out("Color", noise);
            }
            case VORONOI_TEXTURE -> {
                c.use("nodes/voronoi.glsl");
                String cell = c.temporary("cell");
                c.line("NodeVoronoi %s = nodeVoronoi(%s, %s, %s, %d);", cell, c.in("Vector"), c.in("Scale"),
                        c.in("Randomness"), c.choiceIndex("Feature"));
                c.out("Distance", cell + ".distance");
                c.out("Color", cell + ".color");
                c.out("Position", cell + ".position");
            }
            case BRICK_TEXTURE -> {
                c.use("nodes/patterns.glsl");
                String brick = c.temporary("brick");
                String color1 = c.in("Color1");
                String color2 = c.in("Color2");
                String mortar = c.in("Mortar");
                c.line("vec2 %s = nodeBrick(%s, %s, %s, %s, %s, %s, %s);", brick, c.in("Vector"), c.in("Scale"),
                        c.in("Mortar Size"), c.in("Bias"), c.in("Brick Width"), c.in("Row Height"), c.number("Offset"));
                c.out("Color", "mix(mix(%s, %s, %s.x), %s, %s.y)".formatted(color1, color2, brick, mortar, brick));
                c.out("Fac", brick + ".y");
            }
            case CHECKER_TEXTURE -> {
                c.use("nodes/patterns.glsl");
                String color1 = c.in("Color1");
                String color2 = c.in("Color2");
                String check = c.temporary("check");
                c.line("float %s = nodeChecker(%s, %s);", check, c.in("Vector"), c.in("Scale"));
                c.out("Color", "mix(%s, %s, %s)".formatted(color2, color1, check));
                c.out("Fac", check);
            }
            case GRADIENT_TEXTURE -> {
                c.use("nodes/patterns.glsl");
                String fac = c.out("Fac", "nodeGradient(%d, %s)".formatted(c.choiceIndex("Type"), c.in("Vector")));
                c.out("Color", "vec3(" + fac + ")");
            }
            case WAVE_TEXTURE -> {
                c.use("nodes/patterns.glsl");
                String fac = c.out("Fac", "nodeWave(%s, %s, %s, %s, %s, %d, %d)".formatted(c.in("Vector"),
                        c.in("Scale"), c.in("Distortion"), c.in("Detail"), c.in("Detail Scale"),
                        c.choiceIndex("Type"), c.choiceIndex("Profile")));
                c.out("Color", "vec3(" + fac + ")");
            }
            default -> throw new IllegalStateException("Not a texture node: " + c.node().type());
        }
    }

    /** Without an image the node gives magenta, as in Blender. */
    private static void image(NodeContext c) {
        NodeValue.Image image = (NodeValue.Image) c.node().setting("Image");
        String sampler = image.texture() == null ? null : c.addImage(image.texture(), sampler(c));
        if (sampler == null) {
            c.out("Color", "vec3(1.0, 0.0, 1.0)");
            c.out("Alpha", "1.0");
            return;
        }
        String texel = c.temporary("texel");
        c.line("vec4 %s = texture(%s, %s.xy);", texel, sampler, c.in("Vector"));
        c.out("Color", texel + ".rgb");
        c.out("Alpha", texel + ".a");
    }

    private static SamplerData sampler(NodeContext c) {
        boolean closest = c.node().choice("Interpolation").equals("Closest");
        int wrap = switch (c.node().choice("Extension")) {
            case "Extend" -> SamplerData.CLAMP_TO_EDGE;
            case "Mirror" -> SamplerData.MIRRORED_REPEAT;
            default -> SamplerData.REPEAT;
        };
        return new SamplerData(closest ? SamplerData.NEAREST : SamplerData.LINEAR_MIPMAP_LINEAR,
                closest ? SamplerData.NEAREST : SamplerData.LINEAR, wrap, wrap);
    }
}
