package com.simplerender.trace;

import com.simplerender.asset.MaterialData;
import com.simplerender.asset.MeshData;
import com.simplerender.asset.TextureData;
import com.simplerender.math.Matrix4f;
import com.simplerender.math.Vector3f;
import com.simplerender.scene.SceneSnapshot.MeshItem;
import com.simplerender.trace.nodes.NodeSurfaceReader;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.IntStream;

/** The triangles of all meshes in world space, with what is needed to shade a point on them. */
final class TraceScene {
    /** The attributes of a mesh, copied out of it once, however often it is in the scene. */
    private record Attributes(float[] positions, float[] normals, float[] tangents, float[] bitangents,
            float[] uv0, float[] uv1, int[] indices) {
        static Attributes of(MeshData mesh) {
            return new Attributes(mesh.positions(), mesh.normals(), mesh.tangents(), mesh.bitangents(),
                    mesh.texCoords0(), mesh.texCoords1(), mesh.indices());
        }
    }

    /**
     * A mesh with its material in the world.
     *
     * @param normalMatrix column-major 3x3 matrix that turns normals of the mesh into world space
     * @param mirrored     the transform turns the triangles around
     * @param first        number of its first triangle
     */
    record Item(MaterialData material, SurfaceReader reader, Attributes mesh, float[] model, float[] normalMatrix,
            boolean mirrored, int first) {
        /** Whether no light gets through. */
        boolean isSolid() {
            return material.alphaMode() == MaterialData.AlphaMode.OPAQUE && material.transmission() == 0.0f
                    && material.nodes() == null;
        }
    }

    private final Item[] items;
    private final int[] itemOf;      // per triangle
    private final float[] vertices;  // per triangle: its three corners in world space
    final Bvh bvh;
    /** Largest distance of a corner from the origin along one axis: how precise positions are. */
    final float extent;

    TraceScene(List<MeshItem> meshes) {
        Map<TextureData, Image> images = new ConcurrentHashMap<>();
        Function<TextureData, Image> pixels = texture -> images.computeIfAbsent(texture, Image::new);
        Map<MeshData, Attributes> attributes = new IdentityHashMap<>();
        List<Item> list = new ArrayList<>();
        int triangles = 0;
        for (MeshItem item : meshes) {
            float[] m = item.modelMatrix();
            float[] normalMatrix = normalMatrix(m);
            if (normalMatrix == null) {
                continue; // squashed flat
            }
            MaterialData material = item.material();
            SurfaceReader reader = material.nodes() != null
                    ? new NodeSurfaceReader(material.nodes(), pixels) : new PlainSurfaceReader(material, pixels);
            Attributes mesh = attributes.computeIfAbsent(item.mesh(), Attributes::of);
            list.add(new Item(material, reader, mesh, m, normalMatrix, Matrix4f.isMirroring(m), triangles));
            triangles += mesh.indices().length / 3;
        }
        items = list.toArray(Item[]::new);
        itemOf = new int[triangles];
        vertices = new float[triangles * 9];
        boolean[] solid = new boolean[triangles];
        for (int i = 0; i < items.length; i++) {
            Item item = items[i];
            int index = i;
            int[] indices = item.mesh().indices();
            float[] p = item.mesh().positions();
            float[] m = item.model();
            boolean opaque = item.isSolid();
            IntStream.range(0, indices.length / 3).parallel().forEach(t -> {
                int triangle = item.first() + t;
                itemOf[triangle] = index;
                solid[triangle] = opaque;
                for (int corner = 0; corner < 3; corner++) {
                    int v = indices[t * 3 + corner] * 3;
                    for (int axis = 0; axis < 3; axis++) {
                        float value = m[axis] * p[v] + m[4 + axis] * p[v + 1] + m[8 + axis] * p[v + 2] + m[12 + axis];
                        // A broken corner would spoil the boxes around it; the triangle collapses instead.
                        vertices[triangle * 9 + corner * 3 + axis] = Float.isFinite(value) ? value : 0.0f;
                    }
                }
            });
        }
        float largest = 0.0f;
        for (float value : vertices) {
            largest = Math.max(largest, Math.abs(value));
        }
        extent = largest;
        bvh = new Bvh(vertices, solid);
    }

