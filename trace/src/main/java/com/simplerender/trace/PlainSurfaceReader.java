package com.simplerender.trace;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.TextureData;
import com.simplerender.asset.TextureMap;
import com.simplerender.asset.TextureSlot;
import com.simplerender.math.Vector3f;
import java.util.function.Function;

/** A material without nodes: {@code material.glsl} on the CPU. Occlusion maps are left out; rays find that out. */
final class PlainSurfaceReader implements SurfaceReader {
    /** A map of the material, ready to be read. */
    private record Map(Image image, TextureSlot slot, float[] rows) {
    }

    private final MaterialData material;
    private final Map[] maps = new Map[TextureMap.values().length];

    PlainSurfaceReader(MaterialData material, Function<TextureData, Image> images) {
        this.material = material;
        material.textures().forEach((map, slot) -> maps[map.ordinal()] =
                new Map(images.apply(slot.texture()), slot, slot.uvTransform().rows()));
    }

    @Override
    public boolean needsNeighbours() {
        Map normal = maps[TextureMap.NORMAL.ordinal()];
        return normal != null && normal.slot().texCoord() == 1;
    }

    @Override
    public Surface read(SurfacePoint point) {
        Surface s = new Surface(point);
        float[] texel = new float[4];
        float opacity = material.opacity();
        s.baseColor = material.baseColor();
        if (sample(TextureMap.BASE_COLOR, point, texel)) {
            s.baseColor = Colors.multiply(s.baseColor, new Vector3f(texel[0], texel[1], texel[2]));
            opacity *= texel[3];
        }
        s.opacity = opacity * channel(TextureMap.ALPHA, point, texel);
        s.metallic = Math.clamp(material.metallic() * channel(TextureMap.METALLIC, point, texel), 0.0f, 1.0f);
        s.roughness = Math.clamp(material.roughness() * channel(TextureMap.ROUGHNESS, point, texel), 0.0f, 1.0f);
        s.specular = material.specular();
        s.specularTint = material.specularTint();
        s.subsurface = material.subsurface();
        s.anisotropic = material.anisotropic();
        s.sheen = material.sheenColor().scale(material.sheen());
        s.sheenRoughness = material.sheenRoughness();
        s.clearcoat = material.clearcoat();
        s.clearcoatRoughness = material.clearcoatRoughness();
        s.transmission = material.transmission();
        s.ior = material.ior();
        double angle = Math.toRadians(material.anisotropicRotation());
        s.tangent = point.tangent().scale((float) Math.cos(angle))
                .add(point.bitangent().scale((float) Math.sin(angle)));
        s.emission = material.emissiveColor().scale(material.emissiveStrength());
        if (sample(TextureMap.EMISSIVE, point, texel)) {
            s.emission = Colors.multiply(s.emission, new Vector3f(texel[0], texel[1], texel[2]));
        }
        if (maps[TextureMap.NORMAL.ordinal()] != null) {
            // Seen from behind, a bump is a dent: the whole bent normal turns around.
            s.normal = normalFromMap(maps[TextureMap.NORMAL.ordinal()], point, texel).scale(point.side());
        }
        return s;
    }

    /** Puts the colour of a map at the point into {@code texel}; returns whether the slot has one. */
    private boolean sample(TextureMap map, SurfacePoint point, float[] texel) {
        Map m = maps[map.ordinal()];
        if (m == null) {
            return false;
        }
        boolean second = m.slot().texCoord() == 1;
        float u = second ? point.u1() : point.u0();
        float v = second ? point.v1() : point.v0();
        float[] rows = m.rows();
        m.image().sample(m.slot().sampler(), rows[0] * u + rows[1] * v + rows[2],
                rows[3] * u + rows[4] * v + rows[5], texel);
        return true;
    }

    private float channel(TextureMap map, SurfacePoint point, float[] texel) {
        return sample(map, point, texel) ? texel[maps[map.ordinal()].slot().channel().ordinal()] : 1.0f;
    }

    /** See {@code normalFromMap} in {@code material.glsl}, which explains it. */
    private Vector3f normalFromMap(Map map, SurfacePoint point, float[] texel) {
        Vector3f right = point.tangent().normalize();
        Vector3f top = point.bitangent().normalize();
        if (map.slot().texCoord() == 1 && point.right() != null) {
            Vector3f dx = point.right().position().subtract(point.position());
            Vector3f dy = point.up().position().subtract(point.position());
            float dxu = point.right().u1() - point.u1();
            float dxv = point.right().v1() - point.v1();
            float dyu = point.up().u1() - point.u1();
            float dyv = point.up().v1() - point.v1();
            float side = dxu * dyv - dyu * dxv < 0.0f ? -1.0f : 1.0f;
            Vector3f alongU = dx.scale(dyv).subtract(dy.scale(dxv)).scale(side);
            Vector3f againstV = dx.scale(dyu).subtract(dy.scale(dxu)).scale(side);
            if (alongU.dot(alongU) > 0.0f && againstV.dot(againstV) > 0.0f) {
                right = alongU.normalize();
                top = againstV.normalize();
            }
        }
        sample(TextureMap.NORMAL, point, texel);
        float x = (texel[0] * 2.0f - 1.0f) * material.normalStrength();
        float y = -(texel[1] * 2.0f - 1.0f) * material.normalStrength(); // V grows downwards
        float z = texel[2] * 2.0f - 1.0f;
        float[] rows = map.rows();
        float alongU = along(x, y, rows[0], rows[3]);
        float alongV = along(x, y, rows[1], rows[4]);
        return right.scale(alongU).subtract(top.scale(alongV))
                .add(point.meshNormal().scale(Math.max(z, 0.001f))).normalize();
    }

    private static float along(float x, float y, float axisX, float axisY) {
        float length = (float) Math.hypot(axisX + 1e-9f, axisY + 1e-9f);
        return (x * (axisX + 1e-9f) + y * (axisY + 1e-9f)) / length;
    }
}
