package com.simplerender.trace;

import com.simplerender.math.Vector3f;
import com.simplerender.scene.Light;
import com.simplerender.scene.SceneSnapshot.LightItem;
import java.util.Arrays;
import java.util.List;

/**
 * The lights of the scene, exactly as bright as {@code lighting.glsl} makes them. For soft shadows they have a size,
 * chosen from {@link Light#shadowSoftness} so that the shadows are about as soft as those of {@code shadow.glsl}.
 * The size moves only where a shadow ray goes: how brightly a point is lit does not depend on it.
 */
final class Lamps {
    /** The renderer shows only this many, {@code MAX_LIGHTS} of {@code lighting.glsl}. */
    private static final int MAX_LIGHTS = 16;
    /** Tangent of the angular radius of a sun at softness 1: a metre behind what throws it, as soft as in the view. */
    private static final float SUN_SPREAD = 0.15f;
    /** Radius of the bulb of a point or spot light at softness 1, in metres. */
    private static final float BULB_RADIUS = 0.2f;

    /**
     * @param color    intensity * pi, for {@code AREA} also divided by the area: see {@code LightUniforms}
     * @param softness {@code SUN}: tangent of the angle of its radius; {@code POINT} and {@code SPOT}: radius in
     *                 metres; {@code AREA}: size of what throws the shadows, 1 = the lamp
     * @param area     of an {@code AREA} light
     * @param normal   of the plane of an {@code AREA} light, on the side that shines
     */
    record Lamp(Light.Type type, Vector3f color, Vector3f position, Vector3f direction, float range, float cosOuter,
            float cosInner, Vector3f axisX, Vector3f axisZ, float area, Vector3f normal, float softness,
            boolean castsShadow) {
    }

    /**
     * Light arriving at a point from one direction.
     *
     * @param direction towards the lamp, unit length: what the surface is shaded with
     * @param shadow    towards the part of the lamp whose view decides the shadow, unit length
     * @param distance  how far the shadow ray has to go
     * @param light     for a small lamp: the light; for an area light: its radiance divided by {@code pdf}
     * @param pdf       per steradian, for an area light; 0 for the others, which only this way can reach
     */
    record Sample(Vector3f direction, Vector3f shadow, float distance, Vector3f light, float pdf) {
    }

    private final Lamp[] lamps;
    private final boolean areaLamps;

    Lamps(List<LightItem> items) {
        lamps = items.stream().limit(MAX_LIGHTS).map(Lamps::prepare).toArray(Lamp[]::new);
        areaLamps = Arrays.stream(lamps).anyMatch(lamp -> lamp.type() == Light.Type.AREA);
    }

    int size() {
        return lamps.length;
    }

    /** Whether there is a lamp that a ray can run into. */
    boolean hasAreaLamps() {
        return areaLamps;
    }

    Lamp get(int index) {
        return lamps[index];
    }

    /** How much a lamp may give at a point, to choose one of them. Never 0 if it gives any light. */
    float importance(int index, Vector3f point) {
        Lamp lamp = lamps[index];
        float brightness = Colors.luminance(lamp.color());
        if (lamp.type() == Light.Type.SUN) {
            return brightness;
        }
        Vector3f to = lamp.position().subtract(point);
        float distance = to.length();
        if (distance >= lamp.range()) {
            return lamp.type() == Light.Type.AREA ? 0.001f * brightness : 0.0f;
        }
        float size = lamp.type() == Light.Type.AREA ? lamp.area() : 1.0f;
        return brightness * size * window(distance, lamp.range()) / Math.max(distance * distance, 1.0f) + 1e-6f;
    }

    /** The light of a lamp at a point, or {@code null} if it gives none there. */
    Sample sample(int index, Vector3f point, float first, float second) {
        Lamp lamp = lamps[index];
        return switch (lamp.type()) {
            case SUN -> sun(lamp, first, second);
            case POINT, SPOT -> bulb(lamp, point, first, second);
            case AREA -> area(lamp, point, first * 2 - 1, second * 2 - 1);
        };
    }

    /** The light of an area lamp that a ray from a point runs into, or {@code null}. */
    Sample hit(int index, Vector3f point, Vector3f direction) {
        Lamp lamp = lamps[index];
        if (lamp.type() != Light.Type.AREA) {
            return null;
        }
        float towards = direction.dot(lamp.normal());
        float height = lamp.position().subtract(point).dot(lamp.normal());
        if (towards >= -1e-6f || height >= 0.0f) {
            return null;
        }
        Vector3f offset = point.add(direction.scale(height / towards)).subtract(lamp.position());
        float u = offset.dot(lamp.axisX()) / lamp.axisX().dot(lamp.axisX());
        float v = offset.dot(lamp.axisZ()) / lamp.axisZ().dot(lamp.axisZ());
        return Math.abs(u) <= 1.0f && Math.abs(v) <= 1.0f ? area(lamp, point, u, v) : null;
    }