    int size() {
        return itemOf.length;
    }

    Item item(int triangle) {
        return items[itemOf[triangle]];
    }

    Vector3f corner(int triangle, int corner) {
        int at = triangle * 9 + corner * 3;
        return new Vector3f(vertices[at], vertices[at + 1], vertices[at + 2]);
    }

    /** The true normal of a triangle, on the side that counts as its front; twice its area long. */
    Vector3f areaNormal(int triangle) {
        Vector3f a = corner(triangle, 0);
        Vector3f normal = corner(triangle, 1).subtract(a).cross(corner(triangle, 2).subtract(a));
        return item(triangle).mirrored() ? normal.scale(-1.0f) : normal;
    }

    /**
     * Where a ray that hits a smooth surface should continue from, so that the flat triangles do not show in the
     * shadows: the point is lifted towards the curved surface its vertex normals describe (Hanika, "Hacking the
     * Shadow Terminator", 2021).
     */
    Vector3f smoothPosition(int triangle, float u, float v, Vector3f position, float side) {
        Item item = item(triangle);
        int[] indices = item.mesh().indices();
        float[] normals = item.mesh().normals();
        Vector3f lifted = position;
        for (int corner = 0; corner < 3; corner++) {
            float weight = corner == 0 ? 1.0f - u - v : corner == 1 ? u : v;
            int n = indices[(triangle - item.first()) * 3 + corner] * 3;
            Vector3f normal = transform(item.normalMatrix(), normals[n], normals[n + 1], normals[n + 2])
                    .normalize().scale(side);
            float below = Math.min(position.subtract(corner(triangle, corner)).dot(normal), 0.0f);
            lifted = lifted.subtract(normal.scale(weight * below));
        }
        return lifted;
    }

    /**
     * The point of a triangle at the barycentric coordinates {@code u} and {@code v}, with everything that
     * {@code mesh.vert} hands to a fragment shader.
     *
     * @param pixel size of one pixel here, for {@link SurfacePoint#right} and {@link SurfacePoint#up}
     * @param screenRight the way to the right in the picture
     */
    SurfacePoint point(int triangle, float u, float v, Vector3f toViewer, float pixel, Vector3f screenRight) {
        Item item = item(triangle);
        Vector3f areaNormal = areaNormal(triangle);
        Vector3f towardsViewer = areaNormal.dot(toViewer) < 0.0f ? areaNormal.scale(-1.0f) : areaNormal;
        SurfacePoint right = null;
        SurfacePoint up = null;
        if (item.reader().needsNeighbours()) {
            Vector3f n = towardsViewer.normalize();
            Vector3f along = screenRight.subtract(n.scale(n.dot(screenRight)));
            if (along.dot(along) < 1e-8f) {
                along = corner(triangle, 1).subtract(corner(triangle, 0));
            }
            along = along.normalize();
            right = pointAt(triangle, neighbour(triangle, u, v, along.scale(pixel)), toViewer, towardsViewer,
                    null, null);
            up = pointAt(triangle, neighbour(triangle, u, v, n.cross(along).scale(pixel)), toViewer, towardsViewer,
                    null, null);
        }
        return pointAt(triangle, new float[] { u, v }, toViewer, towardsViewer, right, up);
    }

