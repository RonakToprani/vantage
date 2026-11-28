package com.cinemahome.tv;

import java.util.Calendar;
import java.util.TimeZone;

/** Moon phase from the mean synodic month; good to about half a day, no network. */
public final class Astro {
    private static final double SYNODIC = 29.530588853;

    /** 0 = new, 0.5 = full, returns fraction of the cycle. */
    public static double phase(long nowMs) {
        Calendar ref = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        ref.set(2000, Calendar.JANUARY, 6, 18, 14, 0); ref.set(Calendar.MILLISECOND, 0); // a known new moon
        double days = (nowMs - ref.getTimeInMillis()) / 86400000.0;
        double f = (days % SYNODIC) / SYNODIC;
        return f < 0 ? f + 1 : f;
    }

    public static int illumination(double phase) { return (int) Math.round((1 - Math.cos(phase * 2 * Math.PI)) / 2 * 100); }

    public static String name(double p) {
        if (p < 0.03 || p > 0.97) return "New moon";
        if (p < 0.22) return "Waxing crescent";
        if (p < 0.28) return "First quarter";
        if (p < 0.47) return "Waxing gibbous";
        if (p < 0.53) return "Full moon";
        if (p < 0.72) return "Waning gibbous";
        if (p < 0.78) return "Last quarter";
        return "Waning crescent";
    }

    private Astro() { }
}
