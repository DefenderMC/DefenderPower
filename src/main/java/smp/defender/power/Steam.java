package smp.defender.power;

import java.util.List;

/** The big boilers and turbines of one power station, once a second. Only maths, so it can be tested without a server. The small machines are in Store and know nothing of this. */
final class Steam {
    /** One big boiler. */
    static final class Kettle {
        /** 0 is cold, 1 is hot enough for steam. Only the heat and the switch are saved. */
        double heat, steam;
        boolean wanted = true;
        /** Has it water, coal, a chimney and a turbine with its tower? And which row it is in. */
        boolean ready;
        int row;
        /** In the last second: did it burn, and what it made. */
        boolean fire;
        double made;
        boolean busy() { return made >= Numbers.BIG_BOILER / 2; }
        /** How many seconds until it is hot. */
        int left() { return (int) Math.ceil((1 - heat) * Numbers.HEAT); }
    }

    /** The fuse is out: no power leaves the station until somebody presses it in again. */
    boolean blown;
    /** For how long too much was used, and whether the lights are dark in this second because of it. */
    int over;
    boolean flicker;

    /**
     * turbines are how many work in each row, limit is what the fuse holds, 0 without one, and used what everyone took in the last second.
     * @return how hard the turbines of each row work, 0 to 1
     */
    double[] second(Store s, List<Kettle> all, int[] turbines, double used, double limit) {
        fuse(used, limit);
        boolean run = s.on && !(s.backup && !s.low());
        double[] level = new double[turbines.length];
        for (Kettle k : all) {
            k.made = 0;
            k.fire = run && k.wanted && k.ready && s.fuel > 0;
            if (k.fire && k.heat < 1) s.fuel -= Math.min(s.fuel, Numbers.HEATING);
            k.heat = Math.clamp(k.heat + (k.fire ? 1.0 / Numbers.HEAT : -1.0 / Numbers.COOL), 0, 1);
            if (k.heat > 1 - 1e-9) k.heat = 1;
            k.steam = Math.clamp(k.steam + (k.fire && k.heat > 0.95 ? 0.1 : -0.2), 0, 1);
        }
        for (int r = 0; r < turbines.length; r++) {
            double most = turbines[r] * Numbers.BIG_TURBINE, steam = 0;
            for (Kettle k : all) if (k.row == r && k.fire) steam += k.steam;
            double make = Math.min(Math.min(steam * Numbers.BIG_BOILER, most), Math.min(s.fuel, Store.MOST - s.stored));
            if (most > 0 && steam > 0) level[r] = Math.max(0.2, make / most);
            if (make > 0) { s.fuel -= make; s.add(make); }
            for (Kettle k : all) if (k.row == r && k.fire) {
                k.made = steam > 0 ? Math.max(0, make) * k.steam / steam : 0;
                // A full store: only a small fire, so it stays hot.
                if (k.heat >= 1 && k.made < Numbers.WARM) s.fuel -= Math.min(s.fuel, Numbers.WARM - k.made);
            }
        }
        return level;
    }

    private void fuse(double used, double limit) {
        flicker = false;
        if (limit <= 0) { blown = false; over = 0; return; }
        if (blown) { over = 0; return; }
        over = used > limit ? over + 1 : Math.max(0, over - 2);
        if (over >= Numbers.FUSE) { blown = true; over = 0; } else flicker = over >= Numbers.FLICKER && over % 3 == 2;
    }
}
