package com.simplerender.importer.obj;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What an OBJ file says: the lists of positions, texture coordinates and normals that all faces
 * share, and the faces sorted into {@link Group}s.
 */
final class ObjFile {
    /** Growing list of floats, so that a million vertices do not become a million objects. */
    static final class Floats {
        private float[] values = new float[1024];
        private int size;

        void add(float value) {
            if (size == values.length) {
                values = Arrays.copyOf(values, size * 2);
            }
            values[size++] = value;
        }

        float get(int index) {
            return values[index];
        }

        int size() {
            return size;
        }

        float[] toArray() {
            return Arrays.copyOf(values, size);
        }
    }

    /** Growing list of ints. */
    static final class Ints {
        private int[] values = new int[1024];
        private int size;

        void add(int value) {
            if (size == values.length) {
                values = Arrays.copyOf(values, size * 2);
            }
            values[size++] = value;
        }

        int get(int index) {
            return values[index];
        }

        int size() {
            return size;
        }

        void truncate(int newSize) {
            size = newSize;
        }

        int[] toArray() {
            return Arrays.copyOf(values, size);
        }
    }

    /**
     * Faces that share an object name, group name and material: they become one mesh.
     *
     * <p>{@code corners} has three entries per corner of every face, in the order of the file: the
     * index of its position, texture coordinate and normal, counted from 0, or -1 if the face does not
     * name one. {@code faceSizes} says how many corners each face has.
     */
    static final class Group {
        /** The face is in no smoothing group (the file has no {@code s} line before it). */
        static final int UNSET = -1;

        final String name;
        final String material;
        final Ints corners = new Ints();
        final Ints faceSizes = new Ints();
        /** 0 = flat (s off), UNSET, or the number of the smoothing group; one per face. */
        final Ints faceSmoothing = new Ints();

        Group(String name, String material) {
            this.name = name;
            this.material = material;
        }
    }

    final Floats positions = new Floats();
    final Floats texCoords = new Floats();
    final Floats normals = new Floats();
    final List<String> materialLibraries = new ArrayList<>();
    private final Map<String, Group> groups = new LinkedHashMap<>();

    int positionCount() {
        return positions.size() / 3;
    }

    int texCoordCount() {
        return texCoords.size() / 2;
    }

    int normalCount() {
        return normals.size() / 3;
    }

    /** The group for faces with this name and material; created when asked for the first time. */
    Group group(String name, String material) {
        return groups.computeIfAbsent(name + '\0' + material, key -> new Group(name, material));
    }

    List<Group> groups() {
        return new ArrayList<>(groups.values());
    }
}
