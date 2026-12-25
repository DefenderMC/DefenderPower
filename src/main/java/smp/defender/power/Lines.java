package smp.defender.power;

import java.util.*;

/** The rules for cables and houses that need no game: what hangs together, and when a house has power. */
final class Lines {
    /** A cable between two poles, or a pole and a big transformer. */
    record Cable(String a, String b) {
        Cable { if (a.compareTo(b) > 0) { String c = a; a = b; b = c; } }
        boolean at(String id) { return a.equals(id) || b.equals(id); }
    }

    /** Everything that hangs together gets the same name. */
    static Map<String, String> groups(Collection<String> all, Collection<Cable> cables) {
        Map<String, List<String>> next = new HashMap<>();
        for (Cable c : cables) { next.computeIfAbsent(c.a, k -> new ArrayList<>()).add(c.b); next.computeIfAbsent(c.b, k -> new ArrayList<>()).add(c.a); }
        Map<String, String> group = new HashMap<>();
        Deque<String> todo = new ArrayDeque<>();
        for (String first : all) {
            if (group.putIfAbsent(first, first) != null) continue;
            todo.add(first);
            while (!todo.isEmpty()) for (String n : next.getOrDefault(todo.poll(), List.of())) if (group.putIfAbsent(n, first) == null) todo.add(n);
        }
        return group;
    }

    /** May a house take power? A train on the same power station goes first. was is whether the house has power now, so lamps do not flicker. */
    static boolean enough(boolean was, double stored, boolean train) {
        double from = Numbers.STORE * (train ? Numbers.HOUSE_STOP : 0), back = Numbers.STORE * (train ? Numbers.HOUSE_BACK : 0.01);
        return was ? stored > from : stored >= back;
    }

    /** How a cable hangs, at t from 0 to 1. It is 0 at the ends and negative between them. */
    static double hang(double length, double t) { return -4 * sag(length) * t * (1 - t); }
    static double sag(double length) { return Math.clamp(1.1 * Math.pow(length / 24, 1.5), 0.4, 1.1); }

    /** The thick cables between towers hang more. */
    static double heavy(double length) { return Math.clamp(5.5 * Math.pow(length / 80, 2), 0.5, 5.5); }

    /** The turn of a pole, so that its arm stands across its cables. The ways are x and z. */
    static double turn(List<double[]> ways) {
        if (ways.size() == 2) {
            // In a corner the arm stands in the middle between both cables.
            double[] a = ways.get(0), b = ways.get(1);
            double la = Math.max(1e-6, Math.hypot(a[0], a[1])), lb = Math.max(1e-6, Math.hypot(b[0], b[1])), dx = a[0] / la - b[0] / lb, dz = a[1] / la - b[1] / lb;
            if (Math.hypot(dx, dz) > 1e-3) return Math.atan2(dx, dz);
        }
        double x = 0, z = 0;
        for (double[] w : ways) { double a = 2 * Math.atan2(w[0], w[1]); x += Math.sin(a); z += Math.cos(a); }
        return ways.isEmpty() || Math.hypot(x, z) < 1e-6 ? ways.isEmpty() ? 0 : Math.atan2(ways.getFirst()[0], ways.getFirst()[1]) : Math.atan2(x, z) / 2;
    }

    private Lines() {}
}
