package smp.defender.power;

import java.util.*;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.util.Vector;
import org.joml.Vector3f;
import smp.defender.common.Look;

/**
 * Joins the big machines of one power station: which boiler gets water, coal, a chimney and a turbine, what is missing, and the pictures of the pipes and the belt.
 * They are only pictures, without solid blocks. Worked out again when something is built or taken away. The places are the ones of PORTS in pack/make_plant.py.
 */
final class Pipes {
    /** Boilers side by side that share the pipes and the belt. */
    private static final class Row {
        final List<Machine> boilers = new ArrayList<>();
        final List<Machine> turbines = new ArrayList<>();
        Machine pump, yard;
        String noPump, noYard, noTurbine;
    }
    /** The belt and what belongs to it, so it only moves while it brings coal. */
    record Belt(Pic pic, String model, int row) {}

    /** All boilers in order: row after row, and from left to right for somebody in front of them. That is their number on the switches. */
    final List<Machine> boilers = new ArrayList<>();
    final Map<Machine, Machine> chimneys = new HashMap<>();
    /** Turbines that work: which row and which tower. */
    final Map<Machine, Integer> turbines = new LinkedHashMap<>();
    final Map<Machine, Machine> towers = new HashMap<>();
    final List<Pic> pics = new ArrayList<>();
    final List<Belt> belts = new ArrayList<>();
    /** What is missing, for people, and what one boiler waits for. */
    final List<String> problems = new ArrayList<>();
    final Map<Machine, String> waits = new HashMap<>();
    private final Map<Machine, Machine> pumps = new HashMap<>();
    int rows;
    /** Some land was not loaded, so nobody knows yet whether something is in the way. */
    boolean unsure;

    private final Grid grid;
    private final List<Machine> all;

    // The way of the row that is worked on: a goes to the left for somebody in front, d to the back.
    private Machine frame;
    private double a(double x, double z) { return -frame.fz() * x + frame.fx() * z; }
    private double d(double x, double z) { return -frame.fx() * x - frame.fz() * z; }
    private double a(Location l) { return a(l.getX(), l.getZ()); }
    private double d(Location l) { return d(l.getX(), l.getZ()); }
    private Location at(double a, double d, double y) { return new Location(frame.world, -frame.fz() * a - frame.fx() * d, y, frame.fx() * a - frame.fz() * d); }

    Pipes(Grid grid, Plant plant) {
        this.grid = grid;
        all = plant.all.stream().filter(m -> m.kind.big).toList();
        List<Row> rows = rows();
        this.rows = rows.size();
        Set<Machine> taken = new HashSet<>();
        for (Machine b : boilers) chimney(b, taken);
        for (Machine t : of(Machine.Kind.BIG_TURBINE).stream().limit(Numbers.BIG_TURBINES).toList()) tower(t, taken);
        for (Machine t : of(Machine.Kind.BIG_TURBINE).stream().limit(Numbers.BIG_TURBINES).toList()) turbine(t, rows);
        for (int r = 0; r < rows.size(); r++) {
            Row row = rows.get(r);
            frame = row.boilers.getFirst();
            if (!row.turbines.isEmpty()) steam(row);
            water(row);
            belt(row, r, taken);
            tell(row);
        }
        for (Machine t : of(Machine.Kind.BIG_TURBINE)) if (!towers.containsKey(t)) problems.add("The Steam Turbine has no Cooling Tower. Place one straight behind it, within " + (int) Numbers.COOL_PIPE + " blocks");
        for (Machine p : of(Machine.Kind.PUMP)) if (!p.wet) problems.add("The Water Pump at " + p.x + " " + p.y + " " + p.z + " has no water under its pipe");
        if (boilers.isEmpty()) problems.add("There is no Big Boiler. Place one within " + (int) Numbers.BIG_NEAR + " blocks of the desk");
    }
    private List<Machine> of(Machine.Kind k) { return all.stream().filter(m -> m.kind == k).toList(); }

    // ---- which boilers stand in one row

