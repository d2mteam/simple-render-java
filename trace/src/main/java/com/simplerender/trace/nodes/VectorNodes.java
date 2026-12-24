package com.simplerender.trace.nodes;

import static com.simplerender.trace.nodes.GlslMath.clamp;
import static com.simplerender.trace.nodes.GlslMath.mix;

import com.simplerender.asset.node.NodeValue;
import com.simplerender.math.Vector3f;
import com.simplerender.trace.SurfacePoint;

/** The Vector nodes. */
final class VectorNodes {
    private VectorNodes() {
    }

    static void compile(NodeCompiler c) {
        switch (c.node().type()) {
            case MAPPING -> mapping(c);
            case NORMAL_MAP -> normalMap(c);
            case BUMP -> bump(c);
            case VECTOR_MATH -> vectorMath(c);
            default -> throw new IllegalStateException("Not a vector node: " + c.node().type());
        }
    }

    private static void mapping(NodeCompiler c) {
        int type = c.choiceIndex("Type");
        int vector = c.in("Vector");
        int location = type >= 2 ? -1 : c.in("Location"); // hidden for Vector and Normal
        int rotation = c.in("Rotation");
        int scale = c.in("Scale");
        // A rotation that is the same everywhere is worked out once.
        float[] fixed = c.isUnlinked("Rotation") ? rotationMatrix(((NodeValue.Xyz) c.node().input("Rotation")).vector())
                : null;
        int out = c.out("Vector");
        c.step((p, r) -> {
            float[] m = fixed != null ? fixed : rotationMatrix(r.vector(rotation));
            float x = r.get(vector);
            float y = r.get(vector + 1);
            float z = r.get(vector + 2);
            if (type == 1) {
                x -= r.get(location);
                y -= r.get(location + 1);
                z -= r.get(location + 2);
                r.set(out, divide(m[0] * x + m[3] * y + m[6] * z, r.get(scale)),
                        divide(m[1] * x + m[4] * y + m[7] * z, r.get(scale + 1)),
                        divide(m[2] * x + m[5] * y + m[8] * z, r.get(scale + 2)));
                return;
            }
            boolean normal = type == 3;
            x = normal ? divide(x, r.get(scale)) : x * r.get(scale);
            y = normal ? divide(y, r.get(scale + 1)) : y * r.get(scale + 1);
            z = normal ? divide(z, r.get(scale + 2)) : z * r.get(scale + 2);
            float outX = m[0] * x + m[1] * y + m[2] * z;
            float outY = m[3] * x + m[4] * y + m[5] * z;
            float outZ = m[6] * x + m[7] * y + m[8] * z;
            if (type == 0) {
                r.set(out, outX + r.get(location), outY + r.get(location + 1), outZ + r.get(location + 2));
            } else if (normal && outX * outX + outY * outY + outZ * outZ > 0.0f) {
                r.set(out, new Vector3f(outX, outY, outZ).normalize());
            } else {
                r.set(out, outX, outY, outZ);
            }
        });
    }

    /** Rz * Ry * Rx for Euler angles in degrees, row by row. */
    private static float[] rotationMatrix(Vector3f degrees) {
        float cx = (float) Math.cos(Math.toRadians(degrees.x()));
        float cy = (float) Math.cos(Math.toRadians(degrees.y()));
        float cz = (float) Math.cos(Math.toRadians(degrees.z()));
        float sx = (float) Math.sin(Math.toRadians(degrees.x()));
        float sy = (float) Math.sin(Math.toRadians(degrees.y()));
        float sz = (float) Math.sin(Math.toRadians(degrees.z()));
        return new float[] {
            cz * cy, cz * sy * sx - sz * cx, cz * sy * cx + sz * sx,
            sz * cy, sz * sy * sx + cz * cx, sz * sy * cx - cz * sx,
            -sy, cy * sx, cy * cx };
    }

    private static void normalMap(NodeCompiler c) {
        int color = c.in("Color");
        int strength = c.in("Strength");
        boolean secondSet = c.choiceIndex("UV Map") == 1;
        if (secondSet) {
            c.useNeighbours();
        }
        int out = c.out("Normal");
        c.step((p, r) -> {
            Vector3f right = p.tangent().normalize();
            Vector3f top = p.bitangent().normalize();
            if (secondSet && (p.right() == null || p.up() == null)) {
                r.set(out, p.faceNormal());
                return;
            }
            if (secondSet) {
                // The mesh has no tangents for UV set 1: find them by comparing with the neighbouring points.
                Vector3f dx = p.right().position().subtract(p.position());
                Vector3f dy = p.up().position().subtract(p.position());
                float uDx = p.right().u1() - p.u1();
                float vDx = p.right().v1() - p.v1();
                float uDy = p.up().u1() - p.u1();
                float vDy = p.up().v1() - p.v1();
                float side = uDx * vDy - uDy * vDx < 0.0f ? -1.0f : 1.0f;
                Vector3f alongU = dx.scale(vDy).subtract(dy.scale(vDx)).scale(side);
                Vector3f againstV = dx.scale(uDy).subtract(dy.scale(uDx)).scale(side);
                if (alongU.dot(alongU) > 0.0f && againstV.dot(againstV) > 0.0f) {
                    right = alongU.normalize();
                    top = againstV.normalize();
                }
            }
            float bendX = (r.get(color) * 2.0f - 1.0f) * r.get(strength);
            float bendY = (r.get(color + 1) * 2.0f - 1.0f) * r.get(strength);
            float bendZ = Math.max(r.get(color + 2) * 2.0f - 1.0f, 0.001f);
            r.set(out, right.scale(bendX).add(top.scale(bendY)).add(p.meshNormal().scale(bendZ)).normalize()
                    .scale(p.side()));
        });
    }

