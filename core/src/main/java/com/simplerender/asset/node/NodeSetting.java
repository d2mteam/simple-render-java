package com.simplerender.asset.node;

import com.simplerender.math.Vector3f;
import java.util.List;

/**
 * A value of a node that has no socket, shown in the node's body. Its kind follows from {@code defaultValue}:
 * a choice (drop-down), a toggle (check box), a number, a colour, an image or a colour ramp.
 *
 * @param options for choices: the names to choose from, in menu order; empty otherwise
 * @param min     for numbers: the range a slider offers and edits are clamped to
 */
public record NodeSetting(String name, NodeValue defaultValue, List<String> options, float min, float max) {
    public NodeSetting {
        options = List.copyOf(options);
    }

    static NodeSetting choice(String name, String... options) {
        return new NodeSetting(name, new NodeValue.Choice(options[0]), List.of(options), 0, 0);
    }

    static NodeSetting toggle(String name, boolean on) {
        return new NodeSetting(name, new NodeValue.Toggle(on), List.of(), 0, 0);
    }

    static NodeSetting number(String name, float value, float min, float max) {
        return new NodeSetting(name, new NodeValue.Scalar(value), List.of(), min, max);
    }

    static NodeSetting color(String name, float r, float g, float b) {
        return new NodeSetting(name, new NodeValue.Rgb(new Vector3f(r, g, b)), List.of(), 0, 1);
    }

    static NodeSetting image(String name) {
        return new NodeSetting(name, NodeValue.Image.NONE, List.of(), 0, 0);
    }

    static NodeSetting ramp(String name) {
        return new NodeSetting(name, NodeValue.Ramp.DEFAULT, List.of(), 0, 0);
    }
}