    private List<Row> rows() {
        List<Machine> left = new ArrayList<>(of(Machine.Kind.BIG_BOILER).stream().limit(Numbers.BIG_BOILERS).toList());
        List<Row> rows = new ArrayList<>();
        while (!left.isEmpty()) {
            frame = left.getFirst();
            double front = d(frame.point(2.5, 0, 0));
            List<Machine> line = left.stream().filter(m -> m.turn == frame.turn && m.y == frame.y && Math.abs(d(m.point(2.5, 0, 0)) - front) < 0.1).sorted(Comparator.comparingDouble(m -> -a(m.point(2.5, 0, 0)))).toList();
            Row row = null;
            double was = 0;
            for (Machine m : line) {
                double x = a(m.point(2.5, 0, 0));
                // The highest a is the left end.
                if (row == null || was - x > 12) rows.add(row = new Row());
                row.boilers.add(m);
                was = x;
            }
            left.removeAll(line);
        }
        for (int r = 0; r < rows.size(); r++) for (Machine m : rows.get(r).boilers) { m.kettle.row = r; boilers.add(m); }
        return rows;
    }
    private String name(Machine b) { return "Boiler " + (boilers.indexOf(b) + 1); }

    // ---- one machine to one other

    private void chimney(Machine b, Set<Machine> taken) {
        frame = b;
        Location from = b.point(2.5, 4.2, 5);
        Machine best = null;
        double least = Numbers.SMOKE_PIPE + 0.01;
        for (Machine c : of(Machine.Kind.BIG_CHIMNEY)) {
            Location m = c.point(1.5, 4.2, 1.5);
            double gap = d(m) - 1.5 - d(from);
            if (taken.contains(c) || Math.abs(a(m) - a(from)) > 0.6 || Math.abs(m.getY() - from.getY()) > 1 || gap < -0.2 || gap > least) continue;
            best = c; least = gap;
        }
        if (best == null) return;
        Location to = at(a(from), d(best.point(1.5, 0, 1.5)) - 1.3, best.y + 4.2);
        if (blocked(from, to, name(b) + " has no way for the smoke")) return;
        taken.add(best);
        chimneys.put(b, best);
        run(b, "duct", at(a(from), d(from) - 0.1, from.getY()), to, 3, 0.85, 1);
    }

    private void tower(Machine t, Set<Machine> taken) {
        frame = t;
        Location from = t.point(6.5, 1.6, 5);
        Machine best = null;
        double least = Numbers.COOL_PIPE + 0.01, end = 0;
        for (Machine c : of(Machine.Kind.COOLER)) {
            Location m = c.point(6.5, 1.6, 6.5);
            double side = Math.abs(a(m) - a(from));
            if (taken.contains(c) || side > 4 || Math.abs(m.getY() - from.getY()) > 1) continue;
            double in = d(m) - Math.sqrt(41 - side * side), gap = in - d(from);
            if (gap < -0.5 || gap > least) continue;
            best = c; least = gap; end = in;
        }
        if (best == null) return;
        Location to = at(a(from), end, best.y + 1.6);
        if (blocked(from, to, "The Steam Turbine does not reach its Cooling Tower")) return;
        taken.add(best);
        towers.put(t, best);
        run(t, "pipe_out", from, to, 3, 0.75, 1.2);
    }

    private void turbine(Machine t, List<Row> rows) {
        Row best = null;
        double least = Numbers.STEAM_PIPE + 0.01;
        for (Row r : rows) {
            frame = r.boilers.getFirst();
            Location in = t.point(1.5, 5.1, 2.5);
            double line = d(frame.point(2.5, 0, 1.5)), high = frame.y + HEADER - in.getY();
            double far = r.boilers.stream().mapToDouble(b -> Math.abs(a(b.point(2.5, 0, 0)) - a(in))).min().orElse(99) + Math.abs(d(in) - line);
            if (far > least) continue;
            if (high < 0.5 || high > 14) { r.noTurbine = "The Steam Turbine stands too " + (high < 0.5 ? "high" : "low") + " for the steam pipe"; continue; }
            best = r; least = far;
        }
        if (best == null) return;
        // The way through the air has to be free too.
        frame = best.boilers.getFirst();
        Location in = t.point(1.5, 5.1, 2.5);
        double line = d(frame.point(2.5, 0, 1.5)), y = frame.y + HEADER;
        double near = best.boilers.stream().mapToDouble(b -> a(b.point(2.5, 0, 0))).boxed().min(Comparator.comparingDouble(k -> Math.abs(k - a(in)))).orElse(0.0);
        if (blocked(at(near, line, y), at(a(in), line, y), "The steam pipe does not reach the turbine") || blocked(at(a(in), line, y), at(a(in), d(in), y), "The steam pipe does not reach the turbine")) { best.noTurbine = problems.getLast(); return; }
        best.turbines.add(t);
        if (towers.containsKey(t)) turbines.put(t, rows.indexOf(best));
    }

