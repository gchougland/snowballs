package com.hexvane.snowballs.throwing;

/** Gameplay tuning and continuous collision math, independent of the server. */
public final class ThrowMath {
    private ThrowMath() {}
    public record Vec(double x, double y, double z) {
        public Vec add(Vec v) { return new Vec(x + v.x, y + v.y, z + v.z); }
        public Vec sub(Vec v) { return new Vec(x - v.x, y - v.y, z - v.z); }
        public Vec scale(double s) { return new Vec(x * s, y * s, z * s); }
        public double dot(Vec v) { return x * v.x + y * v.y + z * v.z; }
        public double length() { return Math.sqrt(dot(this)); }
        public Vec normalized() { double n = length(); return n > 1e-8 ? scale(1 / n) : new Vec(0, 0, -1); }
    }
    public enum Style { NORMAL, POWER, UNDERHAND, FASTBALL, SLAM }
    public record Launch(Vec velocity, Style style) {}

    public static Launch launch(Vec look, Vec momentum, double charge, boolean sneak,
                                boolean sprint, boolean airborne, boolean big) {
        charge = Double.isFinite(charge) ? Math.clamp(charge, 0, 1) : 0;
        look = look.normalized();
        Style style = look.y < -0.72 ? Style.SLAM : sneak ? Style.UNDERHAND
            : sprint ? Style.FASTBALL : charge >= 0.5 ? Style.POWER : Style.NORMAL;
        double speed = 18 + 15 * charge;
        double lift = 3.8 + 5.5 * charge;
        if (style == Style.UNDERHAND) { speed = 11 + 8 * charge; lift = 10 + 6 * charge; }
        if (style == Style.FASTBALL) { speed = 29 + 9 * charge; lift = 2.2 + 2 * charge; }
        if (style == Style.SLAM) { speed = 23 + 12 * charge; lift = 0; }
        if (big) { speed *= 0.65; lift *= 0.8; }
        // Client movement contributes only a bounded part, including upwards jumping momentum.
        if (!Double.isFinite(momentum.length())) momentum = new Vec(0, 0, 0);
        if (momentum.length() > 14) momentum = momentum.normalized().scale(14);
        Vec velocity = look.scale(speed).add(new Vec(0, lift + (airborne ? 1.1 : 0), 0))
            .add(momentum.scale(0.55));
        return new Launch(velocity, style);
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
