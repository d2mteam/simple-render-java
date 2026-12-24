package com.simplerender.ui.viewport;

import com.simplerender.scene.ViewMode;
import java.util.EnumMap;
import java.util.Map;
import java.util.function.Consumer;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;

/** The buttons for how the scene is shown. */
final class ViewBar extends CornerBar {
    private final Map<ViewMode, ToggleButton> modes = new EnumMap<>(ViewMode.class);
    private final Consumer<ViewMode> onMode;
    private ViewMode mode;

    /**
     * @param onMode    runs when another mode is chosen
     * @param focusView gives the keys back to the view after a click on a button
     */
    ViewBar(ViewMode mode, Consumer<ViewMode> onMode, Runnable focusView) {
        super(focusView);
        this.mode = mode;
        this.onMode = onMode;
        HBox modeRow = row();
        for (ViewMode each : ViewMode.values()) {
            ToggleButton button = prepare(new ToggleButton(name(each)), help(each) + " (Z)", () -> show(each));
            button.setSelected(each == mode);
            modes.put(each, button);
            modeRow.getChildren().add(button);
        }
        addRow(modeRow);
    }

    ViewMode mode() {
        return mode;
    }

    private void show(ViewMode wanted) {
        modes.forEach((each, button) -> button.setSelected(each == wanted));
        if (wanted != mode) {
            mode = wanted;
            onMode.accept(wanted);
        }
    }

    /** Lets the user choose the mode from a menu at a place on the screen. */
    void askForMode(Node owner, double screenX, double screenY) {
        ContextMenu menu = new ContextMenu();
        for (ViewMode each : ViewMode.values()) {
            RadioMenuItem item = new RadioMenuItem(name(each));
            item.setSelected(each == mode);
            item.setOnAction(event -> show(each));
            menu.getItems().add(item);
        }
        menu.show(owner, screenX, screenY);
    }

    private static String name(ViewMode mode) {
        return switch (mode) {
            case WIREFRAME -> "Wireframe";
            case SOLID -> "Solid";
            case MATERIAL -> "Material";
            case RENDERED -> "Rendered";
            case NORMALS -> "Normals";
        };
    }

    private static String help(ViewMode mode) {
        return switch (mode) {
            case WIREFRAME -> "Only the edges, also those at the back";
            case SOLID -> "The shape in plain grey, without materials and textures";
            case MATERIAL -> "Materials and textures in the even light of a studio, whatever the scene is lit by";
            case RENDERED -> "The finished picture, with the lights, the world and the effects of the scene";
            case NORMALS -> "Which way the surfaces face, as colours, with the normal maps";
        };
    }
}
