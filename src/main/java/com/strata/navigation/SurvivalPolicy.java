package com.strata.navigation;

/** Distances in blocks, durations in game ticks and damage in health points. */
public final class SurvivalPolicy {
    private SurvivalPolicy() {}
    public static boolean guardMelee(double hp, int threats, double distance, boolean flanked, boolean holding) {
        return !flanked && (holding || (hp <= 10 || threats > 1) && distance <= 3.8);
    }

    public static boolean shortSpan(int length, int stock) {
        return length > 0 && length <= 6 && length <= stock;
    }

    public static int pillarHeight(int stock, double nearest, int count) {
        return stock >= 2 && count >= 2 && nearest <= 8 ? Math.min(stock, 3) : 0;
    }

    public static final int GRACE = 100, RETRY = 10, MEMORY = 200;
    public static final int RESERVE = 60, DRIVER = 30, REROUTE = 400, STOP = 800;
    public static final long SAMPLE_NS = 2_000_000;

    public static final class Grace {
        private long since = -1;
        public boolean done(long now, boolean danger) {
            if (danger)
                since = -1;
            else if (since < 0)
                since = now;
            return !danger && now - since >= GRACE;
        }
    }

    public static final class Progress {
        private double best = Double.POSITIVE_INFINITY;
        private int work, idle;
        public int advance(double distance, int completed) {
            if (distance < best - 0.5 || completed > work) {
                best = Math.min(best, distance);
                work = completed;
                idle = 0;
            } else
                idle++;
            return idle >= STOP ? 2 : idle == REROUTE ? 1 : 0;
        }
    }

    public record Source(double x, double y, double z, double vx, double vz, double speed, double reach, double hit,
            boolean pursuing, double confidence, String kind, boolean exposed) {
        public Source(double x, double y, double z, double vx, double vz, double speed, double reach, double hit,
                boolean pursuing, double confidence) {
            this(x, y, z, vx, vz, speed, reach, hit, pursuing, confidence, "mob", false);
        }
        public double damage(double px, double py, double pz, double eta, boolean clear) {
            if (eta > 120)
                return 0;
            double lead = Math.min(20, eta);
            double dx = px - x - vx * lead, dz = pz - z - vz * lead;
            double d = Math.sqrt(dx * dx + dz * dz + (py - y) * (py - y));
            double contact = reach + speed * Math.min(30, Math.max(0, eta - lead) + 5);
            double proximity = Math.clamp((contact + 3 - d) / 3, 0, 1);
            double certainty = eta <= 20 ? 1 : eta <= 60 ? 1 - (eta - 20) / 100 : (120 - eta) / 100;
            return hit * proximity * confidence * certainty * (clear ? 1 : 0.06) * (pursuing ? 1 : 0.65);
        }
    }

    public static boolean reject(double damage, double hp, boolean urgent) {
        return !urgent && damage >= hp * 0.85;
    }
    public static boolean executionAir(double remaining) {
        return remaining >= DRIVER;
    }

    public static boolean night(long time) {
        return Math.floorMod(time, 24000) >= 13000;
    }
    public static boolean dive(double air, double out, double work, double back) {
        return air >= out + work + back + RESERVE;
    }
    public static boolean warn(boolean correct, float progress) {
        return !correct && progress > 0 && progress < 1f / 100;
    }
    public static int fuel(int count, int duration, int progress, int available, int burn) {
        return Math.ceilDiv(Math.max(0, count * duration - progress - available), burn);
    }
}
