package com.simplerender.asset.polygon;

import com.simplerender.asset.Shape;

/**
 * A shape after a change in Edit Mode.
 *
 * @param selection what is selected of its {@link Shape#cage} then
 */
public record Edited<S extends Shape>(S shape, MeshSelection selection) {
}
