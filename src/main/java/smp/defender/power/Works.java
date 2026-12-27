package smp.defender.power;

import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import smp.defender.power.api.PowerUser;

/** The big machines of one power station. It stays the same when something is built, only the pipes are worked out again. Stations without big machines have none. */
final class Works {
    final Steam steam = new Steam();
    Plant plant;
    Pipes pipes;
    private Grid grid;
    private double[] level = {};
    /** How far and how fast the blades of a turbine are turned. */
    private static final class Blades { float angle, speed; }
    private final Map<String, Blades> blades = new HashMap<>();

    void join(Grid grid, Plant p) { plant = p; this.grid = grid; pipes = new Pipes(grid, p); }

    int turbines() { return pipes.turbines.size(); }
    double limit() { return plant.count(Machine.Kind.BIG_TURBINE) == 0 ? 0 : Numbers.FUSE_BIG * Math.max(1, turbines()) + Numbers.FUSE_OLD * plant.count(Machine.Kind.TURBINE); }
    private double level(Machine turbine) { Integer r = pipes.turbines.get(turbine); return r == null || r >= level.length ? 0 : level[r]; }
    private boolean wet(Machine boiler) { Machine p = pipes.pump(boiler); return p != null && p.wet; }

    /** Once a second, also when nobody is near. */
    void second(double used) {
        for (Machine m : plant.all) if (m.kind == Machine.Kind.PUMP && m.loaded()) m.wet = m.pumps();
        List<Steam.Kettle> kettles = new ArrayList<>();
        for (Machine b : pipes.boilers) { b.kettle.ready = !pipes.waits.containsKey(b) && wet(b); kettles.add(b.kettle); }
        int[] in = new int[pipes.rows];
        for (int r : pipes.turbines.values()) in[r]++;
        level = steam.second(plant.store, kettles, in, used, limit());
        for (Machine m : plant.all) if (m.kind.steam()) m.on = switch (m.kind) {
            case BIG_BOILER -> m.kettle.fire;
            case BIG_TURBINE -> level(m) > 0;
            case PUMP -> m.wet && plant.store.on;
            case WALL -> plant.store.on;
            default -> false;
        };
        pipes.chimneys.forEach((b, c) -> c.on = b.kettle.fire);
        pipes.towers.forEach((t, c) -> c.on = level(t) > 0);
        for (Pipes.Belt b : pipes.belts) if (moves(b.row())) b.pic().of.on = true;
    }
    private boolean moves(int row) { for (Machine b : pipes.boilers) if (b.kettle.row == row && b.kettle.fire) return true; return false; }

    /** Only while somebody is near. */
    void sounds(int seconds) {
        for (Machine m : plant.all) {
            if (!m.on) continue;
            if (m.kind == Machine.Kind.BIG_BOILER && seconds % 4 == 1) Grid.sound(m, "p_fire", 0.6f);
            if (m.kind == Machine.Kind.BIG_TURBINE && seconds % 3 == 0) Grid.sound(m, "p_run", (float) (0.2 + 0.4 * level(m)));
        }
    }

    // ---- what people see