    private static Sample sun(Lamp lamp, float first, float second) {
        Vector3f towards = lamp.direction().scale(-1.0f);
        Vector3f shadow = towards;
        if (lamp.softness() > 0.0f) {
            shadow = towards.add(onDisc(towards, lamp.softness(), first, second)).normalize();
        }
        return new Sample(towards, shadow, Float.MAX_VALUE, lamp.color(), 0.0f);
    }

    private static Sample bulb(Lamp lamp, Vector3f point, float first, float second) {
        Vector3f to = lamp.position().subtract(point);
        float distance = to.length();
        Vector3f towards = to.scale(1.0f / Math.max(distance, 1e-4f));
        float attenuation = window(distance, lamp.range()) / Math.max(distance * distance, 1e-2f);
        if (lamp.type() == Light.Type.SPOT) {
            float t = Math.clamp((-towards.dot(lamp.direction()) - lamp.cosOuter())
                    / (lamp.cosInner() - lamp.cosOuter()), 0.0f, 1.0f);
            attenuation *= t * t;
        }
        if (attenuation <= 0.0f) {
            return null;
        }
        float radius = Math.min(lamp.softness(), 0.5f * distance);
        Vector3f shadow = to.add(onDisc(towards, radius, first, second));
        float length = shadow.length();
        return new Sample(towards, shadow.scale(1.0f / Math.max(length, 1e-6f)), length,
                lamp.color().scale(attenuation), 0.0f);
    }

    private static Sample area(Lamp lamp, Vector3f point, float u, float v) {
        Vector3f middle = lamp.position().subtract(point);
        float distance = middle.length();
        if (middle.dot(lamp.direction()) >= 0.0f || distance >= lamp.range()) {
            return null;
        }
        Vector3f side = lamp.axisX().scale(u).add(lamp.axisZ().scale(v));
        Vector3f to = middle.add(side);
        float squared = to.dot(to);
        if (!(squared > 1e-10f)) {
            return null;
        }
        Vector3f towards = to.scale(1.0f / (float) Math.sqrt(squared));
        float cosine = -towards.dot(lamp.normal());
        if (cosine <= 1e-5f) {
            return null;
        }
        float pdf = squared / (cosine * lamp.area());
        Vector3f shadow = middle.add(side.scale(lamp.softness()));
        float length = shadow.length();
        return new Sample(towards, shadow.scale(1.0f / Math.max(length, 1e-6f)), length,
                lamp.color().scale(window(distance, lamp.range()) / pdf), pdf);
    }

    /** A point of a disc that faces {@code axis}, spread evenly. */
    private static Vector3f onDisc(Vector3f axis, float radius, float first, float second) {
        Vector3f other = Math.abs(axis.y()) < 0.9f ? new Vector3f(0, 1, 0) : new Vector3f(1, 0, 0);
        Vector3f x = axis.cross(other).normalize();
        Vector3f y = axis.cross(x);
        float r = radius * (float) Math.sqrt(first);
        double angle = 2 * Math.PI * second;
        return x.scale(r * (float) Math.cos(angle)).add(y.scale(r * (float) Math.sin(angle)));
    }

    /** 1 up close, fading smoothly to 0 at the range of the light. */
    private static float window(float distance, float range) {
        float x = distance / Math.max(range, 1e-3f);
        float w = Math.clamp(1.0f - x * x * x * x, 0.0f, 1.0f);
        return w * w;
    }

    private static Lamp prepare(LightItem item) {
        Light light = item.light();
        float brightness = light.intensity() * (float) Math.PI;
        Vector3f direction = item.direction();
        Vector3f axisX = Vector3f.ZERO;
        Vector3f axisZ = Vector3f.ZERO;
        Vector3f normal = direction;
        float area = 0.0f;
        float softness = light.shadowSoftness();
        switch (light.type()) {
            case SUN -> softness *= SUN_SPREAD;
            case POINT, SPOT -> softness *= BULB_RADIUS;
            case AREA -> {
                float[] m = item.modelMatrix();
                axisX = new Vector3f(m[0], m[1], m[2]).scale(light.width() / 2);
                axisZ = new Vector3f(m[8], m[9], m[10]).scale(light.height() / 2);
                brightness /= Math.max(4 * axisX.length() * axisZ.length(), 1e-4f);
                area = Math.max(4 * axisX.cross(axisZ).length(), 1e-4f);
                Vector3f across = axisX.cross(axisZ).normalize();
                normal = across.dot(direction) < 0 ? across.scale(-1.0f) : across;
                softness *= 2; // 0.5 is the lamp as it is
            }
        }
        float outer = (float) Math.cos(Math.toRadians(Math.min(light.outerAngleDegrees(), 80.0f)));
        float inner = (float) Math.cos(Math.toRadians(light.innerAngleDegrees()));
        return new Lamp(light.type(), light.color().scale(brightness), item.position(), direction, light.range(),
                outer, Math.max(inner, outer + 1e-3f), axisX, axisZ, area, normal, softness, light.castsShadow());
    }
}
