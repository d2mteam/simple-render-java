package com.simplerender.render;

import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.CameraSnapshot;
import com.simplerender.scene.Light;
import com.simplerender.scene.SceneSnapshot.LightItem;
import java.util.ArrayList;
import java.util.List;

/**
 * How a light looks at the scene to draw one shadow map. Lengths are in metres for a {@code SUN};
 * the other lights see everything grow with the distance, so for them it is metres per metre of distance.
 *
 * @param worldToClip column-major matrix
 * @param resolution  width and height of the map in pixels
 * @param texelSize   size of one pixel of the map
 * @param blurRadius  how far the edges of the shadow are blurred
 */
record ShadowView(float[] worldToClip, int resolution, float texelSize, float blurRadius) {
    static final int MAX_RESOLUTION = 2048;
    /** Distance from the light at which shadows begin. */
    static final float NEAR = 0.05f;
    /**
     * A {@code SUN} has one map for each part of the view, each covering a larger area than the one
     * before. These are the ends of the parts, as shares of the distance the camera can see.
     */
    static final float[] CASCADE_ENDS = { 0.06f, 0.16f, 0.4f, 1.0f };

    private static final int MIN_RESOLUTION = 256;
    /** The shader takes 16 samples, which look smooth up to this blur radius in pixels. */
    private static final float SMOOTH_BLUR_TEXELS = 8.0f;
    /** Blur radius of the sharpest shadow: hides the pixels of the map. */
    private static final float MIN_BLUR_TEXELS = 1.5f;
    /** Blur radius at {@code shadowSoftness} 1, for {@code SUN} and for {@code POINT} and {@code SPOT}. */
    private static final float SUN_BLUR = 0.15f;
    private static final float LAMP_BLUR = 0.06f;
    /** Objects up to this far outside of the visible area, towards the sun, still cast shadows into it. */
    private static final float SUN_DISTANCE = 1000.0f;
    /** Half the width of what an {@code AREA} light sees at 1 metre: nearly everything in front of it. */
    private static final float AREA_VIEW = 3.7f;
    /** The faces of a {@code POINT} light overlap a little, so blurring never needs two of them. */
    private static final float FACE_VIEW = 1.05f;

    /** View direction and up direction for each side of the cube around a {@code POINT} light. */
    private static final Vector3f[][] FACES = {
            { new Vector3f(1, 0, 0), new Vector3f(0, 1, 0) }, { new Vector3f(-1, 0, 0), new Vector3f(0, 1, 0) },
            { new Vector3f(0, 1, 0), new Vector3f(0, 0, 1) }, { new Vector3f(0, -1, 0), new Vector3f(0, 0, 1) },
            { new Vector3f(0, 0, 1), new Vector3f(0, 1, 0) }, { new Vector3f(0, 0, -1), new Vector3f(0, 1, 0) },
    };

    /** Everything a light needs for its shadows: four maps for {@code SUN}, six for {@code POINT}, else one. */
    static List<ShadowView> of(LightItem item, CameraSnapshot camera, float aspectRatio) {
        Light light = item.light();
        Vector3f up = perpendicular(item.direction());
        return switch (light.type()) {
            case SUN -> sunCascades(item, camera, aspectRatio);
            case POINT -> {
                List<ShadowView> faces = new ArrayList<>();
                for (Vector3f[] face : FACES) {
                    faces.add(lamp(item, face[0], face[1], FACE_VIEW, LAMP_BLUR * light.shadowSoftness()));
                }
                yield faces;
            }
            case SPOT -> {
                float view = (float) Math.tan(Math.toRadians(Math.min(light.outerAngleDegrees(), 80.0f)));
                yield List.of(lamp(item, item.direction(), up, view, LAMP_BLUR * light.shadowSoftness()));
            }
            // The shader works out the blur itself; it depends on how far away the shadow is thrown from.
            case AREA -> List.of(lamp(item, item.direction(), up, AREA_VIEW, 0.0f));
        };
    }

    /**
     * The matrix for reading the map in a shader: world space to texture coordinates and depth, all from 0 to 1.
     *
     * @param textureSize width of the texture; the map is in its lower left corner
     */
    float[] worldToTexture(int textureSize) {
        float half = 0.5f * resolution / textureSize;
        float[] clipToTexture = { half, 0, 0, 0, 0, half, 0, 0, 0, 0, 0.5f, 0, half, half, 0.5f, 1 };
        return Matrix4f.multiply(clipToTexture, worldToClip);
    }

    /** @param halfWidth how far the view reaches to each side at 1 metre from the light */
    private static ShadowView lamp(LightItem item, Vector3f direction, Vector3f up, float halfWidth, float blur) {
        Vector3f position = item.position();
        float[] view = Matrix4f.lookAt(position, position.add(direction), up);
        float far = Math.max(item.light().range(), 2 * NEAR);
        float[] projection = Matrix4f.perspective(2 * (float) Math.atan(halfWidth), 1.0f, NEAR, far);
        return create(Matrix4f.multiply(projection, view), 2 * halfWidth, blur);
    }

    private static List<ShadowView> sunCascades(LightItem item, CameraSnapshot camera, float aspectRatio) {
        Vector3f direction = item.direction();
        float[] view = Matrix4f.lookAt(Vector3f.ZERO, direction, perpendicular(direction));
        float blur = SUN_BLUR * item.light().shadowSoftness();
        // Distance from the view axis to the corner of the image, at 1 metre from the camera.
        double corner = Math.tan(Math.toRadians(camera.fovDegrees()) / 2) * Math.hypot(1, aspectRatio);
        List<ShadowView> cascades = new ArrayList<>();
        float start = camera.nearPlane();
        for (float share : CASCADE_ENDS) {
            float end = share * camera.farPlane();
            // A sphere around this part of the view. It stays the same size when the camera turns.
            double centerDistance = Math.min(end, 0.5 * (start + end) * (1 + corner * corner));
            float radius = blur + 1.01f * (float) Math.hypot(end - centerDistance, end * corner);
            Vector3f center = Matrix4f.transformPoint(view,
                    camera.position().add(camera.forward().scale((float) centerDistance)));

            // Moving the map only by whole pixels keeps the edges of shadows still when the camera moves.
            float texel = create(null, 2 * radius, blur).texelSize;
            float x = (float) Math.floor(center.x() / texel) * texel;
            float y = (float) Math.floor(center.y() / texel) * texel;
            float[] projection = Matrix4f.orthographic(x - radius, x + radius, y - radius, y + radius,
                    -center.z() - radius - SUN_DISTANCE, -center.z() + radius);
            cascades.add(create(Matrix4f.multiply(projection, view), 2 * radius, blur));
            start = end;
        }
        return cascades;
    }

    /** Chooses the resolution: soft shadows need fewer pixels, and with too many the blur would show its samples. */
    private static ShadowView create(float[] worldToClip, float width, float blur) {
        float smooth = SMOOTH_BLUR_TEXELS * width / Math.max(blur, 1e-6f);
        int resolution = (int) Math.clamp(smooth, MIN_RESOLUTION, MAX_RESOLUTION);
        float texelSize = width / resolution;
        return new ShadowView(worldToClip, resolution, texelSize, Math.max(blur, MIN_BLUR_TEXELS * texelSize));
    }

    private static Vector3f perpendicular(Vector3f direction) {
        Vector3f other = Math.abs(direction.y()) < 0.9f ? new Vector3f(0, 1, 0) : new Vector3f(1, 0, 0);
        return direction.cross(other).normalize();
    }
}