    /** Why this boiler does not make power, or what it does. */
    String state(Machine b) {
        Steam.Kettle k = b.kettle;
        int n = pipes.boilers.indexOf(b) + 1;
        if (n == 0) return "Only " + Numbers.BIG_BOILERS + " Big Boilers count in one power station";
        String w = pipes.waits.get(b);
        return "Boiler " + n + ": " + (!plant.store.on ? "the power station is turned off" : !k.wanted ? "its switch at the Control Wall is off" : w != null ? w : !wet(b) ? "no water. The pump has none under its pipe"
            : plant.store.fuel <= 0 ? "no coal. The Coal Yard is empty" : !k.fire ? "it waits, because coal is only the backup" : k.heat < 1 ? "it gets hot, " + k.left() + " seconds more" : k.made < 1 ? "hot. The store is full, so it only stays warm" : "makes " + Math.round(k.made) + " a second");
    }
    String state(Machine m, boolean on) {
        return switch (m.kind) {
            case BIG_BOILER -> state(m);
            case BIG_TURBINE -> !pipes.turbines.containsKey(m) ? pipes.towers.containsKey(m) ? "Steam Turbine: no steam pipe comes here. Place it within " + (int) Numbers.STEAM_PIPE + " blocks of a Big Boiler" : "Steam Turbine: it needs a Cooling Tower straight behind it, within " + (int) Numbers.COOL_PIPE + " blocks" : on ? "Steam Turbine: works at " + Math.round(100 * level(m)) + " %" : "Steam Turbine: waits for steam";
            case PUMP -> m.wet ? "Water Pump: works" : "Water Pump: no water under its pipe";
            case BIG_CHIMNEY -> pipes.chimneys.containsValue(m) ? on ? "Tall Chimney: works" : "Tall Chimney: its boiler is cold" : "Tall Chimney: it has to stand straight behind a Big Boiler, within " + (int) Numbers.SMOKE_PIPE + " blocks";
            case COOLER -> pipes.towers.containsValue(m) ? on ? "Cooling Tower: works" : "Cooling Tower: the turbine stands still" : "Cooling Tower: it has to stand straight behind a Steam Turbine, within " + (int) Numbers.COOL_PIPE + " blocks";
            default -> m.kind.item.name;
        };
    }
    List<String> problems() {
        List<String> t = new ArrayList<>();
        if (steam.blown) t.add("The fuse is out, because too much was used. Press FUSE at the Control Wall, or click the Control Desk");
        else if (steam.over >= Numbers.FLICKER) t.add("Too much power is used. More than " + Math.round(limit()) + " a second and the fuse goes out");
        t.addAll(pipes.problems);
        for (Machine b : pipes.boilers) if (!b.kettle.wanted) t.add("The switch of boiler " + (pipes.boilers.indexOf(b) + 1) + " is off");
        if (plant.count(Machine.Kind.YARD) > 0 && plant.store.fuel + plant.waiting < 1) t.add("The Coal Yard is empty");
        return t;
    }

    private static List<Float> marks(double... n) { List<Float> l = new ArrayList<>(); for (double v : n) l.add(Math.round(Math.clamp(v, 0, 1) * 10) / 10f); return l; }

    /** Everything that changes in the pictures. Only sends what is different. */
    void show(Map<String, Pic> pics) {
        for (Machine m : plant.all) {
            if (!m.kind.big) continue;
            Pic p = pics.get(m.id);
            if (p == null || !p.there()) continue;
            switch (m.kind) {
                case BIG_BOILER -> p.show("plant_boiler", marks(m.kettle.heat, m.kettle.steam), List.of(m.kettle.fire, wet(m)));
                case BIG_CHIMNEY -> p.show("plant_chimney" + (!m.on ? "" : pipes.chimneys.entrySet().stream().anyMatch(e -> e.getValue() == m && e.getKey().kettle.busy()) ? "_thick" : "_thin"));
                case COOLER -> p.show("plant_cooler" + (!m.on ? "" : pipes.towers.entrySet().stream().anyMatch(e -> e.getValue() == m && level(e.getKey()) >= 0.5) ? "_thick" : "_thin"));
                case YARD -> p.show(m.lies > 0 ? "plant_bunker" : "plant_bunker_empty");
                case PUMP -> p.show(m.on ? "plant_pump" : "plant_pump_off");
                case WALL -> {
                    int n = pipes.boilers.size();
                    double heat = 0, press = 0, use = used();
                    for (Machine b : pipes.boilers) { heat += b.kettle.heat / n; press += b.kettle.steam / n; }
                    List<Boolean> f = new ArrayList<>();
                    for (int i = 0; i < 4; i++) f.add(i < n && pipes.boilers.get(i).kettle.wanted);
                    f.add(plant.store.on); f.add(steam.blown);
                    for (int i = 0; i < 4; i++) f.add(i < n);
                    p.show("plant_wall", marks(heat, press, plant.store.made / most(), use / Math.max(1, limit()), plant.store.stored / Store.MOST), f);
                    Pic t = pics.get(m.id + " text");
                    if (t != null) t.write(screen(use));
                }
                default -> {}
            }
        }
        for (Pipes.Belt b : pipes.belts) { Pic p = pics.get(b.pic().spec); if (p != null && p.there()) p.show(b.model() + (moves(b.row()) ? "" : "_empty")); }
    }
    private double most() { return Math.max(1, turbines() * Numbers.BIG_TURBINE + plant.count(Machine.Kind.TURBINE) * Store.EACH * Numbers.BOILER); }
    private double used() { double n = 0; for (double d : plant.used.values()) n += d; return n; }

