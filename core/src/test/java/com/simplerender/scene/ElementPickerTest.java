package com.simplerender.scene;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.PrimitiveMeshes;
import com.simplerender.asset.polygon.Edge;
import com.simplerender.asset.polygon.MeshSelection.Kind;
import com.simplerender.asset.polygon.PolygonMesh;
import com.simplerender.math.Transform;
import com.simplerender.math.Vector3f;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class ElementPickerTest {
    private static final int TOP = 4; // the number of the face in PrimitiveMeshes.cube

    private final SceneObject cube =
            SceneObject.mesh("cube", PrimitiveMeshes.cube(1), MaterialData.DEFAULT, null)
                    .withTransform(new Transform(Vector3f.ZERO, Vector3f.ZERO, new Vector3f(2, 2, 2)));
    private final PolygonMesh mesh = PolygonMesh.of(PrimitiveMeshes.cube(1));
    private final ViewMapping view = seenFrom(new Vector3f(4, 3, 5));

    private static ViewMapping seenFrom(Vector3f position) {
        Camera camera = new Camera();
        camera.lookAt(position, Vector3f.ZERO);
        return new ViewMapping(camera.snapshot(), 800, 600);
    }

    private ElementPicker picker(SceneObject... others) {
        return new ElementPicker(view, Stream.of(others).map(ElementPickerTest::placed).toList(), placed(cube), mesh,
                false);
    }

    private static PlacedObject placed(SceneObject object) {
        return new SceneTree(List.of(object)).place(object);
    }

    @Test
    void aCubeShowsThreeOfItsSides() {
        assertEquals(7, picker().in(Kind.VERTEX, 0, 0, 800, 600).size());
        assertEquals(9, picker().in(Kind.EDGE, 0, 0, 800, 600).size());
        assertEquals(3, picker().in(Kind.FACE, 0, 0, 800, 600).size());

        SceneObject wall = SceneObject.mesh("wall", PrimitiveMeshes.plane(50), MaterialData.DEFAULT, null)
                .withTransform(Transform.at(0, 0, 2).withRotation(new Vector3f(90, 0, 0)));
        for (Kind kind : Kind.values()) {
            assertEquals(Set.of(), picker(wall).in(kind, 0, 0, 800, 600), "behind a wall");
        }
        ElementPicker seeThrough = new ElementPicker(view, List.of(placed(wall)), placed(cube), mesh, true);
        assertEquals(8, seeThrough.in(Kind.VERTEX, 0, 0, 800, 600).size());
    }

    @Test
    void clicksHitWhatIsNearestToTheMouse() {
        ViewMapping.Point top = view.project(new Vector3f(0.1f, 1, 0.1f)).orElseThrow();
        assertEquals(OptionalInt.of(TOP), picker().at(Kind.FACE, top.x(), top.y()));
        assertEquals(OptionalInt.of(TOP), picker(cube.duplicate("in the same place")).at(Kind.FACE, top.x(), top.y()));

        ViewMapping.Point corner = view.project(new Vector3f(1, 1, 1)).orElseThrow();
        int vertex = picker().at(Kind.VERTEX, corner.x() + 5, corner.y() - 5).orElseThrow();
        assertEquals(new Vector3f(0.5f, 0.5f, 0.5f), mesh.vertices().get(vertex));

        ViewMapping.Point middle = view.project(new Vector3f(1, 0, 1)).orElseThrow();
        Edge edge = mesh.edges().get(picker().at(Kind.EDGE, middle.x() + 5, middle.y()).orElseThrow());
        assertEquals(Set.of(new Vector3f(0.5f, -0.5f, 0.5f), new Vector3f(0.5f, 0.5f, 0.5f)),
                Set.of(mesh.vertices().get(edge.a()), mesh.vertices().get(edge.b())));

        ViewMapping.Point hidden = view.project(new Vector3f(-1, -1, -1)).orElseThrow();
        assertTrue(picker().at(Kind.VERTEX, hidden.x(), hidden.y()).isEmpty());
    }

    /** Seen from far away, many faces of a sphere are smaller than a pixel. */
    @Test
    void aBoxFindsFacesSmallerThanAPixel() {
        PolygonMesh sphere = PolygonMesh.of(PrimitiveMeshes.sphere(1));
        SceneObject object = SceneObject.mesh("sphere", sphere.toMeshData(), MaterialData.DEFAULT, null);
        ViewMapping far = seenFrom(new Vector3f(3, 40, 0));
        Set<Integer> found = new ElementPicker(far, List.of(), placed(object), sphere, false)
                .in(Kind.FACE, 0, 0, 800, 600);
        for (int f = 0; f < sphere.faces().size(); f++) {
            float up = sphere.area(sphere.faces().get(f)).normalize().y();
            if (Math.abs(up) > 0.3f) {
                assertEquals(up > 0, found.contains(f), "face " + f + " looks up by " + up);
            }
        }
    }
}
