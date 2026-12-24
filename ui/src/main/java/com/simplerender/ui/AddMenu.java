package com.simplerender.ui;

import com.simplerender.animation.Armature;
import com.simplerender.animation.PrimitiveArmatures;
import com.simplerender.asset.MaterialData;
import com.simplerender.asset.MeshData;
import com.simplerender.asset.PrimitiveMeshes;
import com.simplerender.asset.spline.PrimitiveSplines;
import com.simplerender.math.Transform;
import com.simplerender.particle.EmitterPreset;
import com.simplerender.scene.Light;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.SceneObject;
import com.simplerender.ui.edit.Document;
import java.util.List;
import java.util.function.Supplier;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;

/**
 * The "Add" menu: meshes, lights, particle emitters, armatures and more. New objects appear near the middle of the
 * scene.
 */
final class AddMenu {
    private final Document document;
    private final MenuButton button = new MenuButton("Add");

    AddMenu(Document document) {
        this.document = document;
        Menu meshes = new Menu("Mesh");
        mesh(meshes, "Plane", () -> PrimitiveMeshes.plane(2.0f), 1.0f);
        mesh(meshes, "Cube", () -> PrimitiveMeshes.cube(1.0f), 0.5f);
        mesh(meshes, "Sphere", () -> PrimitiveMeshes.sphere(0.5f), 0.5f);
        mesh(meshes, "Cylinder", () -> PrimitiveMeshes.cylinder(0.5f, 1.0f), 0.5f);
        mesh(meshes, "Torus", () -> PrimitiveMeshes.torus(0.5f, 0.15f), 0.15f);

        Menu curves = new Menu("Curve");
        mesh(curves, "Curve", () -> PrimitiveSplines.curve().toMeshData(), 0.0f);
        mesh(curves, "Circle", () -> PrimitiveSplines.circle().toMeshData(), 0.0f);

        Menu patches = new Menu("Patch");
        mesh(patches, "Patch", () -> PrimitiveSplines.patch().toMeshData(), 0.02f);
        mesh(patches, "Vase", () -> PrimitiveSplines.vase().toMeshData(), 0.0f);

        Menu lights = new Menu("Light");
        light(lights, "Sun", Light.Type.SUN, 4.0f);
        light(lights, "Point", Light.Type.POINT, 2.5f);
        light(lights, "Spot", Light.Type.SPOT, 3.0f);
        light(lights, "Area", Light.Type.AREA, 3.0f);

        Menu particles = new Menu("Particles");
        for (EmitterPreset preset : EmitterPreset.values()) {
            String name = preset.name().charAt(0) + preset.name().substring(1).toLowerCase();
            item(particles, name, () -> SceneObject.emitter(document.uniqueName(name, List.of()),
                    Transform.at(0.0f, 0.05f, 0.0f), preset.settings()));
        }
        Menu armatures = new Menu("Armature");
        armature(armatures, "Single bone", PrimitiveArmatures::single);
        armature(armatures, "Human", PrimitiveArmatures::human);
        button.getItems().addAll(meshes, curves, patches, lights, particles, armatures, item("Empty",
                () -> SceneObject.empty(document.uniqueName("Empty", List.of()), Transform.IDENTITY)));
    }

    MenuButton node() {
        return button;
    }

    /** @param height where the middle of the mesh goes, so that it stands on the floor */
    private void mesh(Menu menu, String name, Supplier<MeshData> mesh, float height) {
        item(menu, name, () -> SceneObject.mesh(document.uniqueName(name, List.of()), mesh.get(),
                MaterialData.DEFAULT, null).withTransform(Transform.at(0.0f, height, 0.0f)));
    }

    private void light(Menu menu, String name, Light.Type type, float height) {
        item(menu, name, () -> SceneObject.light(document.uniqueName(name, List.of()),
                Transform.at(0.0f, height, 0.0f), Light.defaults(type)));
    }

    private void armature(Menu menu, String name, Supplier<Armature> bones) {
        item(menu, name, () -> SceneObject.create(document.uniqueName("Armature", List.of()), Transform.IDENTITY,
                new ObjectContent.Bones(bones.get())));
    }

    private void item(Menu menu, String name, Supplier<SceneObject> create) {
        menu.getItems().add(item(name, create));
    }

    private MenuItem item(String name, Supplier<SceneObject> create) {
        MenuItem item = new MenuItem(name);
        item.setOnAction(event -> {
            SceneObject object = create.get();
            document.add(List.of(object));
            document.commit("Add " + object.name());
        });
        return item;
    }
}