    /** Twice a second, only for those near: the blades of the turbines. */
    void spin(Map<String, Pic> pics) {
        for (Machine m : plant.all) {
            if (m.kind != Machine.Kind.BIG_TURBINE) continue;
            Pic p = pics.get(m.id + " blades");
            Blades b = blades.computeIfAbsent(m.id, k -> new Blades());
            float want = (float) level(m);
            if (want == 0 && b.speed == 0) continue;
            b.speed = want > b.speed ? Math.min(want, b.speed + 0.03f) : Math.max(want, b.speed - 0.03f);
            if (p == null || !p.there()) continue;
            // Under half a turn, or the games would take the short way back.
            b.angle = (float) ((b.angle + Math.toRadians(150) * b.speed) % (2 * Math.PI));
            p.spin(b.angle, 10);
        }
    }

    // ---- the control wall

    private static final TextColor WHITE = TextColor.color(0xFFFFFF), GOLD = TextColor.color(0xF8C43C), GREEN = TextColor.color(0x78F08C), RED = TextColor.color(0xFF6E60), GREY = TextColor.color(0xAAB0BA);
    /** How wide the letters of the game are, from the space on. */
    private static final String WIDE = "42466662444626266666666666225656766666666466666666666666666464663666665662653666666646666664247";
    static int width(String s) { int n = 0; for (char c : s.toCharArray()) n += c >= 32 && c - 32 < WIDE.length() ? WIDE.charAt(c - 32) - '0' : 6; return n; }
    static final int LINE = 100;
    /** One line that is always exactly as wide: spaces are 4 wide and bold ones 5, so everything over 11 can be filled. */
    static Component line(String left, String right, TextColor color) {
        while (left.length() > 1 && LINE - width(left) - width(right) < 12) left = left.substring(0, left.length() - 1);
        int gap = LINE - width(left) - width(right), bold = gap % 4, thin = (gap - 5 * bold) / 4;
        TextComponent.Builder t = Component.text().color(color).append(Component.text(left + " ".repeat(Math.max(0, thin))));
        if (bold > 0) t.append(Component.text(" ".repeat(bold)).decorate(TextDecoration.BOLD));
        return t.append(Component.text(right)).build();
    }
    private static String number(double n) { return n >= 9.95 || n == 0 ? "" + Math.round(n) : String.format(Locale.ROOT, "%.1f", n); }

