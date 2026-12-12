package dev.pvparena.world;

public final class CombatCadence {
    public static final int MIN_PERCENT = -80;
    public static final int MAX_PERCENT = 200;

    private CombatCadence() {}

    static double interval(double seconds, int percent) {
        return seconds / rate(percent);
    }

    static double rate(int percent) {
        return 1 + Math.clamp(percent, MIN_PERCENT, MAX_PERCENT) / 100.0;
    }
}
