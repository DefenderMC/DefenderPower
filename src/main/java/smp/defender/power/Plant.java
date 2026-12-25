package smp.defender.power;

import java.util.*;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.inventory.*;
import smp.defender.power.api.*;

/** A power station: a control desk and all machines near it. It is made again whenever a machine or a wire comes or goes, but the desk keeps the store. */
final class Plant implements PowerSource {
    /** How far a machine may be from its desk, and the transformer from the wire. */
    static final double NEAR = Numbers.MACHINES, CABLE = Numbers.CABLE;
    /** What hoppers and players can put in, in blocks of driving. */
    static double worth(ItemStack i) {
        if (i == null || i.isEmpty()) return 0;
        return switch (i.getType()) { case COAL, CHARCOAL -> Numbers.COAL; case BLAZE_ROD -> Numbers.BLAZE_ROD; case COAL_BLOCK -> Numbers.COAL_BLOCK; case LAVA_BUCKET -> Numbers.LAVA; default -> Tag.LOGS_THAT_BURN.isTagged(i.getType()) ? Numbers.LOG : 0; };
    }

    final Machine desk;
    final Store store;
    final List<Machine> all = new ArrayList<>();
    /** The nets that its transformers hang on. */
    final Set<PowerNet> nets = new LinkedHashSet<>();
    /** Who took how much in the last second, and in this one. */
    Map<PowerUser, Double> used = Map.of();
    private Map<PowerUser, Double> using = new LinkedHashMap<>();
    /** Wheels that stand in water, as far as anybody could see. */
    private final Map<Machine, Boolean> wet = new HashMap<>();
    /** How many houses hang on it. */
    int houses;
    /** Fuel that lies in the bunkers. */
    double waiting;

    Plant(Machine desk) { this.desk = desk; store = desk.store; }

    List<Machine> of(Machine.Kind k) { return all.stream().filter(m -> m.kind == k).toList(); }
    int count(Machine.Kind k) { int n = 0; for (Machine m : all) if (m.kind == k) n++; return n; }
    boolean isWet(Machine wheel) { return wet.getOrDefault(wheel, true); }
    /** Boilers need a chimney each. */
    int boilers() { return Math.min(count(Machine.Kind.BOILER), count(Machine.Kind.CHIMNEY)); }
    @Override public boolean live() { return store.live(); }
    @Override public double stored() { return store.stored; }
    @Override public double take(PowerUser user, double much) {
        double got = store.live() ? Math.min(store.stored, Math.max(0, much)) : 0;
        store.take(got);
        if (got > 0) using.merge(user, got, Double::sum);
        return got;
    }
    /** Of all nets together. */
    PowerNet.Reach reach() {
        double powered = 0, whole = 0;
        List<String> wrong = new ArrayList<>();
        for (PowerNet n : nets) { PowerNet.Reach r = n.reach(this); powered += r.powered(); whole += r.whole(); wrong.addAll(r.problems()); }
        return new PowerNet.Reach(powered, whole, wrong);
    }

    /** Once a second, also when nobody is near. */
    void second() {
        used = using;
        using = new LinkedHashMap<>();
        int wheels = 0;
        boolean seen = false;
        double lies = 0;
        for (Machine m : all) {
            if (m.kind == Machine.Kind.WHEEL) { if (m.loaded()) wet.put(m, Machine.water(m.world, m)); if (isWet(m)) wheels++; }
            if (m.kind == Machine.Kind.BUNKER && m.loaded() && m.block(m.barrel()).getState(false) instanceof Container c) { seen = true; lies += feed(c.getInventory()); }
        }
        if (seen || count(Machine.Kind.BUNKER) == 0) waiting = lies;
        store.second(wheels, boilers(), count(Machine.Kind.TURBINE));
        int fire = store.lit, smoke = store.lit, turn = store.turning, run = (store.lit + store.turning + Store.EACH - 1) / Store.EACH;
        for (Machine m : all) m.on = switch (m.kind) {
            case BOILER -> fire-- > 0;
            case CHIMNEY -> smoke-- > 0;
            case TURBINE -> run-- > 0;
            case WHEEL -> isWet(m) && turn-- > 0;
            case DESK -> store.on;
            default -> store.live();
        };
    }

    /** Takes fuel out while there is room for a whole piece. @return what is left in there */
    private double feed(Inventory from) {
        double left = 0;
        for (int i = 0; i < from.getSize(); i++) {
            ItemStack s = from.getItem(i);
            double each = worth(s);
            // Things that other plugins make out of coal are not fuel.
            if (each == 0 || s.hasItemMeta() && !s.getPersistentDataContainer().isEmpty()) continue;
            int take = (int) Math.min(s.getAmount(), Math.max(0, Math.floor((Store.RESERVE - store.fuel) / each)));
            if (take > 0) {
                store.fuel += take * each;
                boolean bucket = s.getType() == Material.LAVA_BUCKET;
                if (s.getAmount() == take) { s = bucket ? new ItemStack(Material.BUCKET) : null; from.setItem(i, s); }
                else { s.setAmount(s.getAmount() - take); from.setItem(i, s); }
                if (s == null || bucket) continue;
            }
            left += s.getAmount() * each;
        }
        return left;
    }

    /** Everything that keeps it from working well, for people. */
    List<String> problems(Collection<PowerNet> all) {
        List<String> t = new ArrayList<>();
        int boilers = count(Machine.Kind.BOILER), chimneys = count(Machine.Kind.CHIMNEY), wheels = count(Machine.Kind.WHEEL), turbines = count(Machine.Kind.TURBINE);
        if (boilers + wheels == 0) t.add("Nothing makes power. Place a boiler or a water wheel");
        if (boilers > chimneys) t.add("Every boiler needs its own chimney. Missing: " + (boilers - chimneys));
        if (boilers > 0 && count(Machine.Kind.BUNKER) == 0) t.add("There is no coal bunker for the fuel");
        if (boilers > 0 && count(Machine.Kind.BUNKER) > 0 && store.fuel + waiting < 1) t.add("The coal bunker is empty");
        if (turbines * Store.EACH < Math.min(boilers, chimneys) + Math.min(wheels, Store.WHEELS)) t.add("One turbine is enough for 2 boilers or 2 wheels. Place " + (turbines == 0 ? "a turbine" : "another turbine"));
        for (Machine m : of(Machine.Kind.WHEEL)) if (!isWet(m)) t.add("The water wheel at " + m.x + " " + m.y + " " + m.z + " has no water under it");
        if (wheels > Store.WHEELS) t.add("Only " + Store.WHEELS + " water wheels count");
        if (!store.on) t.add("The power station is turned off");
        if (count(Machine.Kind.TRANSFORMER) == 0) t.add("Without a transformer no power gets out");
        else if (nets.isEmpty() && houses == 0) t.add((all.stream().allMatch(PowerNet::knowsLines) ? "Nothing hangs on the transformer. Power poles bring the power to houses and to a small power house beside a railway" : "Nothing to join within " + (int) CABLE + " blocks of the transformer") + (all.isEmpty() ? "" : ". " + String.join(". ", all.stream().map(PowerNet::help).toList())));
        t.addAll(reach().problems());
        return t;
    }
}
