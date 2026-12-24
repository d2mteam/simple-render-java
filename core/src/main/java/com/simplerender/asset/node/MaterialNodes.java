package com.simplerender.asset.node;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.SamplerData;
import com.simplerender.asset.TextureData;
import com.simplerender.asset.TextureMap;
import com.simplerender.asset.TextureSlot;
import com.simplerender.asset.UvTransform;
import com.simplerender.math.Vector3f;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Gives a material without nodes a node graph that looks the same, for the editor's "Use Nodes". */
public final class MaterialNodes {
    private static final float UV_X = -980;
    private static final float MAPPING_X = -780;
    private static final float IMAGE_X = -560;
    private static final float HELPER_X = -300;
    private static final float OUTPUT_X = 320;
    private static final float IMAGE_ROW = 235;
    private static final float MAPPING_ROW = 285; // of an image with a Mapping node, which is taller
    private static final float HELPER_GAP = 30;

    private MaterialNodes() {
    }

    /**
     * The material's values on a Principled BSDF, linked into a Material Output. Each texture becomes an Image
     * Texture node (maps that read the same image the same way share one), with a Mapping node for a UV
     * transform and a UV Map node for UV set 2. Single-value maps read their channel through Separate Color or
     * the image's Alpha, a value other than 1 multiplies its texture, and the normal map goes through a Normal
     * Map node. Alpha is linked only when the material is not opaque. The one difference: a rotated normal map
     * keeps the unrotated bump directions.
     */
    public static NodeGraph fromMaterial(MaterialData material) {
        return fromMaterial(material, Map.of());
    }

    /**
     * Like {@link #fromMaterial(MaterialData)}, with textures for the values that have none without nodes.
     *
     * @param more by the Principled BSDF's input that they multiply. For a number the slot's channel is read;
     *             for {@code Anisotropic Rotation}, red and green are a direction that turns with it, as in glTF
     */
    public static NodeGraph fromMaterial(MaterialData material, Map<String, TextureSlot> more) {
        return new Builder(material).build(more);
    }

    /** Images read the same way share one node. */
    private record ImageKey(TextureData texture, SamplerData sampler, int texCoord, UvTransform uvTransform) {
    }

    /** An output of a node: where a value comes from. */
    private record Source(long node, String socket) {
    }

    private static final class Builder {
        private final MaterialData material;
        private final List<ShaderNode> nodes = new ArrayList<>();
        private final List<NodeLink> links = new ArrayList<>();
        private final Map<ImageKey, Long> images = new HashMap<>();
        private final Map<Long, Long> separators = new HashMap<>(); // image node -> its Separate Color node
        private long nextId = 1;
        private float imageY;
        private float helperY;
        private long principled;

        Builder(MaterialData material) {
            this.material = material;
        }

        NodeGraph build(Map<String, TextureSlot> more) {
            principled = add(node(NodeType.PRINCIPLED_BSDF, 0, 0)
                    .withInput("Base Color", rgb(material.baseColor()))
                    .withInput("Metallic", scalar(material.metallic()))
                    .withInput("Roughness", scalar(material.roughness()))
                    .withInput("Subsurface", scalar(material.subsurface()))
                    .withInput("Specular", scalar(material.specular()))
                    .withInput("Specular Tint", scalar(material.specularTint()))
                    .withInput("Anisotropic", scalar(material.anisotropic()))
                    .withInput("Anisotropic Rotation", scalar(material.anisotropicRotation()))
                    .withInput("Sheen", scalar(material.sheen()))
                    .withInput("Sheen Roughness", scalar(material.sheenRoughness()))
                    .withInput("Sheen Tint", rgb(material.sheenColor()))
                    .withInput("Clearcoat", scalar(material.clearcoat()))
                    .withInput("Clearcoat Roughness", scalar(material.clearcoatRoughness()))
                    .withInput("Transmission", scalar(material.transmission()))
                    .withInput("IOR", scalar(material.ior()))
                    .withInput("Alpha", scalar(material.opacity()))
                    .withInput("Emission Color", rgb(material.emissiveColor()))
                    .withInput("Emission Strength", scalar(material.emissiveStrength())));
            long output = add(node(NodeType.MATERIAL_OUTPUT, OUTPUT_X, 0));
            link(new Source(principled, "BSDF"), output, "Surface");

            material.texture(TextureMap.BASE_COLOR)
                    .ifPresent(slot -> linkColor(slot, material.baseColor(), "Base Color"));
            material.texture(TextureMap.METALLIC)
                    .ifPresent(slot -> linkValue(channel(slot, "Metallic"), material.metallic(), "Metallic"));
            material.texture(TextureMap.ROUGHNESS)
                    .ifPresent(slot -> linkValue(channel(slot, "Roughness"), material.roughness(), "Roughness"));
            material.texture(TextureMap.NORMAL).ifPresent(this::linkNormal);
            material.texture(TextureMap.OCCLUSION).ifPresent(this::linkOcclusion);
            material.texture(TextureMap.EMISSIVE)
                    .ifPresent(slot -> linkColor(slot, material.emissiveColor(), "Emission Color"));
            if (material.alphaMode() != MaterialData.AlphaMode.OPAQUE) {
                linkAlpha();
            }
            more.forEach(this::linkMore);
            return new NodeGraph(nodes, links);
        }

