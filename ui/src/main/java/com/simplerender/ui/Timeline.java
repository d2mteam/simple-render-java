package com.simplerender.ui;

import com.simplerender.animation.MeshMotion;
import com.simplerender.scene.Scene;
import com.simplerender.scene.SceneObject;
import com.simplerender.ui.edit.Document;
import java.util.Locale;
import javafx.animation.AnimationTimer;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

/**
 * The bar below the view that plays and pauses the animations and moves their clock; only there while the scene has
 * an object with clips. The engine moves the clock, the bar only follows it. Neither belongs to the undo history.
 */
final class Timeline {
    /** The end of a clip is its start again, so the slider stops this many seconds before it. */
    private static final double END_GAP = 1e-4;

    private final Document document;
    private final Scene scene;
    private final Button play = new Button("Play");
    private final Slider slider = new Slider();
    private final Label time = new Label();
    private final HBox bar = new HBox(8, play, slider, time);
    private final AnimationTimer follow = new AnimationTimer() {
        @Override
        public void handle(long now) {
            show();
        }
    };
    private double length; // of the longest clip that is playing
    private double shown = Double.NaN; // the clock as the bar shows it
    private boolean following; // the slider is being moved by the clock, not by the user
    private boolean resume; // whether the clock ran before the slider was grabbed

    Timeline(Document document) {
        this.document = document;
        this.scene = document.scene();
        bar.getStyleClass().add("timeline");
        play.setFocusTraversable(false);
        play.setMinWidth(64);
        play.setOnAction(event -> toggle());
        HBox.setHgrow(slider, Priority.ALWAYS);
        slider.valueProperty().addListener((observable, old, value) -> {
            if (!following) {
                scene.setAnimationTime(Math.max(0, Math.min(value.doubleValue(), length - END_GAP)));
            }
        });
        // The clock stands while the slider is held.
        slider.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            resume = scene.isPlaying();
            scene.setPlaying(false);
        });
        slider.addEventFilter(MouseEvent.MOUSE_RELEASED, event -> scene.setPlaying(resume));
        time.setMinWidth(96);
        document.addListener(this::refresh);
        bar.setVisible(false);
        bar.setManaged(false);
        refresh();
    }

    Node node() {
        return bar;
    }

    /** Plays or pauses. Returns whether there is something to play. */
    boolean toggle() {
        if (!bar.isVisible()) {
            return false;
        }
        scene.setPlaying(!scene.isPlaying());
        show();
        return true;
    }

    /** Call after the objects changed. */
    private void refresh() {
        boolean animated = false;
        double longest = 0;
        for (SceneObject object : document.objects()) {
            MeshMotion motion = object.motion();
            if (motion != null) {
                animated = true;
                if (motion.clip() >= 0) {
                    longest = Math.max(longest, motion.rig().clips().get(motion.clip()).duration());
                }
            }
        }
        if (longest != length) {
            length = longest;
            shown = Double.NaN;
            following = true;
            slider.setMax(length);
            following = false;
            slider.setDisable(length == 0);
        }
        if (animated != bar.isVisible()) {
            bar.setVisible(animated);
            bar.setManaged(animated);
            if (animated) {
                follow.start();
            } else {
                follow.stop();
            }
        }
        if (animated) {
            show();
        }
    }

    private void show() {
        String label = scene.isPlaying() ? "Pause" : "Play";
        if (!label.equals(play.getText())) {
            play.setText(label);
        }
        double clock = scene.animationTime();
        if (clock == shown) {
            return;
        }
        shown = clock;
        double place = length > 0 ? (clock % length + length) % length : 0;
        following = true;
        slider.setValue(place);
        following = false;
        time.setText(String.format(Locale.ROOT, "%.2f / %.2f s", place, length));
    }
}
