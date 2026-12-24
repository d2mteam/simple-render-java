package com.simplerender.asset.polygon;

import com.simplerender.math.Vector3f;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Catmull-Clark subdivision: every face becomes one quad for each of its corners, and the vertices move so that the
 * shape gets round. Edges without exactly two faces follow the rule for borders, which only looks at the border, so a
 * sheet keeps its outline; the corner of a single face stays where it is. UVs are interpolated within each face.
 *
 * <p>It runs for every frame while vertices are dragged, so it works on arrays.
 */
final class Subdivision {
    /**
     * @param places x, y and z of every vertex
     * @param first  where the corners of each face start, and at the end how many there are
     * @param vertex the vertex of each corner
     * @param edge   the edge from each corner to the next one of its face
     * @param uvs    {@value Face#UV_SIZE} numbers for each corner
     */
    private record Level(float[] places, int[] first, int[] vertex, int[] edge, int edges, float[] uvs) {
    }

    private Subdivision() {
    }

    /** The mesh split {@code times} times, with smooth shading; unchanged for 0. */
    static PolygonMesh subdivided(PolygonMesh mesh, int times) {
        if (times == 0 || mesh.faces().isEmpty()) {
            return mesh;
        }
        Level level = level(mesh);
        for (int i = 0; i < times; i++) {
            level = split(level);
        }
        return polygons(level);
    }

    private static Level level(PolygonMesh mesh) {
        List<Face> faces = mesh.faces();
        int[] first = new int[faces.size() + 1];
        for (int f = 0; f < faces.size(); f++) {
            first[f + 1] = first[f] + faces.get(f).size();
        }
        int[] vertex = new int[first[faces.size()]];
        int[] edge = new int[vertex.length];
        float[] uvs = new float[vertex.length * Face.UV_SIZE];
        float scale = MeshDataConverter.imageScale(mesh);
        for (int f = 0; f < faces.size(); f++) {
            Face face = faces.get(f);
            float[] ofFace = face.uvs() != null ? face.uvs() : MeshDataConverter.projectedUvs(mesh, face, scale);
            System.arraycopy(ofFace, 0, uvs, first[f] * Face.UV_SIZE, ofFace.length);
            for (int i = 0; i < face.size(); i++) {
                vertex[first[f] + i] = face.vertices()[i];
                edge[first[f] + i] = mesh.edgeAt(f, i);
            }
        }
        float[] places = new float[mesh.vertices().size() * 3];
        for (int v = 0; v < mesh.vertices().size(); v++) {
            Vector3f p = mesh.vertices().get(v);
            places[v * 3] = p.x();
            places[v * 3 + 1] = p.y();
            places[v * 3 + 2] = p.z();
        }
        return new Level(places, first, vertex, edge, mesh.edges().size(), uvs);
    }

