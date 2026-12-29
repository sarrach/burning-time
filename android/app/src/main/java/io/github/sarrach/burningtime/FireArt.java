package io.github.sarrach.burningtime;

import java.util.Calendar;

/**
 * Draws one still of the fire for the widget and the lock screen.
 * This is a copy of the drawing in index.html (class Fire: buildLogs and the "flicker" flame).
 * When the fire changes there, change it here too. No Android classes in this file, so it runs anywhere.
 */
final class FireArt {
    /** The picture is SIZE by SIZE dots. The fire itself is 70 wide and sits in the middle. */
    static final int SIZE = 88;
    private static final int LEFT = 9, TOP = 2;
    private static final int N = 70, R = 78, ROWS = R + 8;
    private static final double K = N / 39.0;
    private static final double[][] LOGS = {{3, 40, 26, 34.5, 2.6}, {36, 40, 13, 34, 2.6}, {20.5, 43.5, 18.5, 31, 2.7}, {24, 42, 37, 37.5, 2.3}};
    private static final double[][] STICKS = {{12.5, 42, 18.5, 30.5, 0.95}, {27.5, 42, 21.5, 31, 0.95}};
    private static final int[] BAYER = {0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5};

    /** One dot: column, row, and how much of its cell it fills (0 to 1). */
    interface Dots { void dot(int col, int row, double fill); }

    // What to draw. mode is "lit", "unlit" or "out".
    String mode = "unlit";
    int[] slots = {};
    int sticks = 0;
    double burn = 0, stickBurn = 0, rain = 0, snow = 0, wind = 0;

    private final boolean[] taken = new boolean[N * ROWS];

    /** The pile and how far it has burned, the same sums as state() in index.html. */
    void burning(int[] all, long remaining, long log) {
        mode = "lit";
        long stick = log / 3;
        int n = all.length;
        if (remaining > n * log) {
            long k = remaining - n * log;
            slots = all;
            sticks = (int) Math.min(2, (k + stick - 1) / stick);
            stickBurn = clamp(1 - (k - (sticks - 1) * stick) / (double) stick);
        } else {
            int left = (int) Math.max(n > 0 ? 1 : 0, Math.min(n, (remaining + log - 1) / log));
            slots = java.util.Arrays.copyOf(all, left);
            burn = left > 0 ? clamp(1 - (remaining - (left - 1) * log) / (double) log) : 0;
        }
        burn = Math.round(burn * 50) / 50.0;
        stickBurn = Math.round(stickBurn * 50) / 50.0;
    }

    /** Night runs from 9pm to 6am, as in index.html. */
    static boolean night() {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        return h >= 21 || h < 6;
    }

    void draw(int f, Dots out) {
        Dots fire = (x, y, s) -> out.dot(x + LEFT, y + TOP, s);
        if ("out".equals(mode)) embers(f, fire);
        else {
            pile(fire);
            if ("lit".equals(mode) && slots.length + sticks > 0) flame(f, fire);
        }
        weather(f, out);
    }

    private void pile(Dots out) {
        java.util.Arrays.fill(taken, false);
        int[] order = slots.clone();
        java.util.Arrays.sort(order);
        boolean lit = "lit".equals(mode);
        int last = slots.length > 0 ? slots[slots.length - 1] : -1, n = order.length + sticks;
        for (int y = (int) Math.floor(24 * K); y < ROWS; y++) {
            for (int x = 0; x < N; x++) {
                double gx = x / K, gy = y / K, tone = -1;
                boolean inside = false;
                for (int q = 0; q < n; q++) {
                    boolean stick = q >= order.length;
                    int i = stick ? q - order.length : order[q];
                    double[] a = stick ? STICKS[i] : LOGS[i];
                    double ax = stick ? a[0] : 19.5 + (a[0] - 19.5) * 0.93, bx = stick ? a[2] : 19.5 + (a[2] - 19.5) * 0.93;
                    boolean burning = lit && (stick ? i == sticks - 1 : sticks == 0 && i == last);
                    double b = stick ? stickBurn : burn, r = a[4] * (burning ? 1 - b * 0.35 : 1);
                    double vx = bx - ax, vy = a[3] - a[1], len2 = vx * vx + vy * vy;
                    double t = clamp(((gx - ax) * vx + (gy - a[1]) * vy) / len2);
                    double px = ax + vx * t, py = a[1] + vy * t, dist = Math.hypot(gx - px, gy - py);
                    if (dist >= r + (stick ? 0.5 : 0.62)) continue;
                    if (dist >= r) { tone = -1; inside = false; continue; }
                    inside = true;
                    if (burning && h(x, y, 3) < Math.pow(b, 1.3) * 1.02) { tone = -1; continue; }
                    if (stick) { tone = 1; continue; }
                    double len = Math.sqrt(len2), nx = -vy / len, ny = vx / len;
                    if (ny < 0) { nx = -nx; ny = -ny; }
                    double side = ((gx - px) * nx + (gy - py) * ny) / r;
                    tone = side > -0.72 && side < -0.12 ? 0.3 + h(Math.floor(t * len * 1.2), i, 8) * 0.5 : 1;
                    if (dist > r - 0.42) tone = 1;
                    else if (t > 0.9) tone = (int) Math.floor(dist * 1.9) % 2 != 0 ? 1 : 0.1;
                }
                if (inside) taken[y * N + x] = true;
                if (tone > (BAYER[(y & 3) * 4 + (x & 3)] + 0.5) / 16) out.dot(x, y, 0.84);
            }
        }
    }

