package com.hexvane.snowballs.throwing;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Gameplay tuning and continuous collision math, independent of the server. */
public final class ThrowMath {
    private static final double MAX_MOMENTUM = 14;
    private static final double MOMENTUM_SHARE = 0.55;
    private static final double AIRBORNE_LIFT = 1.1;
    private static final double SLAM_PITCH = -0.72;

    private ThrowMath() {}

    /** An immutable vector, so the math reads like the formulas and cannot alias. */
    public record Vec(double x, double y, double z) {
        public static final Vec ZERO = new Vec(0, 0, 0);

        public static Vec of(Vector3dc v) {
            return new Vec(v.x(), v.y(), v.z());
        }

        public Vector3d toJoml() {
            return new Vector3d(x, y, z);
        }

        public Vec add(Vec v) {
            return new Vec(x + v.x, y + v.y, z + v.z);
        }

        public Vec sub(Vec v) {
            return new Vec(x - v.x, y - v.y, z - v.z);
        }

        public Vec scale(double s) {
            return new Vec(x * s, y * s, z * s);
        }

        public double dot(Vec v) {
            return x * v.x + y * v.y + z * v.z;
        }

        public double length() {
            return Math.sqrt(dot(this));
        }

        public Vec normalized() {
            double length = length();
            return length > 1e-8 ? scale(1 / length) : new Vec(0, 0, -1);
        }
    }

    public enum Style { NORMAL, POWER, UNDERHAND, FASTBALL, SLAM }

    public record Launch(Vec velocity, Style style) {}

    public static Launch launch(Vec look, Vec momentum, double charge, boolean sneak,
                                boolean sprint, boolean airborne, boolean big) {
        charge = Double.isFinite(charge) ? Math.clamp(charge, 0, 1) : 0;
        look = look.normalized();
        Style style = look.y < SLAM_PITCH ? Style.SLAM : sneak ? Style.UNDERHAND
            : sprint ? Style.FASTBALL : charge >= 0.5 ? Style.POWER : Style.NORMAL;
        double speed = 18 + 15 * charge;
        double lift = 3.8 + 5.5 * charge;
        switch (style) {
            case UNDERHAND -> {
                speed = 11 + 8 * charge;
                lift = 10 + 6 * charge;
            }
            case FASTBALL -> {
                speed = 29 + 9 * charge;
                lift = 2.2 + 2 * charge;
            }
            case SLAM -> {
                speed = 23 + 12 * charge;
                lift = 0;
            }
            default -> {}
        }
        if (big) {
            speed *= 0.65;
            lift *= 0.8;
        }
        // Client movement contributes only a bounded part, including upwards jumping momentum.
        if (!Double.isFinite(momentum.length())) momentum = Vec.ZERO;
        if (momentum.length() > MAX_MOMENTUM) momentum = momentum.normalized().scale(MAX_MOMENTUM);
        Vec velocity = look.scale(speed).add(new Vec(0, lift + (airborne ? AIRBORNE_LIFT : 0), 0))
            .add(momentum.scale(MOMENTUM_SHARE));
        return new Launch(velocity, style);
    }

    /**
     * Every pair (i &lt; j) of snowballs that touch during this tick, found by sweep and prune on x: only pairs
     * whose swept boxes overlap get the exact test, so a crowded fight costs about n log n, not n squared.
     * Pairs come out in sweep order; the caller decides what happens when one snowball is in several.
     */
    public static List<int[]> collidingPairs(List<Vec> starts, List<Vec> ends, double[] radii) {
        int n = starts.size();
        Integer[] order = new Integer[n];
        double[] minX = new double[n];
        double[] maxX = new double[n];
        for (int i = 0; i < n; i++) {
            order[i] = i;
            minX[i] = Math.min(starts.get(i).x, ends.get(i).x) - radii[i];
            maxX[i] = Math.max(starts.get(i).x, ends.get(i).x) + radii[i];
        }
        Arrays.sort(order, Comparator.comparingDouble(i -> minX[i]));
        List<int[]> pairs = new ArrayList<>();
        for (int a = 0; a < n; a++) {
            int i = order[a];
            for (int b = a + 1; b < n && minX[order[b]] <= maxX[i]; b++) {
                int j = order[b];
                double r = radii[i] + radii[j];
                if (!overlaps(starts.get(i).y, ends.get(i).y, starts.get(j).y, ends.get(j).y, r)
                    || !overlaps(starts.get(i).z, ends.get(i).z, starts.get(j).z, ends.get(j).z, r)) continue;
                if (collide(starts.get(i), ends.get(i), starts.get(j), ends.get(j), r)) {
                    pairs.add(new int[] {Math.min(i, j), Math.max(i, j)});
                }
            }
        }
        return pairs;
    }

    private static boolean overlaps(double a0, double a1, double b0, double b1, double reach) {
        return Math.min(a0, a1) - reach <= Math.max(b0, b1) && Math.min(b0, b1) <= Math.max(a0, a1) + reach;
    }

    /** Closest distance while BOTH snowballs move across the same tick (not intersecting swept boxes). */
    public static boolean collide(Vec a0, Vec a1, Vec b0, Vec b1, double radius) {
        Vec relative = a0.sub(b0);
        Vec delta = a1.sub(a0).sub(b1.sub(b0));
        double denominator = delta.dot(delta);
        double t = denominator < 1e-12 ? 0 : Math.clamp(-relative.dot(delta) / denominator, 0, 1);
        Vec closest = relative.add(delta.scale(t));
        return closest.dot(closest) <= radius * radius;
    }
}