    /**
     * The new vertices are the moved old ones, then one for each edge, then one for each face. The new edges are the
     * two halves of each old one, then one from the middle of the edge at each corner to the middle of its face.
     */
    private static Level split(Level old) {
        int vertices = old.places.length / 3;
        int edges = old.edges;
        int faces = old.first.length - 1;
        int corners = old.vertex.length;
        float[] places = new float[(vertices + edges + faces) * 3];
        System.arraycopy(old.places, 0, places, 0, vertices * 3);

        int[] start = new int[edges]; // the two ends of each edge
        int[] end = new int[edges];
        int[] facesAt = new int[edges];
        for (int f = 0; f < faces; f++) {
            int size = old.first[f + 1] - old.first[f];
            int middle = vertices + edges + f;
            for (int c = old.first[f]; c < old.first[f + 1]; c++) {
                add(places, middle, old.places, old.vertex[c], 1.0f / size);
                int e = old.edge[c];
                if (facesAt[e]++ == 0) {
                    start[e] = old.vertex[c];
                    end[e] = old.vertex[c + 1 < old.first[f + 1] ? c + 1 : old.first[f]];
                }
            }
        }

        // The middle of an edge: of its ends, and between two faces of their middles, too.
        for (int f = 0; f < faces; f++) {
            for (int c = old.first[f]; c < old.first[f + 1]; c++) {
                int e = old.edge[c];
                if (facesAt[e] == 2) {
                    add(places, vertices + e, places, vertices + edges + f, 0.25f);
                }
            }
        }
        float[] faceSums = new float[vertices * 3];
        float[] edgeSums = new float[vertices * 3];
        float[] borderSums = new float[vertices * 3];
        int[] faceCount = new int[vertices];
        int[] edgeCount = new int[vertices];
        int[] borderCount = new int[vertices];
        for (int f = 0; f < faces; f++) {
            for (int c = old.first[f]; c < old.first[f + 1]; c++) {
                faceCount[old.vertex[c]]++;
                add(faceSums, old.vertex[c], places, vertices + edges + f, 1.0f);
            }
        }
        for (int e = 0; e < edges; e++) {
            boolean border = facesAt[e] != 2;
            for (int side = 0; side < 2; side++) {
                int v = side == 0 ? start[e] : end[e];
                int other = side == 0 ? end[e] : start[e];
                add(places, vertices + e, old.places, v, border ? 0.5f : 0.25f);
                add(edgeSums, v, old.places, v, 0.5f);
                add(edgeSums, v, old.places, other, 0.5f);
                edgeCount[v]++;
                if (border) {
                    add(borderSums, v, old.places, other, 1.0f);
                    borderCount[v]++;
                }
            }
        }

        for (int v = 0; v < vertices; v++) {
            int n = edgeCount[v];
            for (int k = v * 3; k < v * 3 + 3; k++) {
                if (borderCount[v] == 0 && n > 0 && faceCount[v] > 0) {
                    places[k] = (faceSums[k] / faceCount[v] + 2 * edgeSums[k] / n + (n - 3) * old.places[k]) / n;
                } else if (borderCount[v] == 2 && faceCount[v] > 1) {
                    places[k] = 0.75f * old.places[k] + 0.125f * borderSums[k];
                }
            }
        }

        int[] first = new int[corners + 1];
        int[] vertex = new int[corners * 4];
        int[] edge = new int[corners * 4];
        float[] uvs = new float[corners * 4 * Face.UV_SIZE];
        for (int f = 0; f < faces; f++) {
            int from = old.first[f];
            int size = old.first[f + 1] - from;
            float[] middle = new float[Face.UV_SIZE];
            for (int i = 0; i < size * Face.UV_SIZE; i++) {
                middle[i % Face.UV_SIZE] += old.uvs[from * Face.UV_SIZE + i] / size;
            }
            for (int i = 0; i < size; i++) {
                int c = from + i;
                int before = from + (i + size - 1) % size;
                int after = from + (i + 1) % size;
                int v = old.vertex[c];
                int e = old.edge[c];
                int previous = old.edge[before];
                int at = c * 4;
                first[c + 1] = at + 4;
                vertex[at] = v;
                vertex[at + 1] = vertices + e;
                vertex[at + 2] = vertices + edges + f;
                vertex[at + 3] = vertices + previous;
                edge[at] = 2 * e + (v == start[e] ? 0 : 1);
                edge[at + 1] = 2 * edges + c;
                edge[at + 2] = 2 * edges + before;
                edge[at + 3] = 2 * previous + (v == start[previous] ? 0 : 1);
                for (int k = 0; k < Face.UV_SIZE; k++) {
                    float own = old.uvs[c * Face.UV_SIZE + k];
                    uvs[at * Face.UV_SIZE + k] = own;
                    uvs[(at + 1) * Face.UV_SIZE + k] = (own + old.uvs[after * Face.UV_SIZE + k]) / 2;
                    uvs[(at + 2) * Face.UV_SIZE + k] = middle[k];
                    uvs[(at + 3) * Face.UV_SIZE + k] = (own + old.uvs[before * Face.UV_SIZE + k]) / 2;
                }
            }
        }
        return new Level(places, first, vertex, edge, 2 * edges + corners, uvs);
    }

    private static void add(float[] to, int at, float[] from, int which, float weight) {
        to[at * 3] += from[which * 3] * weight;
        to[at * 3 + 1] += from[which * 3 + 1] * weight;
        to[at * 3 + 2] += from[which * 3 + 2] * weight;
    }

    /** All faces are quads by now. The edges are handed over, so they need not be searched for again. */
    private static PolygonMesh polygons(Level level) {
        List<Vector3f> vertices = new ArrayList<>(level.places.length / 3);
        for (int i = 0; i < level.places.length; i += 3) {
            vertices.add(new Vector3f(level.places[i], level.places[i + 1], level.places[i + 2]));
        }
        int count = level.first.length - 1;
        List<Face> faces = new ArrayList<>(count);
        Edge[] edges = new Edge[level.edges];
        int[][] ofFace = new int[count][];
        boolean[] smooth = new boolean[4]; // shared, as the arrays of a face are only read
        for (int f = 0; f < count; f++) {
            int from = f * 4;
            faces.add(new Face(Arrays.copyOfRange(level.vertex, from, from + 4),
                    Arrays.copyOfRange(level.uvs, from * Face.UV_SIZE, (from + 4) * Face.UV_SIZE), smooth));
            ofFace[f] = Arrays.copyOfRange(level.edge, from, from + 4);
            for (int i = 0; i < 4; i++) {
                edges[ofFace[f][i]] = Edge.between(level.vertex[from + i], level.vertex[from + (i + 1) % 4]);
            }
        }
        return new PolygonMesh(vertices, faces).withEdges(Arrays.asList(edges), ofFace);
    }
}