    // ---- the pipes that a row shares

    /** How high the steam pipe is over the ground of the boilers. */
    private static final double HEADER = 11;

    private void steam(Row row) {
        Machine first = row.boilers.getFirst();
        double line = d(first.point(2.5, 0, 1.5)), y = first.y + HEADER;
        TreeSet<Double> ends = new TreeSet<>();
        for (Machine b : row.boilers) {
            Location up = b.point(2.5, 8.4, 1.5);
            run(b, "pipe_steam", up, at(a(up), line, y), 3, 0.55, 1);
            join(b, "steam", at(a(up), line, y), ends);
        }
        for (Machine t : row.turbines) {
            Location in = t.point(1.5, 5.1, 2.5);
            double to = d(in);
            join(t, "steam", at(a(in), line, y), ends);
            if (Math.abs(to - line) > 0.3) { run(t, "pipe_steam", at(a(in), line, y), at(a(in), to, y), 3, 0.55, 1); join(t, "steam", at(a(in), to, y), new TreeSet<>()); }
            run(t, "pipe_steam", at(a(in), Math.abs(to - line) > 0.3 ? to : line, y), at(a(in), Math.abs(to - line) > 0.3 ? to : line, in.getY()), 3, 0.55, 1);
        }
        run(first, "pipe_steam", at(ends.first(), line, y), at(ends.last(), line, y), 3, 0.55, 1);
    }

    private void water(Row row) {
        Machine first = row.boilers.getFirst();
        double line = d(first.point(2.5, 0, 0)) - 1.1, y = first.y + 0.5;
        Machine best = null;
        double least = Numbers.WATER_PIPE + 0.01;
        for (Machine p : of(Machine.Kind.PUMP)) {
            Location from = p.point(1.5, 0.5, 5);
            double near = row.boilers.stream().mapToDouble(b -> Math.abs(a(b.point(2.5, 0, 0)) - a(from))).min().orElse(99);
            double far = near + Math.abs(d(from) - line);
            if (Math.abs(from.getY() - y) > 8) { row.noPump = "The Water Pump is more than 8 blocks higher or lower than the boilers"; continue; }
            if (d(from) > line + 0.1 && near < 3) { row.noPump = "The Water Pump stands behind the boilers. The water pipe goes along their front"; continue; }
            if (far > least) { if (row.noPump == null) row.noPump = "The Water Pump is " + (int) Math.ceil(far) + " blocks away. The water pipe reaches " + (int) Numbers.WATER_PIPE; continue; }
            best = p; least = far;
        }
        if (best == null) return;
        Location from = best.point(1.5, 0.5, 5);
        double side = a(from), high = Math.max(y, from.getY());
        double near = row.boilers.stream().map(b -> a(b.point(4.4, 0, 0))).min(Comparator.comparingDouble(k -> Math.abs(k - side))).orElse(0.0);
        if (blocked(at(side, d(from), high), at(side, line, high), "The water pipe does not reach the boilers") || blocked(at(side, line, y), at(near, line, y), "The water pipe does not reach the boilers")) { row.noPump = problems.getLast(); return; }
        row.pump = best;
        TreeSet<Double> ends = new TreeSet<>();
        Machine of = best;
        if (high - from.getY() > 0.3) { join(of, "water", from, new TreeSet<>()); run(of, "pipe_water", from, at(side, d(from), high), 3, 0.35, 0.8); join(of, "water", at(side, d(from), high), new TreeSet<>()); }
        run(of, "pipe_water", at(side, d(from), high), at(side, line, high), 3, 0.35, 0.8);
        if (high - y > 0.3) { join(of, "water", at(side, line, high), new TreeSet<>()); run(of, "pipe_water", at(side, line, high), at(side, line, y), 3, 0.35, 0.8); }
        join(of, "water", at(side, line, y), ends);
        for (Machine b : row.boilers) {
            Location in = b.point(4.4, 0.5, 0);
            join(b, "water", at(a(in), line, y), ends);
            run(b, "pipe_water", at(a(in), line, y), at(a(in), d(in) + 0.1, y), 3, 0.35, 0.8);
        }
        run(first, "pipe_water", at(ends.first(), line, y), at(ends.last(), line, y), 3, 0.35, 0.8);
        pumps.put(first, best);
    }

