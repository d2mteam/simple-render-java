package com.simplerender.render;

import com.simplerender.math.Vector3f;
import com.simplerender.render.gl.ShaderProgram;
import com.simplerender.scene.Light;
import com.simplerender.scene.SceneSnapshot.LightItem;
import java.util.List;

/** Hands the lights of the scene to {@code lighting.glsl}. */
final class LightUniforms {
    /** Same as in {@code lighting.glsl}. */
    static final int MAX_LIGHTS = 16;

    private LightUniforms() {
    }

    /** Sets everything {@code lighting.glsl} needs. {@code shader} must be in use. */
    static void set(ShaderProgram shader, List<LightItem> lights, ShadowMaps shadows) {
        int count = Math.min(lights.size(), MAX_LIGHTS);
        shader.setInt("uLightCount", count);
        for (int i = 0; i < count; i++) {
            LightItem item = lights.get(i);
            Light light = item.light();
            String name = "uLights[" + i + "].";
            // A white surface facing the light shows exactly its intensity (the shader divides by pi).
            float brightness = light.intensity() * (float) Math.PI;
            if (light.type() == Light.Type.AREA) {
                // From the middle to two edges. The columns of the matrix include the object's scale.
                Vector3f axisX = column(item, 0).scale(light.width() / 2);
                Vector3f axisZ = column(item, 2).scale(light.height() / 2);
                // The same light spread over a larger lamp makes the lamp itself less bright.
                brightness /= Math.max(4 * axisX.length() * axisZ.length(), 1e-4f);
                shader.setVec3(name + "axisX", axisX);
                shader.setVec3(name + "axisZ", axisZ);
            }
            shader.setInt(name + "type", light.type().ordinal());
            shader.setVec3(name + "color", light.color().scale(brightness));
            shader.setVec3(name + "position", item.position());
            shader.setVec3(name + "direction", item.direction());
            shader.setFloat(name + "range", light.range());
            float outer = (float) Math.cos(Math.toRadians(Math.min(light.outerAngleDegrees(), 80.0f)));
            float inner = (float) Math.cos(Math.toRadians(light.innerAngleDegrees()));
            shader.setFloat(name + "cosOuterAngle", outer);
            shader.setFloat(name + "cosInnerAngle", Math.max(inner, outer + 1e-3f));
            shader.setInt(name + "shadowLayer", shadows.firstLayer(i));
            shader.setFloat(name + "shadowSoftness", light.shadowSoftness());
        }
    }

    private static Vector3f column(LightItem item, int index) {
        float[] m = item.modelMatrix();
        return new Vector3f(m[index * 4], m[index * 4 + 1], m[index * 4 + 2]);
    }
}
