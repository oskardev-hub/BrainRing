package com.quizbuzzer.kolyademo;

import java.util.Calendar;
import java.util.TimeZone;

/** Northern hemisphere calendar palette, shared with the offline Arena pages. */
final class SeasonPalette {
    private static final int[][] COLORS = {
        {0xff14243b, 0xff0c192c, 0xff182b41, 0xff345470, 0xff7799bc, 0xffc3dfff},
        {0xff142e2c, 0xff0c1b1c, 0xff1b3834, 0xff356059, 0xff79a89b, 0xffb6ead6},
        {0xff30301d, 0xff171a13, 0xff343521, 0xff555b35, 0xffa4ab72, 0xffeff3b2},
        {0xff34232c, 0xff21151c, 0xff3b2830, 0xff613e42, 0xffb28788, 0xffffd1bd}
    };
    private static final int[] MONTHS = {11, 2, 5, 8};
    private static final long DAY_MS = 86400000L;
    private static final double HALF_WINDOW = 14;

    final int top, bottom, surface, raised, line, accent;
    final float winter, autumn;

    private SeasonPalette(int from, int to, double fraction) {
        top = blend(from, to, 0, fraction);
        bottom = blend(from, to, 1, fraction);
        surface = blend(from, to, 2, fraction);
        raised = blend(from, to, 3, fraction);
        line = blend(from, to, 4, fraction);
        accent = blend(from, to, 5, fraction);
        winter = weight(0, from, to, fraction);
        autumn = weight(3, from, to, fraction);
    }

    static SeasonPalette current() {
        return at(Calendar.getInstance());
    }

    static SeasonPalette at(Calendar local) {
        Calendar date = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        date.clear();
        int year = local.get(Calendar.YEAR), month = local.get(Calendar.MONTH);
        date.set(year, month, local.get(Calendar.DAY_OF_MONTH));
        double day = date.getTimeInMillis() / DAY_MS
                + (local.get(Calendar.HOUR_OF_DAY) * 60 + local.get(Calendar.MINUTE)) / 1440.0;
        for (int shift = -1; shift <= 1; shift++) {
            for (int next = 0; next < MONTHS.length; next++) {
                date.set(year + shift, MONTHS[next], 1);
                double delta = day - date.getTimeInMillis() / DAY_MS;
                if (Math.abs(delta) <= HALF_WINDOW) {
                    double t = (delta + HALF_WINDOW) / (2 * HALF_WINDOW);
                    return new SeasonPalette((next + 3) % 4, next, t * t * (3 - 2 * t));
                }
            }
        }
        int season = month < 2 || month == 11 ? 0 : month < 5 ? 1 : month < 8 ? 2 : 3;
        return new SeasonPalette(season, season, 0);
    }

    private static float weight(int season, int from, int to, double fraction) {
        return (float)((from == season ? 1 - fraction : 0) + (to == season ? fraction : 0));
    }

    private static int blend(int from, int to, int channel, double fraction) {
        int a = COLORS[from][channel], b = COLORS[to][channel], color = 0xff000000;
        for (int shift = 0; shift <= 16; shift += 8) {
            int x = (a >> shift) & 255, y = (b >> shift) & 255;
            color |= (int)Math.round(x + (y - x) * fraction) << shift;
        }
        return color;
    }
}