    private void belt(Row row, int r, Set<Machine> taken) {
        Machine first = row.boilers.getFirst();
        double left = a(first.point(2.5, 0, 0)), right = a(row.boilers.getLast().point(2.5, 0, 0)), line = d(first.point(2.5, 0, 3.5));
        Machine best = null;
        double least = Numbers.BELT_MOST + 0.01;
        for (Machine c : of(Machine.Kind.YARD)) {
            if (taken.contains(c)) continue;
            Location m = c.point(3.5, 0, 3.5);
            double x = a(m), off = d(m) - line, gap = Math.max(x - left, right - x) - 6;
            String no = Math.abs(c.y - first.y) > 3 ? "Place the Coal Yard on the same height as the boilers"
                : x < left && x > right || gap < -5.5 ? "Place the Coal Yard beside the row of boilers, not in front or behind"
                : Math.abs(off) > 0.6 ? "Move the Coal Yard " + blocks(off) + (off > 0 ? " to the front" : " to the back") + ", then it is in one line with the boilers"
                : gap < Numbers.BELT_LEAST - 0.1 ? "The belt needs more room. Move the Coal Yard " + blocks(Numbers.BELT_LEAST - gap) + " away from the boilers"
                : gap > Numbers.BELT_MOST + 0.1 ? "The coal belt does not reach. Move the Coal Yard " + blocks(gap - Numbers.BELT_MOST) + " closer to the boilers" : null;
            if (no != null) { row.noYard = no; continue; }
            if (gap > least) continue;
            best = c; least = gap;
        }
        if (best == null) return;
        double x = a(best.point(3.5, 0, 3.5)), way = x > left ? -1 : 1, edge = x > left ? left : right, end = (x > left ? right : left) + way * 0.8, top = first.y + 8.75;
        // The wall of the yard is lower on its left side.
        boolean low = (a(best.point(7, 0, 3.5)) - x) * way > 1;
        double start = x + way * 1.9, knee = start + way * Math.min(8.6, Math.abs(edge - x) - 4.9), foot = best.y + (low ? 1.1 : 2.3);
        Location s = at(start, line, foot), k = at(knee, line, top), e = at(end, line, top);
        if (blocked(s, k, "The coal belt does not reach the boilers") || blocked(k, e, "The coal belt does not reach the boilers")) { row.noYard = problems.getLast(); return; }
        row.yard = best;
        taken.add(best);
        for (Location[] p : new Location[][]{{s, k}, {k, e}}) belts.addAll(run(best, "belt", p[0], p[1], 3, 1, 1.2).stream().map(q -> new Belt(q, q.spec.substring(0, q.spec.indexOf(' ')), r)).toList());
        Vector go = e.toVector().subtract(k.toVector());
        go.setY(0);
        for (Location l : new Location[]{s, e}) pics.add(new Pic(best, l, "plant_belt_end", Look.turn(go), new Vector3f(3), 2.4, 0.7, 0.5, 0.8));
        for (Machine b : row.boilers) pics.add(new Pic(b, at(a(b.point(2.5, 0, 0)), line, top), "plant_belt_drop", Look.turn(go), new Vector3f(3), 1.6, 1, 0.2, 0.8));
        for (double part : new double[]{0.38, 0.95}) {
            double high = foot + (top - foot) * part - 0.35;
            pics.add(new Pic(best, at(start + (knee - start) * part, line, high), "plant_post", Look.turn(go), new Vector3f(6, (float) (6 * (high - Math.min(best.y, first.y)) / 8), 6), 1, high - Math.min(best.y, first.y), 0.1, 0.8));
        }
    }
    private static String blocks(double n) { int k = Math.max(1, (int) Math.ceil(Math.abs(n) - 0.1)); return k + (k == 1 ? " block" : " blocks"); }

