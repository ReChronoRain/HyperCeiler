// SPDX-License-Identifier: AGPL-3.0-or-later
package org.hyperceiler.tests.launcher;

public final class EdgeSpanTest {
    // A rounded square with a soft edge. At 19/16 scale the old capped
    // detector ties at two positions on each side, overstating the change.
    private static double rounded(double factor) {
        int w = 324, h = 367;
        int[] pixels = new int[w * h];
        double half = 210.75 * factor / 2, radius = 52 * factor;
        for (int y = 0; y < h; y++) {
            double dy = Math.max(0, Math.abs(y + .5 - 150) - half + radius);
            if (dy > radius) continue;
            double extent = half - radius + Math.sqrt(radius * radius - dy * dy);
            for (int x = 0; x < w; x++) {
                double intensity = .5 + (extent - Math.abs(x - 162)) / 1.75;
                int value = (int) Math.round(160 * Math.max(0, Math.min(1, intensity)));
                pixels[y * w + x] = value * 0x010101;
            }
        }
        int[] peaks = EdgeSpan.measure(pixels, w, h, false);
        int[] result = EdgeSpan.iconWidth(pixels, w, h, peaks);
        if (result[2] != 58 || Math.abs(result[0] / 1000.0 - 210.75 * factor) > .2)
            throw new AssertionError("Bad rounded icon width at " + factor);
        return result[0] / 1000.0;
    }

    public static void main(String[] args) {
        double base = rounded(1);
        for (double factor : new double[]{13.0 / 16, 19.0 / 16})
            if (Math.abs(rounded(factor) - base * factor) > 4) throw new AssertionError("False positive");
        if (Math.abs(rounded(1.22) - base * 19 / 16) <= 4) throw new AssertionError("Wrong scale accepted");
        for (int[] peaks : new int[][]{{-1, -1}, {5, 27}, {8, 24}, {15, 16}})
            if (EdgeSpan.iconWidth(new int[32 * 32], 32, 32, peaks)[2] != 0)
                throw new AssertionError("Unexpected centroid from blank or clipped edges");
        int w = 320, h = 360;
        for (int percent : new int[]{60, 80, 100, 120, 140}) {
            int[] pixels = new int[w * h];
            int radius = percent;
            for (int y = h/2 - radius; y < h/2 + radius; ++y) {
                for (int x = w/2 - radius; x < w/2 + radius; ++x)
                    pixels[y * w + x] = Math.abs(x-w/2)<radius-16 && Math.abs(y-h/2)<radius-16
                        ? 0xffffffff : 0xff202010;
            }
            pixels[w * 140 + 5] = 0xffffffff;
            for (boolean vertical : new boolean[]{false, true}) {
                int[] result = EdgeSpan.measure(pixels, w, h, vertical);
                int center = (vertical ? h : w) / 2;
                if (Math.abs(result[0] + radius - center) > 1 || Math.abs(result[1] - result[0] - 2 * radius) > 2)
                    throw new AssertionError("Wrong edge estimate at " + percent);
            }
        }
        for (int n : new int[]{0, 31, 32, 640}) {
            int[] empty = EdgeSpan.measure(new int[n * n], n, n, false);
            if (empty[0] != -1 || empty[1] != -1) throw new AssertionError("Unexpected blank edge");
        }
        // The two 42-pixel overlaps each contain a sliver of the adjacent
        // enlarged icon. Include the first and last item with just one overlap.
        for (int left : new int[]{0, 42}) for (int right : new int[]{0, 42}) {
            int[] pixels = new int[w * h];
            for (int y = 60; y < 300; ++y) {
                for (int x = 0; x < w; ++x) {
                    if ((x >= 35 && x < 285) || (left > 0 && x < 6) || (right > 0 && x >= 314))
                        pixels[y * w + x] = 0xffffffff;
                }
            }
            int[] span = EdgeSpan.measure(pixels, w, h, false, left, right);
            if (Math.abs(span[0] - 35) > 1 || Math.abs(span[1] - 285) > 1)
                throw new AssertionError("Neighbour mistaken for icon");
        }
        System.out.println("PASS spans, rounded icon widths, wrong scale, overlapping hotseat, noise and blank controls");
    }
}
