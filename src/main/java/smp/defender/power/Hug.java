package smp.defender.power;

import java.util.*;
import java.util.function.Function;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockSupport;
import org.bukkit.util.Vector;

/** How a house cable really looks: it lies on the walls, around the edges and into the corners. Only the look: what is joined, and the way that was checked when it was joined, are in Houses. */
final class Hug {
    /** From the wall to the middle of the cable. */
    static final double DEEP = 0.1;
    private static final BlockFace[] F = {BlockFace.DOWN, BlockFace.UP, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.WEST, BlockFace.EAST};
    private static final int NONE = 6, HOLE = 2;
    /** A free block that it goes through, a wall beside that, and whether there was one. */
    private record Seen(Block free, Block wall, BlockFace side, boolean solid) {}
    /** One end: the block where it lies on a wall, that wall, and the place where it is joined. */
    record End(int x, int y, int z, BlockFace wall, Location at) {
        /** Hooks and junction boxes hang on a wall. Over a house box the wall goes on. Everything else has no such place. */
        static End of(Thing t) {
            if (t.kind != Thing.Kind.HOOK && t.kind != Thing.Kind.JUNCTION && t.kind != Thing.Kind.BOX) return null;
            return new End(t.x, t.y + (t.kind == Thing.Kind.BOX ? 1 : 0), t.z, t.face.getOppositeFace(), t.clip());
        }
    }

    /** The corners of the cable. Between point i and i + 1 it lies on wall i, or on none when that is null. */
    final List<Location> points;
    final List<BlockFace> walls;
    /** Is there an edge of a block at this point, with the cable around it? */
    final Set<Integer> edges = new HashSet<>();
    private final List<Seen> seen = new ArrayList<>();
    /** A part of the land was not there, so it has to look again. */
    boolean late;
    boolean flat() { return walls != null; }
    /** Looks since it was found. After about a minute it looks for a way again: there may be a wall now that was not there. */
    private int age;

    /** The old way, for what has no walls to lie on. */
    Hug(List<Location> old) { points = old; walls = null; this.old = old; }
    private Hug(List<Location> p, List<BlockFace> w) { points = p; walls = w; }

    /** Is everything as it was when this way was found? */
    /** The old way that this was found for. */
    List<Location> old;
    boolean good(Function<Block, String> stops) {
        if (late || ++age >= 8) return false;
        for (Seen s : seen) if (loaded(s.free) && loaded(s.wall) && (stops.apply(s.free) != null || solid(s.wall, s.side) != s.solid)) return false;
        return true;
    }
    private static boolean loaded(Block b) { return b.getWorld().isChunkLoaded(b.getX() >> 4, b.getZ() >> 4); }
    /** The whole side of the block has to be there, or the cable would hang before a hole. */
    private static boolean solid(Block b, BlockFace side) { return !b.isEmpty() && b.getType() != Material.BARRIER && !Houses.bars(b.getType()) && b.getBlockData().isFaceSturdy(side, BlockSupport.FULL); }

