package com.simplerender.ui.panel;

import com.simplerender.asset.MeshData;
import com.simplerender.asset.polygon.ModifiedMesh;
import com.simplerender.asset.polygon.PolygonMesh;
import com.simplerender.asset.spline.Spline;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.SceneObject;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import javafx.scene.control.Button;
import javafx.scene.control.Label;

/** The rows for the live modifiers of a mesh, see {@link ModifiedMesh}. Curves and patches do not show them. */
final class ModifierRows {
    private ModifierRows() {
    }

    static void addTo(Form<SceneObject> object) {
        object.section("Modifiers", true, value -> value.content() instanceof ObjectContent.Mesh mesh
                && mesh.motion() == null && !(mesh.mesh().shape() instanceof Spline), ModifierRows::addRows);
    }

    private static void addRows(Form<SceneObject> rows) {
        Predicate<SceneObject> offered = value -> ModifiedMesh.editedTriangles(meshOf(value))
                <= ModifiedMesh.MAX_TRIANGLES;

        hint(rows, "This mesh has too many triangles for modifiers. They work with up to "
                + ModifiedMesh.MAX_TRIANGLES + ".").showIf(offered.negate());
        String[] axes = { "X", "Y", "Z" };
        for (int i = 0; i < axes.length; i++) {
            int axis = i;
            BiFunction<SceneObject, Boolean, SceneObject> mirror = (value, on) ->
                    changed(value, modified -> modified.withMirror(axis, on));
            rows.check("Mirror " + axes[i], value -> modified(value) != null && modified(value).mirrors(axis), mirror)
                    .showIf(offered);
        }
        rows.number("Subdivision", 0.02, 0, ModifiedMesh.MAX_SUBDIVISION, 0,
                value -> modified(value) == null ? 0 : modified(value).subdivision(),
                (value, level) -> changed(value, modified -> modified.withSubdivision((int) Math.round(level))))
                .showIf(offered);
        hint(rows, "Fewer levels are made: there would be too many faces.").showIf(value -> modified(value) != null
                && modified(value).usedSubdivision() < modified(value).subdivision());

        Button convert = new Button("Convert to mesh");
        convert.setOnAction(event -> {
            rows.set(withMesh(rows.value(), modified(rows.value()).applied().toMeshData()));
            rows.done("Convert to mesh");
        });
        rows.add("", convert, value -> { }).showIf(value -> modified(value) != null);
    }

    private static Form<SceneObject>.Row hint(Form<SceneObject> rows, String text) {
        Label label = new Label(text);
        label.getStyleClass().add("hint");
        label.setWrapText(true);
        return rows.node(label, value -> { });
    }

    private static MeshData meshOf(SceneObject object) {
        return ((ObjectContent.Mesh) object.content()).mesh();
    }

    /** {@code null} if the object's mesh has no modifiers. */
    private static ModifiedMesh modified(SceneObject object) {
        return meshOf(object).shape() instanceof ModifiedMesh modified ? modified : null;
    }

    private static SceneObject changed(SceneObject object, UnaryOperator<ModifiedMesh> change) {
        ModifiedMesh before = modified(object) != null ? modified(object)
                : ModifiedMesh.of(PolygonMesh.of(meshOf(object)));
        ModifiedMesh after = change.apply(before);
        return after == before ? object : withMesh(object, after.simplified().toMeshData());
    }

    private static SceneObject withMesh(SceneObject object, MeshData mesh) {
        return object.withContent(((ObjectContent.Mesh) object.content()).withMesh(mesh));
    }
}