    /** The barycentric coordinates of the point that is {@code offset} away from those given, along the triangle. */
    private float[] neighbour(int triangle, float u, float v, Vector3f offset) {
        Vector3f a = corner(triangle, 0);
        Vector3f e1 = corner(triangle, 1).subtract(a);
        Vector3f e2 = corner(triangle, 2).subtract(a);
        float d11 = e1.dot(e1);
        float d12 = e1.dot(e2);
        float d22 = e2.dot(e2);
        float determinant = d11 * d22 - d12 * d12;
        if (!(determinant > 0.0f)) {
            return new float[] { u, v };
        }
        float o1 = offset.dot(e1);
        float o2 = offset.dot(e2);
        return new float[] { u + (d22 * o1 - d12 * o2) / determinant, v + (d11 * o2 - d12 * o1) / determinant };
    }

    private SurfacePoint pointAt(int triangle, float[] at, Vector3f toViewer, Vector3f towardsViewer,
            SurfacePoint right, SurfacePoint up) {
        Item item = item(triangle);
        Attributes mesh = item.mesh();
        float u = at[0];
        float v = at[1];
        float w = 1.0f - u - v;
        int t = (triangle - item.first()) * 3;
        int a = mesh.indices()[t];
        int b = mesh.indices()[t + 1];
        int c = mesh.indices()[t + 2];
        Vector3f position = corner(triangle, 0).scale(w)
                .add(corner(triangle, 1).scale(u))
                .add(corner(triangle, 2).scale(v));
        Vector3f normal = mix(mesh.normals(), a, b, c, w, u, v);
        normal = transform(item.normalMatrix(), normal.x(), normal.y(), normal.z()).normalize();
        float side = normal.dot(towardsViewer) < 0.0f ? -1.0f : 1.0f;
        float[] uv0 = mesh.uv0();
        float[] uv1 = mesh.uv1();
        return new SurfacePoint(position, mix(mesh.positions(), a, b, c, w, u, v), normal,
                Matrix4f.transformDirection(item.model(), mix(mesh.tangents(), a, b, c, w, u, v)),
                Matrix4f.transformDirection(item.model(), mix(mesh.bitangents(), a, b, c, w, u, v)), side,
                w * uv0[a * 2] + u * uv0[b * 2] + v * uv0[c * 2],
                w * uv0[a * 2 + 1] + u * uv0[b * 2 + 1] + v * uv0[c * 2 + 1],
                w * uv1[a * 2] + u * uv1[b * 2] + v * uv1[c * 2],
                w * uv1[a * 2 + 1] + u * uv1[b * 2 + 1] + v * uv1[c * 2 + 1],
                toViewer, right, up);
    }

    private static Vector3f mix(float[] values, int a, int b, int c, float wa, float wb, float wc) {
        return new Vector3f(
                wa * values[a * 3] + wb * values[b * 3] + wc * values[c * 3],
                wa * values[a * 3 + 1] + wb * values[b * 3 + 1] + wc * values[c * 3 + 1],
                wa * values[a * 3 + 2] + wb * values[b * 3 + 2] + wc * values[c * 3 + 2]);
    }

    private static Vector3f transform(float[] m, float x, float y, float z) {
        return new Vector3f(
                m[0] * x + m[3] * y + m[6] * z,
                m[1] * x + m[4] * y + m[7] * z,
                m[2] * x + m[5] * y + m[8] * z);
    }

    /** {@code transpose(inverse(model))} up to a positive factor, or {@code null} if there is no inverse. */
    private static float[] normalMatrix(float[] m) {
        Vector3f x = new Vector3f(m[0], m[1], m[2]);
        Vector3f y = new Vector3f(m[4], m[5], m[6]);
        Vector3f z = new Vector3f(m[8], m[9], m[10]);
        float determinant = x.dot(y.cross(z));
        if (!(Math.abs(determinant) > 0.0f) || !Float.isFinite(determinant)) {
            return null;
        }
        float sign = Math.signum(determinant);
        Vector3f a = y.cross(z).scale(sign);
        Vector3f b = z.cross(x).scale(sign);
        Vector3f c = x.cross(y).scale(sign);
        return new float[] { a.x(), a.y(), a.z(), b.x(), b.y(), b.z(), c.x(), c.y(), c.z() };
    }
}