    /** What a row still needs, in the order in which people build it. */
    private void tell(Row row) {
        String who = row.boilers.size() == 1 ? name(row.boilers.getFirst()) : "Boilers " + (boilers.indexOf(row.boilers.getFirst()) + 1) + " to " + (boilers.indexOf(row.boilers.getLast()) + 1);
        for (Machine b : row.boilers) if (!chimneys.containsKey(b)) once(name(b) + " has no chimney. Place a Tall Chimney straight behind it, within " + (int) Numbers.SMOKE_PIPE + " blocks", b);
        long work = row.turbines.stream().filter(towers::containsKey).count();
        String no = work > 0 ? null : !row.turbines.isEmpty() ? "The Steam Turbine has no Cooling Tower. Place one straight behind it, within " + (int) Numbers.COOL_PIPE + " blocks"
            : row.noTurbine != null ? row.noTurbine : who + " can not send the steam away. Place a Steam Turbine within " + (int) Numbers.STEAM_PIPE + " blocks";
        String water = row.pump != null ? null : row.noPump != null ? row.noPump : who + (row.boilers.size() == 1 ? " has" : " have") + " no water. Place a Water Pump at a sea or a river, within " + (int) Numbers.WATER_PIPE + " blocks";
        String coal = row.yard != null ? null : row.noYard != null ? row.noYard : who + (row.boilers.size() == 1 ? " gets" : " get") + " no coal. Place a Coal Yard in one line with the boilers, " + (int) Numbers.BELT_LEAST + " to " + (int) Numbers.BELT_MOST + " blocks beside them";
        for (Machine b : row.boilers) { b.kettle.ready = false; for (String t : new String[]{no, water, coal}) if (t != null) once(t, b); }
        if (work > 0 && row.boilers.size() > 2 * work) problems.add("One Steam Turbine is enough for 2 Big Boilers. Place another one");
        for (Machine b : row.boilers) pumps.put(b, row.pump);
    }
    private void once(String text, Machine b) { if (!problems.contains(text)) problems.add(text); waits.putIfAbsent(b, text); }
    Machine pump(Machine boiler) { return pumps.get(boiler); }

    // ---- pictures

    private static final int[] RUNS = {8, 4, 2, 1};
    /** Pieces from here to there, the longest first, all stretched by the same bit. */
    private List<Pic> run(Machine of, String kind, Location from, Location to, float size, double thick, double range) {
        Vector way = to.toVector().subtract(from.toVector());
        double far = way.length();
        if (far < 0.15) return List.of();
        way.multiply(1 / far);
        int sum = Math.max(1, (int) Math.round(far));
        double stretch = far / sum, at = 0;
        List<Pic> made = new ArrayList<>();
        for (int g : RUNS) for (; sum >= g; sum -= g) {
            double half = g * stretch / 2, up = Math.abs(way.getY()) * half + thick;
            made.add(new Pic(of, from.clone().add(way.clone().multiply(at + half)), "plant_" + kind + "_" + g, Look.turn(way), new Vector3f(size, size, (float) (size * stretch)), 2 * (Math.max(Math.abs(way.getX()), Math.abs(way.getZ())) * half + thick), up, up, range));
            at += 2 * half;
        }
        pics.addAll(made);
        return made;
    }
    /** A corner. Never two in one place. */
    private void join(Machine of, String kind, Location l, TreeSet<Double> ends) {
        double x = a(l);
        for (double e : ends) if (Math.abs(e - x) < 0.3) return;
        ends.add(x);
        pics.add(new Pic(of, l, "plant_pipe_" + kind + "_join", Look.turn(new Vector(frame.fx(), 0, frame.fz())), new Vector3f(3), 1.4, 0.6, 0.6, 0.8));
    }

    /** Pipes go through walls and roofs, so people can build a hall around everything. More than 3 solid blocks in a row are a hill or a house. */
    private boolean blocked(Location from, Location to, String what) {
        Vector way = to.toVector().subtract(from.toVector());
        double far = way.length();
        if (far < 0.5) return false;
        way.multiply(0.5 / far);
        Location l = from.clone();
        int solid = 0;
        for (double k = 0; k < far; k += 0.5, l.add(way)) {
            if (!l.getWorld().isChunkLoaded(l.getBlockX() >> 4, l.getBlockZ() >> 4)) { unsure = true; solid = 0; continue; }
            Block b = l.getBlock();
            if (b.isPassable() || grid.at(b) != null) { solid = 0; continue; }
            if (++solid <= 6) continue;
            problems.add(what + ". Something is in the way at " + b.getX() + " " + b.getY() + " " + b.getZ());
            return true;
        }
        return false;
    }
}