    /** all is the cost with what is at least still to come. */
    private record Step(int state, double cost, double all) {}
    /** Looks for the shortest way over the walls. */
    private static final class Search {
        final World w; final Function<Block, String> stops; final java.util.function.Predicate<Block> used;
        final int x0, y0, z0, dx, dy, dz;
        /** 1: blocked, 2: free, 3: free, but something hangs there. And for each side: 1 no wall, 2 wall. */
        final byte[] free, wall;
        boolean late;
        Search(World w, End a, End b, Function<Block, String> stops, java.util.function.Predicate<Block> used) {
            this.w = w; this.stops = stops; this.used = used;
            x0 = Math.min(a.x, b.x) - 2; y0 = Math.min(a.y, b.y) - 2; z0 = Math.min(a.z, b.z) - 2;
            dx = Math.abs(a.x - b.x) + 5; dy = Math.abs(a.y - b.y) + 5; dz = Math.abs(a.z - b.z) + 5;
            free = new byte[dx * dy * dz]; wall = new byte[free.length * 6];
        }
        int cell(int x, int y, int z) { x -= x0; y -= y0; z -= z0; return x < 0 || y < 0 || z < 0 || x >= dx || y >= dy || z >= dz ? -1 : (x * dy + y) * dz + z; }
        int go(int c, int f) { return c < 0 ? -1 : cell(x(c) + F[f].getModX(), y(c) + F[f].getModY(), z(c) + F[f].getModZ()); }
        int x(int c) { return c / dz / dy + x0; } int y(int c) { return c / dz % dy + y0; } int z(int c) { return c % dz + z0; }
        Block block(int c) { return w.getBlockAt(x(c), y(c), z(c)); }
        int free(int c) {
            if (c < 0) return 1;
            if (free[c] == 0) {
                if (!w.isChunkLoaded(x(c) >> 4, z(c) >> 4)) { late = true; free[c] = 1; }
                else { Block b = block(c); free[c] = (byte) (stops.apply(b) != null ? 1 : used.test(b) ? 3 : 2); }
            }
            return free[c];
        }
        boolean wall(int c, int f) {
            int i = c * 6 + f;
            if (wall[i] == 0) {
                Block b = block(c).getRelative(F[f]);
                boolean there = loaded(b);
                if (!there) late = true;
                wall[i] = (byte) (there && solid(b, F[f].getOppositeFace()) ? 2 : 1);
            }
            return wall[i] == 2;
        }
    }
    private static int index(BlockFace f) { for (int i = 0; i < 6; i++) if (F[i] == f) return i; throw new IllegalArgumentException(f.name()); }

    /** A way over the walls between these two, or the old one when there is none that is short enough. used is for blocks where a torch or a lamp is: it goes there only when nothing else is near. */
    static Hug find(World w, Thing from, Thing to, List<Location> old, Function<Block, String> stops, java.util.function.Predicate<Block> used) {
        Hug no = new Hug(old);
        End a = End.of(from), b = End.of(to);
        if (a == null || b == null) return no;
        Search s = new Search(w, a, b, stops, used);
        int fa = index(a.wall), fb = index(b.wall), start = s.cell(a.x, a.y, a.z), end = s.cell(b.x, b.y, b.z);
        if (s.free(start) == 1 || s.free(end) == 1) { no.late = s.late; return no; }
        double straight = Math.abs(a.x - b.x) + Math.abs(a.y - b.y) + Math.abs(a.z - b.z), most = straight * 1.6 + 6;
        int size = s.free.length * 42;
        double[] cost = new double[size];
        Arrays.fill(cost, Double.MAX_VALUE);
        int[] back = new int[size];
        PriorityQueue<Step> q = new PriorityQueue<>(Comparator.comparingDouble(Step::all).thenComparingInt(Step::state));
        // From the top of a house box it goes up.
        int first = (start * 6 + fa) * 7 + (from.kind == Thing.Kind.BOX ? 1 : NONE), last = -1;
        cost[first] = 0; back[first] = -1; q.add(new Step(first, 0, 0));
        while (!q.isEmpty()) {
            Step k = q.poll();
            int state = k.state, dir = state % 7, f = state / 7 % 6, c = state / 42;
            if (k.cost > cost[state]) continue;
            if (k.all > most) break;
            if (c == end && f == fb) { last = state; break; }
            boolean on = s.wall(c, f);
            // At most 3 blocks without a wall behind the cable. So it never searches the whole sky.
            boolean lost = !on;
            for (int i = 0, p = state; i < HOLE && lost; i++) { p = back[p]; lost = p >= 0 && !s.wall(p / 42, p / 7 % 6); }
            for (int d = 0; d < 6; d++) {
                if (d == f || (d ^ 1) == f) continue;
                double turn = dir == d || dir == NONE ? 0 : (dir ^ 1) == d ? 9 : 0.7;
                int n = s.go(c, d), free = s.free(n);
                if (free > 1) {
                    boolean wall = s.wall(n, f);
                    // On along the same wall. A hole in it is only passed when nothing else is near.
                    if (wall || !lost) step(s, b, q, cost, back, state, (n * 6 + f) * 7 + d, k.cost + 1 + turn + (wall ? 0 : 3) + (free == 3 && n != end ? 1.5 : 0));
                    // Around the edge of the block that it lies on.
                    if (on && !wall) { int o = s.go(n, f), of = s.free(o); if (of > 1 && s.wall(o, d ^ 1)) step(s, b, q, cost, back, state, (o * 6 + (d ^ 1)) * 7 + f, k.cost + 1.5 + turn + (of == 3 && o != end ? 1.5 : 0)); }
                }
                // Into the corner, and on along the other wall.
                if (s.wall(c, d)) step(s, b, q, cost, back, state, (c * 6 + d) * 7 + (f ^ 1), k.cost + 1 + turn);
            }
        }
        if (last < 0) { no.late = s.late; return no; }
        List<Integer> way = new ArrayList<>();
        for (int i = last; i >= 0; i = back[i]) way.add(i);
        Collections.reverse(way);
        int walled = 0;
        for (int i : way) if (s.wall(i / 42, i / 7 % 6)) walled++;
        if (walled * 2 < way.size()) { no.late = s.late; return no; }
        Hug h = line(w, s, way, a, b);
        h.old = old;
        return h;
    }
    private static void step(Search s, End b, PriorityQueue<Step> q, double[] cost, int[] back, int from, int to, double much) { if (much < cost[to] - 1e-9) { cost[to] = much; back[to] = from; int c = to / 42; q.add(new Step(to, much, much + 0.75 * (Math.abs(s.x(c) - b.x) + Math.abs(s.y(c) - b.y) + Math.abs(s.z(c) - b.z)))); } }