        private void linkMore(String input, TextureSlot slot) {
            if (input.equals("Anisotropic Rotation")) {
                linkDirection(slot);
                return;
            }
            NodeValue factor = nodes.getFirst().input(input); // the Principled BSDF was added first
            if (factor instanceof NodeValue.Rgb color) {
                linkColor(slot, color.color(), input);
            } else {
                linkValue(channel(slot, input), ((NodeValue.Scalar) factor).value(), input);
            }
        }

        private void linkColor(TextureSlot slot, Vector3f factor, String input) {
            Source color = new Source(image(slot, input), "Color");
            if (!factor.equals(Vector3f.ONE)) {
                long mix = helper(node(NodeType.MIX_COLOR, HELPER_X, 0)
                        .withSetting("Blending", choice("Multiply"))
                        .withInput("Factor", scalar(1))
                        .withInput("B", rgb(factor)));
                link(color, mix, "A");
                color = new Source(mix, "Result");
            }
            link(color, principled, input);
        }

        private void linkValue(Source source, float factor, String input) {
            if (factor != 1) {
                long math = helper(node(NodeType.MATH, HELPER_X, 0)
                        .withSetting("Operation", choice("Multiply"))
                        .withInput("Value 2", scalar(factor)));
                link(source, math, "Value");
                source = new Source(math, "Value");
            }
            link(source, principled, input);
        }

        private void linkNormal(TextureSlot slot) {
            long normalMap = helper(node(NodeType.NORMAL_MAP, HELPER_X, 0)
                    .withInput("Strength", scalar(material.normalStrength()))
                    .withSetting("UV Map", choice(slot.texCoord() == 1 ? "UV 2" : "UV")));
            link(new Source(image(slot, "Normal"), "Color"), normalMap, "Color");
            link(new Source(normalMap, "Normal"), principled, "Normal");
        }

        /** The angle of the direction (red, green) × 2 - 1, added to the rotation. */
        private void linkDirection(TextureSlot slot) {
            long direction = helper(node(NodeType.MAPPING, HELPER_X, 0)
                    .withInput("Location", xyz(-1, -1, 0))
                    .withInput("Scale", xyz(2, 2, 0)));
            long turns = helper(node(NodeType.GRADIENT_TEXTURE, HELPER_X, 0).withSetting("Type", choice("Radial")));
            long degrees = helper(node(NodeType.MATH, HELPER_X, 0)
                    .withSetting("Operation", choice("Multiply Add"))
                    .withInput("Value 2", scalar(360))
                    .withInput("Value 3", scalar(material.anisotropicRotation())));
            link(new Source(image(slot, "Anisotropic Rotation"), "Color"), direction, "Vector");
            link(new Source(direction, "Vector"), turns, "Vector");
            link(new Source(turns, "Fac"), degrees, "Value");
            link(new Source(degrees, "Value"), principled, "Anisotropic Rotation");
        }

        /** Occlusion = mix(1, map, strength) = map × strength + (1 - strength). */
        private void linkOcclusion(TextureSlot slot) {
            float strength = material.occlusionStrength();
            if (strength <= 0) {
                return;
            }
            Source occlusion = channel(slot, "Occlusion");
            if (strength != 1) {
                long math = helper(node(NodeType.MATH, HELPER_X, 0)
                        .withSetting("Operation", choice("Multiply Add"))
                        .withInput("Value 2", scalar(strength))
                        .withInput("Value 3", scalar(1 - strength)));
                link(occlusion, math, "Value");
                occlusion = new Source(math, "Value");
            }
            link(occlusion, principled, "Occlusion");
        }

        /** Alpha = opacity × the base colour image's alpha × the alpha map, as without nodes. */
        private void linkAlpha() {
            List<Source> factors = new ArrayList<>();
            material.texture(TextureMap.BASE_COLOR)
                    .ifPresent(slot -> factors.add(new Source(image(slot, "Base Color"), "Alpha")));
            material.texture(TextureMap.ALPHA).ifPresent(slot -> factors.add(channel(slot, "Alpha")));
            if (factors.isEmpty()) {
                return; // the opacity is already the Principled node's Alpha
            }
            Source alpha = factors.getFirst();
            for (Source next : factors.subList(1, factors.size())) {
                long math = helper(node(NodeType.MATH, HELPER_X, 0).withSetting("Operation", choice("Multiply")));
                link(alpha, math, "Value");
                link(next, math, "Value 2");
                alpha = new Source(math, "Value");
            }
            linkValue(alpha, material.opacity(), "Alpha");
        }