    private void flame(int f, Dots out) {
        int logs = slots.length;
        double grow = 1 - 0.12 * rain, g2 = Math.max(0, (grow - 0.1) / 0.9);
        double last = logs == 1 && sticks == 0 ? 1 - Math.pow(burn, 3) * 0.75
                : logs == 0 && sticks == 1 ? 1 - Math.pow(stickBurn, 3) * 0.75 : 1;
        double baseY = 37, t = f * 0.22;
        double tall = (11 + 5 * logs - burn * 5 + 1.8 * (sticks - stickBurn)) * g2 * last * (1 + 0.04 * Math.sin(t * 1.9));
        double wide = (4.5 + 1.7 * logs - burn * 1.7 + 0.6 * (sticks - stickBurn)) * (0.45 + 0.55 * Math.min(1, g2)) * (0.5 + 0.5 * last) * 1.12;
        double[][] licks = {{-0.34, 0.5, 0}, {0.02, 0.74, 2.2}, {0.33, 0.58, 4.1}};
        int sf = f / 6;
        for (int y = Math.max(0, (int) Math.floor((baseY - tall) * K) - 1); y <= baseY * K; y++) {
            double gy = y / K, u = (baseY - gy) / tall;
            if (u < 0 || u > 1) continue;
            double cx = 19.5 - (2.6 + wind * 7) * u * u + Math.sin(t * (1 + wind) + u * 3) * (1.3 + wind * 1.6) * Math.pow(u, 1.5);
            double w = wide * (0.6 + 0.4 * Math.min(1, u / 0.35)) * (u < 0.35 ? 1 : Math.pow((1 - u) / 0.65, 0.8)) * (1 + 0.09 * Math.sin(u * 12 - t * 2.5)) + 0.3;
            for (int x = 0; x < N; x++) {
                if (taken[y * N + x]) continue;
                double gx = x / K, v = 1 - Math.abs(gx - cx) / w;
                if (v <= 0) continue;
                int lvl = v > 0.3 + 0.28 * u ? 2 : 1;
                boolean mix = false;
                for (double[] l : licks) {
                    double ul = (baseY - gy) / (tall * l[1] * (0.85 + 0.15 * Math.sin(t * 2.3 + l[2])));
                    if (ul < 0 || ul > 1) continue;
                    double lcx = cx + l[0] * wide * (1 - ul * 0.6) + Math.sin(t * 1.6 + ul * 4 + l[2]) * 0.5;
                    double lw = wide * 0.26 * (0.5 + 0.5 * Math.min(1, ul / 0.25)) * Math.pow(1 - ul, 0.7) + 0.15;
                    double lv = 1 - Math.abs(gx - lcx) / lw;
                    if (lv > 0.6) lvl = 3;
                    else if (lv > 0.05) { if (lvl < 2) lvl = 2; mix = true; }
                }
                if (u < 0.12 && v > 0.45) lvl = 3;
                if (mix && lvl == 2 && ((x >> 1) + (y >> 1)) % 2 == 0) lvl = 3;
                boolean ex = (x & 1) == 1, ey = (y & 1) == 1;
                if (lvl == 1 && v > 0.16 && h(x >> 1, y >> 1, sf % 7 + 11) < 0.45) continue;
                if (lvl == 3) out.dot(x, y, 0.94);
                else if (!ex && !ey || lvl == 2 && ex && ey) out.dot(x, y, 0.7);
            }
        }
    }

    private void embers(int f, Dots out) {
        for (int y = R - 10; y < R - 1; y++) {
            for (int x = (int) Math.floor(N * 0.2); x < N * 0.8; x++) {
                double edge = Math.abs(x - N / 2.0) / (N * 0.3) + (R - 2 - y) * 0.11;
                if (h(x, y, 4) > 0.2 + edge * 0.65)
                    out.dot(x, y, h(x, y + f / 5, 5) > 0.93 ? 0.84 : 0.3 + h(x, y, 6) * 0.35);
            }
        }
        for (int y = (int) Math.floor(R * 0.18); y < R * 0.84; y++) {
            double cx = N / 2.0 + Math.sin(f * 0.15 + y * 0.22) * 3.5;
            for (int x = 20; x < 50; x++) if (Math.abs(x - cx) < 2.6 && h(x, y + f, 2) > 0.9) out.dot(x, y, 0.3);
        }
    }

    /** Rain and snow over the whole picture, about as thick as on the full screen. */
    private void weather(int f, Dots out) {
        double t = f * 0.12, lean = wind * 27;
        int drops = (int) Math.round(rain * 42), flakes = (int) Math.round(snow * 36);
        for (int k = 0; k < drops; k++) {
            double y = (h(k, 1, 0) * SIZE + t * (140 + h(k, 3, 0) * 60)) % SIZE;
            int col = wrap(h(k, 2, 0) * SIZE + y / SIZE * lean), row = (int) y;
            out.dot(col, row, 0.6);
            if (row > 1) out.dot(col, row - 2, 0.6);
        }
        for (int k = 0; k < flakes; k++) {
            double y = (h(k, 5, 0) * SIZE + t * (11 + h(k, 6, 0) * 9)) % SIZE;
            out.dot(wrap(h(k, 7, 0) * SIZE + Math.sin(t * 0.8 + k) * 2.8 + y / SIZE * lean * 0.6), (int) y, 0.6);
        }
    }

    private static int wrap(double x) { return (((int) Math.floor(x)) % SIZE + SIZE) % SIZE; }

    private static double clamp(double v) { return Math.max(0, Math.min(1, v)); }

    private static double h(double x, double y, double s) {
        double n = Math.sin(x * 127.1 + y * 311.7 + s * 74.7) * 43758.5453;
        return n - Math.floor(n);
    }
}
