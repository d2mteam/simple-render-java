package com.simplerender.animation;

import java.util.Arrays;

/**
 * Points on a surface that pass heat on to their neighbours, while something below holds each of them at a warmth of
 * its own. Finds out how warm they are in the end.
 *
 * <p>Heat needs many small steps to get anywhere between close points, so the work goes on at several sizes at once:
 * a {@link #coarser} surface has one point for every small patch of this one ("multigrid"). That keeps the number of
 * rounds low, however fine a mesh is.
 */
final class HeatSurface {
    /** A surface with fewer points is solved without a coarser one. */
    private static final int FEW = 300;
    private static final int MAX_ROUNDS = 100;
    /** The error that may be left, squared and compared with the heat; it changes a warmth by less than 0.001. */
    private static final double TOLERANCE = 1e-6;

    private final int count;
    private final int[] first; // where the neighbours of each point start, and at the end how many there are
    private final int[] neighbours;
    private final float[] flow; // how well heat goes to each of them
    private final float[] total; // the flow to all neighbours together, and the hold
    private final int[] patchOf; // the point of the coarser surface that each one is a part of
    private final HeatSurface coarser; // null if this one has only few points

    /**
     * @param edges two points for each edge; an edge may come twice, once for each triangle
     * @param flow  for each edge how well it conducts heat, not negative
     * @param hold  for each point how strongly it is held at its own warmth, more than 0
     */
    HeatSurface(int[] edges, float[] flow, float[] hold) {
        count = hold.length;
        int[] start = new int[count + 1];
        for (int point : edges) {
            start[point + 1]++;
        }
        for (int i = 0; i < count; i++) {
            start[i + 1] += start[i];
        }
        int[] others = new int[edges.length];
        float[] flows = new float[edges.length];
        int[] next = start.clone();
        for (int k = 0; k < edges.length; k++) {
            int at = next[edges[k]]++;
            others[at] = edges[k ^ 1]; // the other end
            flows[at] = flow[k / 2];
        }
        // Joins what goes to the same neighbour.
        first = new int[count + 1];
        total = hold.clone();
        int[] place = new int[count]; // of the latest entry for each neighbour, counted from 1
        int written = 0;
        for (int i = 0; i < count; i++) {
            for (int k = start[i]; k < start[i + 1]; k++) {
                int other = others[k];
                float amount = flows[k];
                if (other == i || amount == 0) {
                    continue;
                }
                total[i] += amount;
                if (place[other] > first[i]) { // written for this point already
                    flows[place[other] - 1] += amount;
                } else {
                    others[written] = other;
                    flows[written] = amount;
                    place[other] = ++written;
                }
            }
            first[i + 1] = written;
        }
        neighbours = Arrays.copyOf(others, written);
        this.flow = Arrays.copyOf(flows, written);

        patchOf = count > FEW ? patches() : null;
        int patchCount = patchOf == null ? count : Arrays.stream(patchOf).max().orElse(0) + 1;
        coarser = patchCount < count * 0.7 ? coarser(patchCount, hold) : null;
    }

    // ---- The coarser surface ----------------------------------------------------------------

    /** Puts every point with all its neighbours into a patch, as far as they are free, then the others beside them. */
    private int[] patches() {
        int[] patch = new int[count];
        Arrays.fill(patch, -1);
        int patches = 0;
        for (int i = 0; i < count; i++) {
            boolean free = patch[i] < 0;
            for (int k = first[i]; free && k < first[i + 1]; k++) {
                free = patch[neighbours[k]] < 0;
            }
            if (free) {
                patch[i] = patches;
                for (int k = first[i]; k < first[i + 1]; k++) {
                    patch[neighbours[k]] = patches;
                }
                patches++;
            }
        }
        int[] whole = patch.clone();
        for (int i = 0; i < count; i++) {
            float most = 0;
            for (int k = first[i]; whole[i] < 0 && k < first[i + 1]; k++) {
                if (whole[neighbours[k]] >= 0 && flow[k] > most) {
                    most = flow[k];
                    patch[i] = whole[neighbours[k]];
                }
            }
            if (patch[i] < 0) {
                patch[i] = patches++;
            }
        }
        return patch;
    }