    /** Tilts the normal by how fast Height times Distance changes towards the neighbouring points. */
    private static void bump(NodeCompiler c) {
        int height = c.in("Height");
        int strength = c.in("Strength");
        int distance = c.in("Distance");
        int normal = c.in("Normal");
        int out = c.out("Normal");
        if (c.isUnlinked("Height") && c.isUnlinked("Distance")) {
            c.step((p, r) -> r.set(out, r.vector(normal).normalize())); // flat: nothing changes anywhere
            return;
        }
        float sign = c.toggle("Invert") ? -1.0f : 1.0f;
        Program neighbour = c.separateProgram(separate -> {
            int h = separate.in("Height");
            int d = separate.in("Distance");
            int product = separate.temporary();
            separate.step((p, r) -> r.set(product, r.get(h) * r.get(d)));
            return product;
        });
        c.useNeighbours();
        c.step((p, r) -> {
            Vector3f unbent = r.vector(normal).normalize();
            SurfacePoint right = p.right();
            SurfacePoint up = p.up();
            if (right == null || up == null) {
                r.set(out, unbent);
                return;
            }
            Vector3f dpdx = right.position().subtract(p.position());
            Vector3f dpdy = up.position().subtract(p.position());
            Vector3f r1 = dpdy.cross(unbent);
            Vector3f r2 = unbent.cross(dpdx);
            float det = dpdx.dot(r1);
            if (det == 0.0f) {
                r.set(out, unbent);
                return;
            }
            float here = r.get(height) * r.get(distance);
            float dhdx = (neighbour.run(right).get(neighbour.result()) - here) * sign;
            float dhdy = (neighbour.run(up).get(neighbour.result()) - here) * sign;
            Vector3f gradient = r1.scale(dhdx).add(r2.scale(dhdy)).scale(Math.signum(det));
            Vector3f bumped = unbent.scale(Math.abs(det)).subtract(gradient).normalize();
            float t = clamp(r.get(strength), 0.0f, 1.0f);
            r.set(out, mix(unbent, bumped, t).normalize());
        });
    }

    private static void vectorMath(NodeCompiler c) {
        String operation = c.node().choice("Operation");
        int a = c.in("Vector");
        boolean scale = operation.equals("Scale");
        int b = scale || c.node().shownInputs().size() < 2 ? -1 : c.in("Vector 2");
        int factor = scale ? c.in("Scale") : -1;
        int vector = c.out("Vector");
        int value = c.out("Value");
        Step step = switch (operation) {
            case "Add" -> each(a, b, vector, (x, y) -> x + y);
            case "Subtract" -> each(a, b, vector, (x, y) -> x - y);
            case "Multiply" -> each(a, b, vector, (x, y) -> x * y);
            case "Divide" -> each(a, b, vector, VectorNodes::divide);
            case "Cross Product" -> (p, r) -> r.set(vector, r.vector(a).cross(r.vector(b)));
            case "Dot Product" -> (p, r) -> r.set(value, r.vector(a).dot(r.vector(b)));
            case "Distance" -> (p, r) -> r.set(value, r.vector(a).subtract(r.vector(b)).length());
            case "Length" -> (p, r) -> r.set(value, r.vector(a).length());
            case "Scale" -> (p, r) -> r.set(vector, r.vector(a).scale(r.get(factor)));
            case "Normalize" -> (p, r) -> r.set(vector, r.vector(a).normalize());
            case "Absolute" -> each(a, a, vector, (x, y) -> Math.abs(x));
            case "Minimum" -> each(a, b, vector, Math::min);
            case "Maximum" -> each(a, b, vector, Math::max);
            case "Floor" -> each(a, a, vector, (x, y) -> (float) Math.floor(x));
            case "Fraction" -> each(a, a, vector, (x, y) -> GlslMath.fract(x));
            case "Sine" -> each(a, a, vector, (x, y) -> (float) Math.sin(x));
            case "Cosine" -> each(a, a, vector, (x, y) -> (float) Math.cos(x));
            default -> throw new IllegalStateException("Unknown operation: " + operation);
        };
        c.step(step);
    }

    private interface Operation {
        float apply(float a, float b);
    }

    private static Step each(int a, int b, int out, Operation operation) {
        return (p, r) -> {
            for (int i = 0; i < 3; i++) {
                r.set(out + i, operation.apply(r.get(a + i), r.get(b + i)));
            }
        };
    }

    /** 0 instead of an undefined result. */
    private static float divide(float a, float b) {
        return b == 0.0f ? 0.0f : a / b;
    }
}
