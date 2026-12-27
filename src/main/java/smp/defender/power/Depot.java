package smp.defender.power;

import java.util.*;
import smp.defender.power.api.*;

/**
 * What a train depot gives to the wire: the power of the station, or that of its batteries when the station gives nothing. It is made once for every Depot Transformer and stays, whatever is built around it.
 * It belongs to no chunk, so the trains also go on when nobody is near.
 */
final class Depot implements PowerSource, PowerUser {
    final Thing thing;
    /** The power station whose cables come here, or null. */
    Plant plant;
    /** What hangs on it with visible cables. */
    final List<Thing> racks = new ArrayList<>(), panels = new ArrayList<>();
    private boolean battery;
    /** Who took how much in the last second, and in this one. */
    Map<PowerUser, Double> used = Map.of();
    private Map<PowerUser, Double> using = new LinkedHashMap<>();

    Depot(Thing thing) { this.thing = thing; }

    double charge() { double n = 0; for (Thing r : racks) n += r.charge; return n; }
    double full() { return racks.size() * Numbers.RACK; }
    boolean mains() { return plant != null && plant.live(); }
    /** Do the trains get their power from the battery now? Back to the station only when that has a little more, so it does not go to and fro. */
    @Override public boolean battery() {
        if (!battery) battery = !mains() && charge() > 0;
        else if (mains() && (plant.stored() >= Numbers.DEPOT_BACK || charge() <= 0)) battery = false;
        return battery && charge() > 0;
    }
    @Override public boolean depot() { return true; }
    @Override public boolean live() { return thing.on && (battery() || mains()); }
    @Override public double stored() { return !live() ? 0 : battery() ? charge() : plant.stored(); }
    @Override public double take(PowerUser user, double much) {
        much = Math.max(0, much);
        if (!live()) return 0;
        double got, have = charge();
        if (battery()) { got = Math.min(have, much); for (Thing r : racks) r.charge = Math.max(0, r.charge * (1 - got / have)); }
        else got = plant.take(user, much);
        if (got > 0) using.merge(user, got, Double::sum);
        return got;
    }
    /** Why no train gets power here, for people, or null. */
    @Override public String why() {
        if (live()) return null;
        if (!thing.on) return "the wire is turned off in the Depot Control Room";
        return (plant == null ? "no cable from a power station comes to the depot" : "the power station gives no power") + (racks.isEmpty() ? ", and the depot has no battery" : ", and the battery of the depot is empty");
    }
    @Override public String name() { return "The depot battery of " + Builder.name(thing.owner); }

    /** Once a second. The battery only fills while the station has enough for everybody else. */
    void second() {
        used = using;
        using = new LinkedHashMap<>();
        double room = full() - charge();
        if (battery() || !mains() || room <= 0 || plant.stored() < Numbers.STORE * Numbers.CHARGE_FROM) return;
        double got = plant.take(this, Math.min(Numbers.CHARGE, room));
        for (Thing r : racks) r.charge = Math.min(Numbers.RACK, r.charge + got * (Numbers.RACK - r.charge) / room);
    }
    boolean loading() { return !battery() && mains() && charge() < full() - 0.5; }
    double use() { double n = 0; for (double d : used.values()) n += d; return n; }
    /** How long the battery lasts: with the trains that drive now, or for one train at 40 km/h. */
    double minutes() { return charge() / (battery() && use() > 1 ? use() : Numbers.SLOW) / 60; }
    int percent() { return full() <= 0 ? 0 : (int) Math.round(100 * charge() / full()); }
    static String time(double minutes) { return minutes <= 0 ? "0 minutes" : minutes < 1 ? "less than 1 minute" : Math.round(minutes) == 1 ? "1 minute" : Math.round(minutes) + " minutes"; }
}
