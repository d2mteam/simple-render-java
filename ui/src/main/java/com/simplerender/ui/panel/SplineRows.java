package com.simplerender.ui.panel;

import com.simplerender.asset.Shape;
import com.simplerender.asset.spline.Interpolation;
import com.simplerender.asset.spline.Spline;
import com.simplerender.scene.ObjectContent;
import com.simplerender.scene.SceneObject;
import java.util.List;
import javafx.scene.control.Button;

/** The rows for a curve or patch: how it runs between its control points. Other meshes do not show them. */
final class SplineRows {
    private SplineRows() {
    }

    static void addTo(Form<SceneObject> object) {
        object.section("Curve or patch", true, value -> splineOf(value) != null, SplineRows::addRows);
    }

    private static void addRows(Form<SceneObject> object) {
        Form<Spline> spline = object.focus(SplineRows::splineOf, SplineRows::withShape);
        spline.choice("Interpolation", List.of(Interpolation.values()), Spline::interpolation,
                (s, kind) -> s.with(d -> d.interpolation = kind));
        spline.number("Resolution", 1, 1, 64, 0, Spline::resolution, (s, v) -> s.with(d -> d.resolution = (int) v));
        spline.number("Radius", 0.002, 0.001, 1000, 3, Spline::radius, (s, v) -> s.with(d -> d.radius = (float) v))
                .showIf(Spline::isCurve);
        spline.check("Closed", Spline::closedU, (s, on) -> s.with(d -> d.closedU = on))
                .showIf(s -> s.isCurve() && s.columns() > 2);
        spline.check("Closed U", Spline::closedU, (s, on) -> s.with(d -> d.closedU = on))
                .showIf(s -> !s.isCurve() && s.columns() > 2);
        spline.check("Closed V", Spline::closedV, (s, on) -> s.with(d -> d.closedV = on))
                .showIf(s -> !s.isCurve() && s.rows() > 2);

        Button convert = new Button("Convert to mesh");
        convert.setOnAction(event -> {
            object.set(withShape(object.value(), spline.value().toPolygons()));
            object.done("Convert to mesh");
        });
        spline.add("", convert, value -> { });
    }

    /** {@code null} if the object is none. */
    private static Spline splineOf(SceneObject object) {
        return object.content() instanceof ObjectContent.Mesh content && content.mesh().shape() instanceof Spline spline
                ? spline : null;
    }

    private static SceneObject withShape(SceneObject object, Shape shape) {
        return object.withContent(((ObjectContent.Mesh) object.content()).withMesh(shape.toMeshData()));
    }
}