    private static Hug line(World w, Search s, List<Integer> way, End a, End b) {
        List<Vector> p = new ArrayList<>();
        List<BlockFace> on = new ArrayList<>();
        Set<Vector> edge = Collections.newSetFromMap(new IdentityHashMap<>());
        List<Seen> seen = new ArrayList<>();
        Set<Integer> had = new HashSet<>();
        int first = way.getFirst();
        if (a.at.getBlockY() != a.y) { p.add(a.at.toVector()); on.add(a.wall); p.add(middle(s, first / 42, first / 7 % 6)); } else p.add(a.at.toVector());
        for (int i = 0; i < way.size(); i++) {
            int c = way.get(i) / 42, f = way.get(i) / 7 % 6;
            if (had.add(c * 6 + f)) seen.add(new Seen(s.block(c), s.block(c).getRelative(F[f]), F[f].getOppositeFace(), s.wall(c, f)));
            if (i == 0) continue;
            int oc = way.get(i - 1) / 42, of = way.get(i - 1) / 7 % 6;
            if (f != of) {
                // The corner between the two walls. Around an edge it is in the free block beside the first wall.
                boolean in = c == oc;
                int d = in ? f : f ^ 1;
                Vector v = middle(s, oc, of).add(F[d].getDirection().multiply(in ? 0.5 - DEEP : 0.5 + DEEP));
                if (!in) { edge.add(v); Block k = s.block(s.go(oc, d)); seen.add(new Seen(k, k.getRelative(F[of]), F[of].getOppositeFace(), false)); }
                p.add(v); on.add(F[of]);
            }
            p.add(middle(s, c, f)); on.add(F[f]);
        }
        if (b.at.getBlockY() != b.y) { p.add(b.at.toVector()); on.add(b.wall); } else p.set(p.size() - 1, b.at.toVector());
        // One piece for everything that is straight. The ends may be a little nearer or further from the wall.
        for (int i = p.size() - 2; i > 0; i--) if (on.get(i - 1) == on.get(i) && !edge.contains(p.get(i)) && beside(p.get(i - 1), p.get(i), p.get(i + 1)) < 0.06) { p.remove(i); on.remove(i); }
        Hug h = new Hug(p.stream().map(v -> v.toLocation(w)).toList(), on);
        for (int i = 0; i < p.size(); i++) if (edge.contains(p.get(i))) h.edges.add(i);
        h.seen.addAll(seen);
        return h;
    }
    private static Vector middle(Search s, int c, int f) { return new Vector(s.x(c) + 0.5, s.y(c) + 0.5, s.z(c) + 0.5).add(F[f].getDirection().multiply(0.5 - DEEP)); }
    /** How far the middle point is from the line between the other two, or a lot when it goes back. */
    private static double beside(Vector a, Vector m, Vector b) {
        Vector l = b.clone().subtract(a), k = m.clone().subtract(a);
        double n = l.lengthSquared(), t = n < 1e-9 ? 2 : k.dot(l) / n;
        return t < -0.01 || t > 1.01 ? 9 : k.subtract(l.multiply(t)).length();
    }
}
