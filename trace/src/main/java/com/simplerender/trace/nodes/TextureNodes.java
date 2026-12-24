package com.simplerender.trace.nodes;

import static com.simplerender.trace.nodes.GlslMath.mix;

import com.simplerender.asset.SamplerData;
import com.simplerender.asset.node.NodeValue;
import com.simplerender.trace.Image;

/** The Texture nodes; the patterns themselves are in {@link Noise}, {@link Voronoi} and {@link Patterns}. */
final class TextureNodes {
    private TextureNodes() {
    }

    static void compile(NodeCompiler c) {
        switch (c.node().type()) {
            case IMAGE_TEXTURE -> image(c);
            case NOISE_TEXTURE -> noise(c);
            case VORONOI_TEXTURE -> voronoi(c);
            case BRICK_TEXTURE -> brick(c);
            case CHECKER_TEXTURE -> checker(c);
            case GRADIENT_TEXTURE -> {
                int type = c.choiceIndex("Type");
                int vector = c.in("Vector");
                int fac = c.out("Fac");
                int color = c.out("Color");
                c.step((p, r) -> {
                    float value = Patterns.gradient(type, r.get(vector), r.get(vector + 1), r.get(vector + 2));
                    r.set(fac, value);
                    r.set(color, value, value, value);
                });
            }
            case WAVE_TEXTURE -> wave(c);
            default -> throw new IllegalStateException("Not a texture node: " + c.node().type());
        }
    }

    /** Without an image the node gives magenta, as in Blender. */
    private static void image(NodeCompiler c) {
        NodeValue.Image setting = (NodeValue.Image) c.node().setting("Image");
        if (setting.texture() == null) {
            int color = c.out("Color");
            int alpha = c.out("Alpha");
            c.step((p, r) -> {
                r.set(color, 1.0f, 0.0f, 1.0f);
                r.set(alpha, 1.0f);
            });
            return;
        }
        Image image = c.image(setting.texture());
        SamplerData sampler = sampler(c);
        int vector = c.in("Vector");
        int color = c.out("Color");
        int alpha = c.out("Alpha");
        c.step((p, r) -> {
            float[] texel = new float[4];
            image.sample(sampler, r.get(vector), r.get(vector + 1), texel);
            r.set(color, texel[0], texel[1], texel[2]);
            r.set(alpha, texel[3]);
        });
    }

    private static SamplerData sampler(NodeCompiler c) {
        boolean closest = c.node().choice("Interpolation").equals("Closest");
        int wrap = switch (c.node().choice("Extension")) {
            case "Extend" -> SamplerData.CLAMP_TO_EDGE;
            case "Mirror" -> SamplerData.MIRRORED_REPEAT;
            default -> SamplerData.REPEAT;
        };
        return new SamplerData(closest ? SamplerData.NEAREST : SamplerData.LINEAR_MIPMAP_LINEAR,
                closest ? SamplerData.NEAREST : SamplerData.LINEAR, wrap, wrap);
    }

    private static void noise(NodeCompiler c) {
        int vector = c.in("Vector");
        int scale = c.in("Scale");
        int detail = c.in("Detail");
        int roughness = c.in("Roughness");
        int distortion = c.in("Distortion");
        // The second and third noise cost twice as much as Fac.
        boolean colored = c.isRead("Color");
        int fac = c.out("Fac");
        int color = c.out("Color");
        c.step((p, r) -> {
            float x = r.get(vector) * r.get(scale);
            float y = r.get(vector + 1) * r.get(scale);
            float z = r.get(vector + 2) * r.get(scale);
            float strength = r.get(distortion);
            if (strength != 0.0f) {
                float dx = Noise.perlin(x + 7.3f, y, z);
                float dy = Noise.perlin(x, y + 13.1f, z);
                float dz = Noise.perlin(x, y, z + 29.7f);
                x += strength * dx;
                y += strength * dy;
                z += strength * dz;
            }
            float value = Noise.unit(x, y, z, r.get(detail), r.get(roughness));
            r.set(fac, value);
            if (colored) {
                r.set(color, value, Noise.unit(x + 17.3f, y + 31.7f, z + 7.1f, r.get(detail), r.get(roughness)),
                        Noise.unit(x + 53.1f, y + 11.9f, z + 29.3f, r.get(detail), r.get(roughness)));
            }
        });
    }

    private static void voronoi(NodeCompiler c) {
        int feature = c.choiceIndex("Feature");
        int vector = c.in("Vector");
        int scale = c.in("Scale");
        int randomness = c.in("Randomness");
        int distance = c.out("Distance");
        int color = c.out("Color");
        int position = c.out("Position");
        c.step((p, r) -> Voronoi.cell(r, vector, r.get(scale), r.get(randomness), feature, distance, color, position));
    }

    private static void brick(NodeCompiler c) {
        int color1 = c.in("Color1");
        int color2 = c.in("Color2");
        int mortar = c.in("Mortar");
        int vector = c.in("Vector");
        int scale = c.in("Scale");
        int mortarSize = c.in("Mortar Size");
        int bias = c.in("Bias");
        int width = c.in("Brick Width");
        int height = c.in("Row Height");
        float offset = c.number("Offset");
        int color = c.out("Color");
        int fac = c.out("Fac");
        c.step((p, r) -> {
            float x = r.get(vector) * r.get(scale);
            float y = r.get(vector + 1) * r.get(scale);
            float w = r.get(width);
            float h = r.get(height);
            float row = (float) Math.floor(y / h);
            float shifted = x + (GlslMath.mod(row, 2.0f) == 1.0f ? offset * w : 0.0f);
            float brick = (float) Math.floor(shifted / w);
            float inX = shifted - brick * w;
            float inY = y - row * h;
            float tint = GlslMath.clamp(Noise.hashX(brick, row, 3.7f) + r.get(bias), 0.0f, 1.0f);
            float edge = Math.min(Math.min(inX, inY), Math.min(w - inX, h - inY));
            float onMortar = edge < r.get(mortarSize) ? 1.0f : 0.0f;
            for (int i = 0; i < 3; i++) {
                r.set(color + i, mix(mix(r.get(color1 + i), r.get(color2 + i), tint), r.get(mortar + i), onMortar));
            }
            r.set(fac, onMortar);
        });
    }

    private static void checker(NodeCompiler c) {
        int color1 = c.in("Color1");
        int color2 = c.in("Color2");
        int vector = c.in("Vector");
        int scale = c.in("Scale");
        int color = c.out("Color");
        int fac = c.out("Fac");
        c.step((p, r) -> {
            float check = Patterns.checker(r.get(vector) * r.get(scale), r.get(vector + 1) * r.get(scale),
                    r.get(vector + 2) * r.get(scale));
            for (int i = 0; i < 3; i++) {
                r.set(color + i, mix(r.get(color2 + i), r.get(color1 + i), check));
            }
            r.set(fac, check);
        });
    }

    private static void wave(NodeCompiler c) {
        boolean rings = c.choiceIndex("Type") == 1;
        int profile = c.choiceIndex("Profile");
        int vector = c.in("Vector");
        int scale = c.in("Scale");
        int distortion = c.in("Distortion");
        int detail = c.in("Detail");
        int detailScale = c.in("Detail Scale");
        int fac = c.out("Fac");
        int color = c.out("Color");
        c.step((p, r) -> {
            float value = Patterns.wave(r.get(vector) * r.get(scale), r.get(vector + 1) * r.get(scale),
                    r.get(vector + 2) * r.get(scale), r.get(distortion), r.get(detail), r.get(detailScale), rings,
                    profile);
            r.set(fac, value);
            r.set(color, value, value, value);
        });
    }
}