        /** Where a single-value map's number comes from: one channel of its image. */
        private Source channel(TextureSlot slot, String input) {
            long image = image(slot, input);
            if (slot.channel() == TextureSlot.Channel.ALPHA) {
                return new Source(image, "Alpha");
            }
            Long separate = separators.get(image);
            if (separate == null) {
                separate = helper(node(NodeType.SEPARATE_COLOR, HELPER_X, 0));
                link(new Source(image, "Color"), separate, "Color");
                separators.put(image, separate);
            }
            String socket = switch (slot.channel()) {
                case RED -> "Red";
                case GREEN -> "Green";
                default -> "Blue";
            };
            return new Source(separate, socket);
        }

        /** The Image Texture node for a slot, with its Mapping and UV Map nodes; named after its first use. */
        private long image(TextureSlot slot, String input) {
            ImageKey key = new ImageKey(slot.texture(), slot.sampler(), slot.texCoord(), slot.uvTransform());
            Long existing = images.get(key);
            if (existing != null) {
                return existing;
            }
            UvTransform transform = slot.uvTransform();
            float y = imageY;
            imageY += transform.equals(UvTransform.IDENTITY) ? IMAGE_ROW : MAPPING_ROW;
            String name = input + (slot.generator() != null ? " pattern" : " image");
            long image = add(node(NodeType.IMAGE_TEXTURE, IMAGE_X, y)
                    .withSetting("Image", new NodeValue.Image(slot.texture(), name))
                    .withSetting("Interpolation", choice(slot.sampler().magFilter() == SamplerData.NEAREST ? "Closest" : "Linear"))
                    .withSetting("Extension", choice(extension(slot.sampler().wrapS()))));
            images.put(key, image);

            Source uv = null;
            if (slot.texCoord() == 1) {
                uv = new Source(add(node(NodeType.UV_MAP, UV_X, y).withSetting("UV Map", choice("UV 2"))), "UV");
            }
            if (!transform.equals(UvTransform.IDENTITY)) {
                long mapping = add(node(NodeType.MAPPING, MAPPING_X, y)
                        .withInput("Location", xyz(transform.offsetU(), transform.offsetV(), 0))
                        .withInput("Rotation", xyz(0, 0, -transform.rotationDegrees()))
                        .withInput("Scale", xyz(transform.tilingU(), transform.tilingV(), 1)));
                if (uv != null) {
                    link(uv, mapping, "Vector");
                }
                uv = new Source(mapping, "Vector");
            }
            if (uv != null) {
                link(uv, image, "Vector");
            }
            return image;
        }

        private ShaderNode node(NodeType type, float x, float y) {
            return ShaderNode.of(nextId++, type, x, y);
        }

        private long add(ShaderNode node) {
            nodes.add(node);
            return node.id();
        }

        private void link(Source from, long toNode, String toSocket) {
            links.add(new NodeLink(from.node(), from.socket(), toNode, toSocket));
        }

        /** Adds a node to the helper column, under the ones before it. */
        private long helper(ShaderNode node) {
            long id = add(node.at(HELPER_X, helperY));
            helperY += height(node) + HELPER_GAP;
            return id;
        }
    }

    /** About how tall the editor draws a node: a header and a 24 px row per socket or setting, two for x, y and z. */
    private static float height(ShaderNode node) {
        int rows = node.shownOutputs().size() + node.type().settings().size();
        for (NodeSocket input : node.shownInputs()) {
            rows += input.defaultValue() instanceof NodeValue.Xyz ? 2 : 1;
        }
        return 42 + 24 * rows;
    }

    private static String extension(int wrap) {
        return switch (wrap) {
            case SamplerData.CLAMP_TO_EDGE -> "Extend";
            case SamplerData.MIRRORED_REPEAT -> "Mirror";
            default -> "Repeat";
        };
    }

    private static NodeValue scalar(float value) {
        return new NodeValue.Scalar(value);
    }

    private static NodeValue rgb(Vector3f color) {
        return new NodeValue.Rgb(color);
    }

    private static NodeValue xyz(float x, float y, float z) {
        return new NodeValue.Xyz(new Vector3f(x, y, z));
    }

    private static NodeValue choice(String option) {
        return new NodeValue.Choice(option);
    }
}
