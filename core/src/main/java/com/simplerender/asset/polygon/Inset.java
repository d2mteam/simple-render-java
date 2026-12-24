package com.simplerender.asset.polygon;

import com.simplerender.asset.polygon.MeshSelection.Kind;
import com.simplerender.math.Vector3f;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Shrinks some faces of a mesh along its surface and puts a ring of new faces around them, of any width. Images
 * stay where they are on the surface.
 */
public final class Inset {
    /** Where the line around the faces has a narrow tip, its vertex would fly far away; this limits it. */
    private static final float MIN_TIP = 0.2f;

    private final PolygonMesh mesh;
    private final Kind kind;
    private final Region region;
    /** The way inwards of every vertex around the faces, for a width of 1. */
    private final Map<Integer, Vector3f> inwards = new HashMap<>();
    private Edited<PolygonMesh> last;

    private Inset(PolygonMesh mesh, Kind kind, Region region) {
        this.mesh = mesh;
        this.kind = kind;
        this.region = region;
        for (int vertex : region.borderVertices()) {
            Region.Border arriving = region.arriving.get(vertex);
            Region.Border leaving = region.leaving.get(vertex);
            // As far from the line before the vertex as from the one after it.
            Vector3f before = inwards(arriving != null ? arriving : leaving);
            Vector3f after = inwards(leaving != null ? leaving : arriving);
            float tip = Math.max(1.0f + before.dot(after), MIN_TIP);
            inwards.put(vertex, before.add(after).scale(1.0f / tip));
        }
    }

    /** Nothing if no whole face is selected, or if the faces have no border because they are all of a closed shape. */
    public static Optional<Inset> of(PolygonMesh mesh, MeshSelection selection) {
        Region region = new Region(mesh, selection.faces(mesh));
        return region.borders.isEmpty() ? Optional.empty() : Optional.of(new Inset(mesh, selection.kind(), region));
    }

    /** The width at which the first edge around the shrunk faces gets so short that it vanishes. */
    public float maxWidth() {
        float max = Float.POSITIVE_INFINITY;
        for (Region.Border border : region.borders) {
            Vector3f way = mesh.vertices().get(border.to()).subtract(mesh.vertices().get(border.from()));
            // How much shorter the edge gets for a width of 1.
            float loss = inwards.get(border.from()).subtract(inwards.get(border.to())).dot(way.normalize());
            if (loss > 0.0f) {
                max = Math.min(max, way.length() / loss);
            }
        }
        return max;
    }

    /** Along the face of a border and away from the border. */
    private Vector3f inwards(Region.Border border) {
        Vector3f normal = mesh.area(mesh.faces().get(border.face())).normalize();
        return normal.cross(Region.direction(mesh, border)).normalize();
    }

    /** The mesh with a ring of this width; the shrunk faces are selected. */
    public Edited<PolygonMesh> at(float width) {
        List<Vector3f> vertices = new ArrayList<>(mesh.vertices());
        Map<Integer, Integer> copies = MeshOperations.copyVertices(vertices, inwards.keySet());
        copies.forEach((vertex, copy) ->
                vertices.set(copy, vertices.get(vertex).add(inwards.get(vertex).scale(width))));

        List<Face> faces = new ArrayList<>(mesh.faces());
        for (int f : region.faces) {
            Face face = mesh.faces().get(f);
            Face inner = face.withVertices(vertex -> copies.getOrDefault(vertex, vertex));
            faces.set(f, new Face(inner.vertices(), movedUvs(face, width), face.sharp().clone()));
        }
        for (Region.Border border : region.borders) {
            Face face = mesh.faces().get(border.face());
            Face inner = faces.get(border.face());
            boolean flat = face.isFlat();
            inner.sharp()[border.corner()] = flat; // what was there is now the outer edge of the ring
            int next = (border.corner() + 1) % face.size();
            float[] uvs = null;
            if (face.uvs() != null) {
                uvs = new float[4 * Face.UV_SIZE];
                System.arraycopy(face.uvs(), border.corner() * Face.UV_SIZE, uvs, 0, Face.UV_SIZE);
                System.arraycopy(face.uvs(), next * Face.UV_SIZE, uvs, Face.UV_SIZE, Face.UV_SIZE);
                System.arraycopy(inner.uvs(), next * Face.UV_SIZE, uvs, 2 * Face.UV_SIZE, Face.UV_SIZE);
                System.arraycopy(inner.uvs(), border.corner() * Face.UV_SIZE, uvs, 3 * Face.UV_SIZE, Face.UV_SIZE);
            }
            faces.add(new Face(
                    new int[] { border.from(), border.to(), copies.get(border.to()), copies.get(border.from()) },
                    uvs, new boolean[] { face.sharp()[border.corner()], flat, flat, flat }));
        }
        if (last == null) {
            PolygonMesh result = new PolygonMesh(vertices, faces);
            last = new Edited<>(result, new MeshSelection(Kind.FACE, region.faces).to(kind, result));
        } else { // the same edges in other places
            last = new Edited<>(last.shape().with(vertices, faces), last.selection());
        }
        return last;
    }

    /** The UVs of a face whose corners have moved inwards: those that were there before. */
    private float[] movedUvs(Face face, float width) {
        if (face.uvs() == null) {
            return null;
        }
        Vector3f[] gradients = uvGradients(mesh, face);
        float[] uvs = face.uvs().clone();
        for (int i = 0; i < face.size(); i++) {
            Vector3f way = inwards.get(face.vertices()[i]);
            for (int channel = 0; way != null && channel < Face.UV_SIZE; channel++) {
                uvs[i * Face.UV_SIZE + channel] += gradients[channel].dot(way) * width;
            }
        }
        return uvs;
    }

    /**
     * For each of the UV numbers of a face, the direction on it in which the number grows, as long as it grows on one
     * unit of length.
     */
    static Vector3f[] uvGradients(PolygonMesh mesh, Face face) {
        Vector3f area = mesh.area(face);
        Vector3f normal = area.normalize();
        Vector3f[] gradients = new Vector3f[Face.UV_SIZE];
        int n = face.size();
        for (int channel = 0; channel < Face.UV_SIZE; channel++) {
            Vector3f gradient = Vector3f.ZERO;
            for (int i = 0; i < n; i++) {
                Vector3f across = mesh.corner(face, (i + n - 1) % n).subtract(mesh.corner(face, (i + 1) % n));
                gradient = gradient.add(normal.cross(across).scale(face.uvs()[i * Face.UV_SIZE + channel]));
            }
            gradients[channel] = gradient.scale(0.5f / Math.max(area.length(), 1e-12f));
        }
        return gradients;
    }
}
