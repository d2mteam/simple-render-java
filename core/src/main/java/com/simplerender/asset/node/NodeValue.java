package com.simplerender.asset.node;

import com.simplerender.asset.TextureData;
import com.simplerender.math.Vector3f;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** A value kept in a node: of an input without a link, or of a setting. Immutable. */
public sealed interface NodeValue {
    /** A number, for {@link SocketType#FLOAT} inputs and number settings. */
    record Scalar(float value) implements NodeValue {
    }

    /** A linear RGB colour, for {@link SocketType#COLOR} inputs and colour settings. */
    record Rgb(Vector3f color) implements NodeValue {
    }

    /** A vector, for {@link SocketType#VECTOR} inputs. Rotations are in degrees. */
    record Xyz(Vector3f vector) implements NodeValue {
    }

    /** One of the options of a choice setting, by name, e.g. "Multiply". */
    record Choice(String option) implements NodeValue {
    }

    /** An on/off setting. */
    record Toggle(boolean on) implements NodeValue {
    }

    /**
     * The picture of an Image Texture node. {@code texture} is {@code null} while no image is chosen (the
     * node then gives magenta, as in Blender). The texture's own colour space says how it is read: sRGB for
     * colours, linear ("Non-Color") for data such as roughness or normals; change it with
     * {@link TextureData#withColorSpace}.
     *
     * @param name shown in the node, e.g. the file name; {@code null} without an image
     */
    record Image(TextureData texture, String name) implements NodeValue {
        public static final Image NONE = new Image(null, null);
    }

    /**
     * The colours of a Color Ramp: 1 to {@link #MAX_STOPS} stops, kept sorted by position.
     *
     * @param interpolation one of {@link #INTERPOLATIONS}
     */
    record Ramp(List<Stop> stops, String interpolation) implements NodeValue {
        public static final int MAX_STOPS = 16;
        public static final List<String> INTERPOLATIONS = List.of("Linear", "Constant", "Ease");
        /** Black at 0 to white at 1, linear: the ramp of a new Color Ramp node. */
        public static final Ramp DEFAULT = new Ramp(List.of(new Stop(0, Vector3f.ZERO, 1), new Stop(1, Vector3f.ONE, 1)),
                "Linear");

        public Ramp {
            if (stops.isEmpty() || stops.size() > MAX_STOPS) {
                throw new IllegalArgumentException("A ramp needs 1 to " + MAX_STOPS + " stops, not " + stops.size());
            }
            if (!Set.copyOf(INTERPOLATIONS).contains(interpolation)) {
                throw new IllegalArgumentException("Unknown ramp interpolation: " + interpolation);
            }
            stops = stops.stream().sorted(Comparator.comparingDouble(Stop::position)).toList();
        }

        /** A colour (linear RGB) and alpha at a position from 0 to 1. */
        public record Stop(float position, Vector3f color, float alpha) {
            public Stop {
                position = Math.clamp(position, 0.0f, 1.0f);
            }
        }
    }
}
