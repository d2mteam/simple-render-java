package com.simplerender.ui.viewport;

import com.simplerender.math.Vector3f;
import com.simplerender.scene.SceneObject;
import com.simplerender.scene.ViewMapping;
import java.util.Optional;
import javafx.geometry.Rectangle2D;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;

/** What keys, clicks and buttons do while the parts of one object are changed, instead of whole objects. */
interface PartTools {
    /** What the tools need from the view. */
    interface View {
        /** From the world to the pixels of the picture on the screen; only ask once there is a picture. */
        ViewMapping mapping();

        double mouseX();

        double mouseY();

        /** Whether the mouse is free to change something. */
        boolean canStart();

        /** Whether surfaces hide nothing, because only edges are drawn. */
        boolean seesThrough();

        /**
         * Lets the mouse change something from now on, see {@link Transformation}.
         *
         * @param name for the undo step
         * @param axis to begin with, or {@code null}
         */
        void start(Transformation.Kind kind, String name, Transformation.Target target, Transformation.Axis axis);

        /** Gives the keys back to the view after a click on a button. */
        void focus();
    }

    /** What is going on; {@link EditorMode#OBJECT} if nothing. The other methods only count otherwise. */
    EditorMode mode();

    /** The object whose parts are changed. */
    SceneObject object();

    /** The buttons, for a corner of the picture; they hide by themselves. */
    Region bar();

    /** The most important keys, for the status line. */
    String hints();

    /** Returns whether the key means something here. */
    boolean key(KeyEvent event);

    void click(MouseEvent event);

    /** A rectangle was dragged: selects what is in it, adds that to the selection, or takes it away. */
    void box(Rectangle2D box, boolean add, boolean remove);

    /** What is selected, to transform it; nothing if nothing is, which the user is told. */
    Optional<? extends Transformation.Target> grab(Transformation.Kind kind);

    /** The middle of what is selected, in the world; nothing if nothing is. Asked for every frame. */
    Optional<Vector3f> pivot();

    /** The middle of what is selected, or of the whole object, in the world. */
    Vector3f center();
}