    /** Everything is counted for one second. */
    Component screen(double use) {
        List<Component> l = new ArrayList<>();
        Store s = plant.store;
        l.add(line("POWER HOUSE", steam.blown ? "FUSE" : s.on ? "ON" : "OFF", steam.blown || !s.on ? RED : GOLD));
        l.add(line("Made", number(s.made) + " kW", GREEN));
        l.add(line("Used", number(use) + " kW", steam.over > 0 ? RED : WHITE));
        l.add(line("Stored", Math.round(100 * s.stored / Store.MOST) + " %", WHITE));
        l.add(line("Coal", "" + Math.round((s.fuel + plant.waiting) / Numbers.COAL), s.fuel + plant.waiting < 1000 ? RED : WHITE));
        if (steam.blown) l.add(line("Too much used", "press", RED));
        else {
            int wait = 0;
            for (Machine b : pipes.boilers) if (b.kettle.fire && b.kettle.heat < 1) wait = Math.max(wait, b.kettle.left());
            if (wait > 0) l.add(line("Getting hot", (wait + 4) / 5 * 5 + " s", GOLD));
        }
        // Every street box has its line, and what else uses power, like the trains. When there is no room for all of them they take turns.
        List<Component> who = new ArrayList<>();
        Map<Thing, List<Thing>> streets = grid.houses.list(plant);
        streets.forEach((t, houses) -> { double w = 0; for (Thing b : houses) w += Houses.watts(b); who.add(line("Street Box " + t.number, w >= 100000 ? "" + Math.round(w / 1000) : String.format(Locale.ROOT, "%.1f", w / 1000), GREY)); });
        others(plant).forEach((name, w) -> who.add(line(name, number(w), GREY)));
        int room = 8 - l.size(), pages = Math.max(1, (who.size() + room - 1) / Math.max(1, room));
        if (!who.isEmpty() && room > 0) {
            l.add(line("Who uses it", "kW", WHITE));
            int from = (int) (System.nanoTime() / 5_000_000_000L % pages) * room;
            l.addAll(who.subList(from, Math.min(who.size(), from + room)));
        }
        while (l.size() < 9) l.add(Component.text(" "));
        return Component.join(net.kyori.adventure.text.JoinConfiguration.newlines(), l);
    }
    /** Those who use power but do not hang on a street box, like trains, in kW. */
    static Map<String, Double> others(Plant p) {
        Map<String, Double> who = new TreeMap<>();
        for (Map.Entry<PowerUser, Double> e : p.used.entrySet()) if (!(e.getKey() instanceof Thing) && !(e.getKey() instanceof smp.defender.power.api.PowerPlace)) who.merge(shorter(e.getKey().name()), e.getValue(), Double::sum);
        return who;
    }
    private static String shorter(String s) { s = s.replace("The house of ", "House of ").replace("The train of ", "Train of "); return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1); }

    /** What somebody clicks who looks from there: 0 to 3 the switches, 4 the red button, 5 the fuse, 6 the screens. */
    static int button(Machine wall, Location eye) {
        Vector way = eye.getDirection();
        double[] from = wall.inside(eye.getX(), eye.getY(), eye.getZ()), to = wall.inside(eye.getX() + way.getX(), eye.getY() + way.getY(), eye.getZ() + way.getZ());
        // Seen from the front everything counts from the left, and the machine counts from the other side.
        double[] o = {9 - from[0], from[1], from[2]}, d = {from[0] - to[0], to[1] - from[1], to[2] - from[2]};
        int best = 6;
        double least = 12;
        for (int i = 0; i < BUTTONS.length; i++) {
            double[] k = BUTTONS[i];
            double in = 0, out = least;
            for (int n = 0; n < 3; n++) {
                double p = (k[1 + n] - o[n]) / d[n], q = (k[4 + n] - o[n]) / d[n];
                in = Math.max(in, Math.min(p, q));
                out = Math.min(out, Math.max(p, q));
            }
            if (in < out) { best = (int) k[0]; least = in; }
        }
        return best;
    }
    /** What stands on the desk is clicked, or its name in front, or its lamp in the back: the number, and the box from and to. */
    private static final double[][] BUTTONS = new double[14][];
    static {
        for (int i = 0; i < 4; i++) {
            double x = 0.55 + 0.6 * i, y = 3.72 - 0.5 * i;
            BUTTONS[i] = new double[]{i, x - 0.29, 0.9, 0.5, x + 0.29, 1.9, 1.4};
            BUTTONS[4 + i] = new double[]{i, x - 0.29, 0.1, 0.2, x + 0.29, 0.9, 0.4};
            BUTTONS[8 + i] = new double[]{i, 0.4, y - 0.25, 2.1, 2.3, y + 0.25, 2.3};
        }
        BUTTONS[12] = new double[]{4, 2.9, 0.2, 0.3, 4.3, 1.6, 1.55};
        BUTTONS[13] = new double[]{5, 4.95, 0.2, 0.3, 5.95, 1.8, 1.5};
    }

    /** For everything but the screens. @return whether something has to be saved */
    boolean press(Grid grid, Player p, Machine wall) {
        int b = button(wall, p.getEyeLocation());
        if (b == 5) { fuse(p); return true; }
        if (b == 4) {
            plant.store.on = !plant.store.on;
            Builder.tell(p, plant.store.on ? "The power station starts again" : "STOP. Everything is off. Press it again to start", plant.store.on);
            p.getWorld().playSound(wall.middle(), Sound.BLOCK_LEVER_CLICK, SoundCategory.BLOCKS, 1, plant.store.on ? 0.9f : 0.5f);
            return true;
        }
        if (b >= pipes.boilers.size()) { Builder.tell(p, "There is no boiler " + (b + 1), false); return false; }
        Steam.Kettle k = pipes.boilers.get(b).kettle;
        k.wanted = !k.wanted;
        Builder.tell(p, "Boiler " + (b + 1) + " is " + (k.wanted ? "on" + (k.heat < 1 ? ". It needs " + k.left() + " seconds to get hot" : "") : "off, it cools down now"), k.wanted);
        p.getWorld().playSound(wall.middle(), Sound.BLOCK_LEVER_CLICK, SoundCategory.BLOCKS, 0.6f, k.wanted ? 1.2f : 0.8f);
        return true;
    }
    void fuse(Player p) {
        boolean was = steam.blown;
        steam.blown = false;
        steam.over = 0;
        Builder.tell(p, was ? "The fuse is in again. The power comes back" : "The fuse is fine", true);
        if (was) p.getWorld().playSound(p.getLocation(), Sound.BLOCK_LEVER_CLICK, SoundCategory.BLOCKS, 1, 1.4f);
    }
}
