package com.simplerender.ui.viewport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.simplerender.math.Matrix4f;
import com.simplerender.math.Rotations;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.CameraSnapshot;
import com.simplerender.scene.ViewMapping;
import com.simplerender.ui.viewport.Gizmo.Handle;
import com.simplerender.ui.viewport.Transformation.Axis;
import com.simplerender.ui.viewport.Transformation.Kind;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class GizmoTest {
    private static final Vector3f CENTER = new Vector3f(1, 2, -3);

    /** Looks at the centre from the direction of {@code offset}. */
    private static ViewMapping from(Vector3f offset) {
        Vector3f up = new Vector3f(0, 1, 0);
        return new ViewMapping(new CameraSnapshot(CENTER.add(offset), offset.normalize().scale(-1), up, 60, 0.1f, 1000),
                800, 600);
    }

    private static ViewMapping.Point at(ViewMapping view, Vector3f offset) {
        return view.project(CENTER.add(offset)).orElseThrow();
    }

    @Test
    void handlesAreFoundWhereTheyAreDrawn() {
        ViewMapping view = from(new Vector3f(3, 2, 6));
        Gizmo gizmo = new Gizmo(view, CENTER, Set.of(Kind.MOVE, Kind.ROTATE, Kind.SCALE));
        float pixel = (float) view.pixelSizeAt(CENTER);
        for (Axis axis : List.of(Axis.X, Axis.Y, Axis.Z)) {
            ViewMapping.Point arrow = at(view, axis.direction().scale(110 * pixel));
            assertEquals(Optional.of(new Handle(Kind.MOVE, axis)), gizmo.handleAt(arrow.x(), arrow.y()));
            ViewMapping.Point box = at(view, axis.direction().scale(40 * pixel));
            assertEquals(Optional.of(new Handle(Kind.SCALE, axis)), gizmo.handleAt(box.x(), box.y()));
            ViewMapping.Point ring = at(view, Dial.front(view, CENTER, axis.direction()).scale(70 * pixel));
            assertEquals(Optional.of(new Handle(Kind.ROTATE, axis)), gizmo.handleAt(ring.x(), ring.y()));
        }
        assertEquals(Optional.of(new Handle(Kind.MOVE, null)), gizmo.handleAt(400, 300));
        assertTrue(gizmo.handleAt(20, 20).isEmpty());
    }

    /** Seen from the front, the ring of one axis is a line that lies under the box of another one. */
    @Test
    void boxesAreFoundAcrossRings() {
        ViewMapping view = from(new Vector3f(0, 0, 6));
        Gizmo gizmo = new Gizmo(view, CENTER, Set.of(Kind.MOVE, Kind.ROTATE, Kind.SCALE));
        assertEquals(Optional.of(new Handle(Kind.SCALE, Axis.X)), gizmo.handleAt(440, 300));
        assertEquals(Optional.of(new Handle(Kind.SCALE, Axis.Y)), gizmo.handleAt(400, 260));
        assertEquals(Optional.of(new Handle(Kind.ROTATE, Axis.Y)), gizmo.handleAt(360, 300));
    }

    /** From many sides, also those from where a ring is seen from behind; the last one sees the ring from its edge. */
    @Test
    void ringFollowsTheMouse() {
        for (Vector3f side : List.of(new Vector3f(3, 2, 6), new Vector3f(-4, -5, 1), new Vector3f(1, 6, -5),
                new Vector3f(-6, 0.3f, 1))) {
            ViewMapping view = from(side);
            Vector3f held = Dial.front(view, CENTER, Axis.Y.direction()).scale(70 * (float) view.pixelSizeAt(CENTER));
            ViewMapping.Point start = at(view, held);
            Dial dial = new Dial(view, CENTER, Axis.Y.direction(), 70, start.x(), start.y());
            ViewMapping.Point end = at(view,
                    Matrix4f.transformDirection(Rotations.axisAngle(Axis.Y.direction(), 40), held));
            dial.turnTo(end.x(), end.y());
            assertEquals(40, dial.degrees(), side.y() == 0.3f ? 6 : 0.1);
        }
    }
}