    private HeatSurface coarser(int patches, float[] hold) {
        int[] edges = new int[neighbours.length];
        float[] flows = new float[neighbours.length / 2];
        // Between patches, the way is as many times longer as a patch is wide.
        float shorter = (float) Math.sqrt((double) patches / count);
        int written = 0;
        for (int i = 0; i < count; i++) {
            for (int k = first[i]; k < first[i + 1]; k++) {
                if (neighbours[k] > i) {
                    edges[written * 2] = patchOf[i];
                    edges[written * 2 + 1] = patchOf[neighbours[k]];
                    flows[written++] = flow[k] * shorter;
                }
            }
        }
        float[] holds = new float[patches];
        for (int i = 0; i < count; i++) {
            holds[patchOf[i]] += hold[i];
        }
        return new HeatSurface(edges, flows, holds);
    }

    // ---- Solving ----------------------------------------------------------------------------

    /** The numbers of one calculation on this surface; they are made once, as there are many rounds. */
    private final class Work {
        final float[] heat = new float[count];
        final float[] warmth = new float[count];
        final float[] rest = new float[count];
        final Work rough = coarser == null ? null : coarser.new Work();
    }

    /**
     * How warm each point is once nothing changes any more, by the method of conjugate gradients.
     *
     * @param heat for each point its own warmth times its hold
     */
    float[] warmth(float[] heat) {
        Work work = new Work();
        float[] warmth = new float[count];
        float[] rest = heat.clone(); // what is still wrong
        float[] step = new float[count];
        float[] result = new float[count];
        double whole = 0;
        for (int i = 0; i < count; i++) {
            whole += (double) heat[i] * heat[i] / total[i];
        }
        double before = 1;
        for (int round = 0; round < MAX_ROUNDS; round++) {
            System.arraycopy(rest, 0, work.heat, 0, count);
            guess(work);
            double error = dot(rest, work.warmth);
            if (error <= TOLERANCE * whole) {
                break;
            }
            float keep = round == 0 ? 0 : (float) (error / before);
            for (int i = 0; i < count; i++) {
                step[i] = work.warmth[i] + keep * step[i];
            }
            lost(step, result);
            float length = (float) (error / dot(step, result));
            for (int i = 0; i < count; i++) {
                warmth[i] += length * step[i];
                rest[i] -= length * result[i];
            }
            before = error;
        }
        return warmth;
    }

    /** Roughly the warmth that belongs to the heat of {@code work}. */
    private void guess(Work work) {
        Arrays.fill(work.warmth, 0);
        relax(work, true);
        if (coarser == null) {
            relax(work, false);
            relax(work, true);
        } else {
            lost(work.warmth, work.rest);
            Arrays.fill(work.rough.heat, 0);
            for (int i = 0; i < count; i++) {
                work.rough.heat[patchOf[i]] += work.heat[i] - work.rest[i];
            }
            coarser.guess(work.rough);
            for (int i = 0; i < count; i++) {
                work.warmth[i] += work.rough.warmth[patchOf[i]];
            }
        }
        relax(work, false); // the other way round than at first, so that no direction is preferred
    }

    /** Sets each point after the other to the warmth that its neighbours give it now. */
    private void relax(Work work, boolean forwards) {
        float[] warmth = work.warmth;
        for (int n = 0; n < count; n++) {
            int i = forwards ? n : count - 1 - n;
            float gets = work.heat[i];
            for (int k = first[i]; k < first[i + 1]; k++) {
                gets += flow[k] * warmth[neighbours[k]];
            }
            warmth[i] = gets / total[i];
        }
    }

    /** The heat that would have to come to each point to keep it at its warmth. */
    private void lost(float[] warmth, float[] result) {
        for (int i = 0; i < count; i++) {
            float gets = 0;
            for (int k = first[i]; k < first[i + 1]; k++) {
                gets += flow[k] * warmth[neighbours[k]];
            }
            result[i] = total[i] * warmth[i] - gets;
        }
    }

    private static double dot(float[] a, float[] b) {
        double sum = 0;
        for (int i = 0; i < a.length; i++) {
            sum += (double) a[i] * b[i];
        }
        return sum;
    }
}
