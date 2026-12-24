package com.simplerender.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.PrimitiveMeshes;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.Camera;
import com.simplerender.scene.Environment;
import com.simplerender.scene.Scene;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.ViewMode;
import java.awt.Color;
import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;

/** Look at {@code render/build/renders/view_*.png}. */
class ViewModesTest {
    @Test
    void eachModeShowsItsSideOfAModel() {
        Scene dark = new Scene(new Camera(new Vector3f(0, 0, 3))); // looks straight at the front of the cube
        dark.setEnvironment(Environment.DEFAULT.with(e -> {
            e.kind = Environment.Kind.COLOR;
            e.color = Vector3f.ZERO;
        }));
        dark.add(SceneObject.mesh("cube", PrimitiveMeshes.cube(1),
                MaterialData.DEFAULT.with(m -> m.baseColor = new Vector3f(0.7f, 0.1f, 0.1f)), null));
        try (TestRenderer renderer = new TestRenderer(640, 360)) {
            Color rendered = middle(renderer, dark, ViewMode.RENDERED);
            assertTrue(rendered.getRed() < 10, "there is no light in the scene: " + rendered);
            Color material = middle(renderer, dark, ViewMode.MATERIAL);
            assertTrue(material.getRed() > material.getGreen() + 60, "red in the studio: " + material);
            Color solid = middle(renderer, dark, ViewMode.SOLID);
            assertEquals(solid.getRed(), solid.getGreen(), 2, "grey: " + solid);
            assertTrue(solid.getRed() > 80, "lit from the camera: " + solid);
            Color normals = middle(renderer, dark, ViewMode.NORMALS);
            assertTrue(normals.getBlue() > normals.getRed() + 40, "it faces us: " + normals);

            // The middle lies on the line where the front is cut into two triangles.
            Color wires = middle(renderer, dark, ViewMode.WIREFRAME);
            BufferedImage image = renderer.render(dark.snapshot(), "view_wireframe");
            assertEquals(new Color(image.getRGB(5, 5)).getGreen(), wires.getGreen(), 2, "only the outline is drawn");
            int brightest = 0;
            for (int y = 100; y < 140; y++) { // across the upper edge
                brightest = Math.max(brightest, new Color(image.getRGB(320, y)).getGreen());
            }
            assertTrue(brightest > wires.getGreen() + 50, "edge " + brightest + ", between edges " + wires);
        }
    }

    private static Color middle(TestRenderer renderer, Scene scene, ViewMode mode) {
        renderer.setViewMode(mode);
        BufferedImage image = renderer.render(scene.snapshot(), "view_" + mode.name().toLowerCase());
        return new Color(image.getRGB(image.getWidth() / 2, image.getHeight() / 2));
    }
}
