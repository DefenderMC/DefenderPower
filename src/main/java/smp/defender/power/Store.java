package smp.defender.power;

/** What a power station has stored and makes, once a second. Everything is counted in blocks of driving. Only maths, so it can be tested without a server. */
final class Store {
    static final double MOST = Numbers.STORE, BOILER = Numbers.BOILER, WHEEL = Numbers.WHEEL;
    /** So much fuel is taken out of the bunker early, so the station also works while its land is not loaded. */
    static final double RESERVE = Numbers.RESERVE;
    /** One turbine is enough for two boilers or two wheels. More than 4 wheels do nothing. */
    static final int EACH = Numbers.TURBINE, WHEELS = Numbers.WHEELS;

    double stored, fuel;
    boolean on = true;
    /** Coal only when the store is nearly empty, so the water works first. */
    boolean backup;
    /** How many wheels and boilers worked in the last second, and what they made. */
    int turning, lit;
    double made;
    private boolean low;

    /** wheels are those with water, boilers those with a chimney. */
    void second(int wheels, int boilers, int turbines) {
        turning = lit = 0;
        made = 0;
        if (stored < MOST * Numbers.BACKUP_FROM) low = true; else if (stored > MOST * Numbers.BACKUP_TO) low = false;
        if (!on) return;
        int places = turbines * EACH;
        if (stored < MOST) { turning = Math.min(Math.min(wheels, WHEELS), places); add(turning * WHEEL); }
        places -= Math.min(Math.min(wheels, WHEELS), places);
        if (backup && !low) return;
        for (int i = 0; i < Math.min(boilers, places); i++) {
            double burn = Math.min(BOILER, Math.min(fuel, MOST - stored));
            if (burn <= 0) break;
            fuel -= burn;
            add(burn);
            lit++;
        }
    }

    boolean low() { return low; }
    void add(double much) { much = Math.min(much, MOST - stored); stored += much; made += much; }
    boolean live() { return on && stored > 0; }
    void take(double much) { stored = Math.max(0, stored - much); }
}
