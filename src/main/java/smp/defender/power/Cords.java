package smp.defender.power;

import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockSupport;
import org.bukkit.entity.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.*;
import smp.defender.common.Look;

/** The cables of the houses that everybody sees: straight and black, one picture for each straight piece, and the numbers beside them. Around a corner it goes in a small bow, and a clamp holds it there when a wall is near. The clamp is the picture of the hook, everything else needs nothing from the texture pack. Never saved in the world. */
final class Cords {
    /** How thick a cable is, in blocks. */
    static final float WIDE = 0.07f;
    /** How wide the bow of a corner is, how many straight pieces it has, and how far a clamp reaches from the cable to its wall. */
    private static final double BOW = 0.3, REACH = 0.65;
    private static final int PARTS = 3;
    /** A place for a clamp: where the cable is, and on which side the wall has to be. */
    record Spot(Location at, BlockFace to) {
        Block wall() { return at.getWorld().getBlockAt(at.getBlockX() + to.getModX(), at.getBlockY() + to.getModY(), at.getBlockZ() + to.getModZ()); }
        /** From the middle of the cable to the wall. */
        double far() { double p = to.getModX() != 0 ? at.getX() : to.getModY() != 0 ? at.getY() : at.getZ(), in = p - java.lang.Math.floor(p); return to.getModX() + to.getModY() + to.getModZ() > 0 ? 1 - in : in; }
        /** Blocks that nobody sees belong to machines, and there is not always something of the machine there. */
        boolean holds() { if (!at.getWorld().isChunkLoaded(at.getBlockX() + to.getModX() >> 4, at.getBlockZ() + to.getModZ() >> 4)) return false; Block b = wall(); return !b.isEmpty() && b.getType() != Material.BARRIER && !Houses.bars(b.getType()) && b.getBlockData().isFaceSturdy(to.getOppositeFace(), BlockSupport.CENTER); }
    }
    /** One straight piece, a text when words is not null, or a clamp when it has spots. A text turns to whoever looks at it. more is how much longer the piece is, so nobody sees a gap to the next one. */
    record Piece(Location at, Vector way, Component words, float size, float more, List<Spot> spots) {
        static Piece line(Location a, Location b) { return line(a, b, WIDE); }
        static Piece line(Location a, Location b, float more) { Vector w = b.toVector().subtract(a.toVector()); return new Piece(a.clone().add(w.clone().multiply(0.5)), w, null, WIDE, more, null); }
        static Piece label(Location at, String words, float size) { return new Piece(at, null, Component.text(words, TextColor.color(0xF8C43C)), size, 0, null); }
        static Piece clamp(List<Spot> spots) { return new Piece(spots.getFirst().at, null, null, 0, 0, spots); }
    }
    private static final class Shown { final List<Piece> pieces; final Display[] now; final Spot[] held; int seconds; Shown(List<Piece> p) { pieces = p; now = new Display[p.size()]; held = new Spot[p.size()]; } }
    private final Map<String, Shown> all = new HashMap<>();

    void put(String id, List<Piece> pieces) { remove(id); if (pieces.isEmpty()) return; Shown s = new Shown(pieces); all.put(id, s); check(s); s.seconds += id.hashCode() & 7; }
    void remove(String id) { Shown s = all.remove(id); if (s != null) for (Display d : s.now) if (d != null) d.remove(); }
    void clear() { for (String id : List.copyOf(all.keySet())) remove(id); }
    int count() { int n = 0; for (Shown s : all.values()) for (int i = 0; i < s.now.length; i++) if (s.now[i] != null || s.pieces.get(i).spots == null) n++; return n; }

    /** The pieces of a cable along these points, with a bow and maybe a clamp at every corner. It stays in the blocks that the straight way goes through, because only those are kept free. */
    static List<Piece> along(Hug hug) {
        if (!hug.flat()) return along(hug.points);
        List<Piece> all = new ArrayList<>();
        List<Location> way = hug.points;
        Location from = way.getFirst();
        int end = way.size() - 1;
        for (int i = 1; i <= end; i++) {
            Location to = way.get(i), was = way.get(i - 1);
            List<Location> bow = i < end ? bow(way, i, Hug.DEEP, 1) : List.of();
            // Without a bow both pieces go on to the outside of the corner.
            all.add(Piece.line(from, bow.isEmpty() ? to : bow.getFirst()));
            for (int k = 1; k < bow.size(); k++) all.add(Piece.line(bow.get(k - 1), bow.get(k), WIDE * 0.4f));
            from = bow.isEmpty() ? to : bow.getLast();
            // A clamp on each side of an edge, or one in the middle when both are near.
            BlockFace wall = hug.walls.get(i - 1);
            double l = was.distance(to);
            boolean a = hug.edges.contains(i - 1), b = hug.edges.contains(i);
            Vector go = to.toVector().subtract(was.toVector()).multiply(1 / l);
            if (l < 0.5 || !a && !b) continue;
            if (l < 1.7) { if (i > 1 && i < end) clamp(all, was, go, l / 2, wall); else if (l > 0.95) clamp(all, was, go, a ? CLIP : l - CLIP, wall); continue; }
            if (a) clamp(all, was, go, CLIP, wall);
            if (b) clamp(all, was, go, l - CLIP, wall);
        }
        return all;
    }
    /** How far a clamp is from the edge. */
    private static final double CLIP = 0.32;
    private static void clamp(List<Piece> all, Location from, Vector go, double far, BlockFace wall) { all.add(Piece.clamp(List.of(new Spot(from.clone().add(go.clone().multiply(far)), wall)))); }
    static List<Piece> along(List<Location> way) {
        List<Piece> all = new ArrayList<>();
        Location from = way.getFirst();
        for (int i = 1; i < way.size(); i++) {
            Location to = way.get(i);
            List<Location> bow = i + 1 < way.size() ? bow(way, i, BOW, PARTS) : List.of();
            all.add(Piece.line(from, bow.isEmpty() ? to : bow.getFirst()));
            for (int k = 1; k < bow.size(); k++) all.add(Piece.line(bow.get(k - 1), bow.get(k), WIDE * 0.3f));
            from = bow.isEmpty() ? to : bow.getLast();
            if (!bow.isEmpty()) { List<Spot> spots = spots(way, i, bow); if (!spots.isEmpty()) all.add(Piece.clamp(spots)); }
        }
        return all;
    }
    /** The points of the bow at corner i, or nothing when it hardly turns or has no room. */
    private static List<Location> bow(List<Location> way, int i, double most, int parts) {
        Vector corner = way.get(i).toVector(), a = way.get(i - 1).toVector().subtract(corner), b = way.get(i + 1).toVector().subtract(corner);
        double la = a.length(), lb = b.length();
        if (la < 0.01 || lb < 0.01) return List.of();
        a.multiply(1 / la); b.multiply(1 / lb);
        double turn = java.lang.Math.PI - java.lang.Math.acos(java.lang.Math.clamp(a.dot(b), -1, 1));
        if (turn < 0.35 || turn > 2.8) return List.of();
        // A piece between two corners is shared by both bows.
        double room = java.lang.Math.min(i == 1 ? la - 0.05 : la * 0.48, i == way.size() - 2 ? lb - 0.05 : lb * 0.48), tan = java.lang.Math.tan(turn / 2);
        for (double r = java.lang.Math.min(most, room / tan); r > 0.05; r *= 0.75) {
            Vector mid = a.clone().add(b).normalize().multiply(r / java.lang.Math.cos(turn / 2)).add(corner), out = a.clone().multiply(r * tan).add(corner).subtract(mid), side = b.clone().multiply(r * tan).add(corner).subtract(mid);
            List<Location> all = new ArrayList<>();
            for (int k = 0; k <= parts; k++) { double t = (double) k / parts; all.add(mid.clone().add(out.clone().multiply(java.lang.Math.sin((1 - t) * turn) / java.lang.Math.sin(turn))).add(side.clone().multiply(java.lang.Math.sin(t * turn) / java.lang.Math.sin(turn))).toLocation(way.get(i).getWorld())); }
            if (inside(all, corner, a, b)) return all;
        }
        return List.of();
    }
    private static final Vector NO = new Vector();
    /** Only the middle of the straight cable is known to be free. Where it goes along the edge of a block its side is in that block a little, and there the bow must not go deeper. */
    private static boolean inside(List<Location> bow, Vector corner, Vector a, Vector b) {
        for (int k = 1; k < bow.size(); k++) for (double t = 0; t < 1; t += 0.125) {
            Vector p = bow.get(k - 1).toVector().multiply(1 - t).add(bow.get(k).toVector().multiply(t)), off = p.clone().subtract(corner);
            Vector pa = a.clone().multiply(java.lang.Math.max(0, off.dot(a))).add(corner), pb = b.clone().multiply(java.lang.Math.max(0, off.dot(b))).add(corner);
            for (int c = 0; c < 8; c++) { Vector e = new Vector((c & 1) - 0.5, (c >> 1 & 1) - 0.5, (c >> 2) - 0.5).multiply(WIDE); if (!same(p, pa, e, e) && !same(p, pb, e, e)) return false; Vector m = e.clone().multiply(0.35); if (!same(p, pa, m, NO) && !same(p, pb, m, NO)) return false; }
        }
        return true;
    }
    private static boolean same(Vector p, Vector q, Vector e, Vector g) { return cell(p.getX() + e.getX()) == cell(q.getX() + g.getX()) && cell(p.getY() + e.getY()) == cell(q.getY() + g.getY()) && cell(p.getZ() + e.getZ()) == cell(q.getZ() + g.getZ()); }
    private static int cell(double d) { return (int) java.lang.Math.floor(d); }
    /** Where a clamp could be at corner i, the best place first: straight behind the bow, or beside it, for example on the wall that the cable goes around. */
    private static List<Spot> spots(List<Location> way, int i, List<Location> bow) {
        Vector corner = way.get(i).toVector(), a = way.get(i - 1).toVector().subtract(corner), b = way.get(i + 1).toVector().subtract(corner);
        double la = a.length(), lb = b.length();
        a.normalize(); b.normalize();
        List<Spot> all = new ArrayList<>(), beside = new ArrayList<>();
        Location mid = bow.get(1).clone().add(bow.get(2)).multiply(0.5);
        for (BlockFace f : SIDES) {
            Vector v = f.getDirection();
            // Not where the cable comes from or goes to.
            if (v.dot(a) < 0.5 && v.dot(b) < 0.5) all.add(new Spot(mid, f));
            if (java.lang.Math.abs(v.dot(a)) < 0.01) beside.add(beside(way.get(i), a, la, bow.getFirst(), f));
            if (java.lang.Math.abs(v.dot(b)) < 0.01) beside.add(beside(way.get(i), b, lb, bow.getLast(), f));
        }
        all.sort(Comparator.comparingDouble(Spot::far));
        beside.removeIf(Objects::isNull);
        beside.sort(Comparator.comparingDouble(Spot::far));
        all.addAll(beside);
        // A hook at the end holds it already, and a clamp has no room when the cable lies on the wall.
        all.removeIf(s -> s.far() > REACH || s.far() < 0.1 || s.at.distance(way.getFirst()) < 0.4 || s.at.distance(way.getLast()) < 0.4);
        return all;
    }
    /** The first place on the straight piece along v where the whole foot of a clamp is on the wall. */
    private static Spot beside(Location corner, Vector v, double long_, Location start, BlockFace f) {
        BlockFace go = null;
        for (BlockFace k : SIDES) if (k.getDirection().dot(v) > 0.99) go = k;
        if (go == null) return null;
        double s = java.lang.Math.max(new Spot(corner, go).far() + 0.14, start.distance(corner));
        return s > long_ - 0.1 ? null : new Spot(corner.clone().add(v.clone().multiply(s)), f);
    }
    private static final List<BlockFace> SIDES = List.of(BlockFace.DOWN, BlockFace.UP, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.WEST, BlockFace.EAST);

    /** Puts back what is missing, for example after its land was away. */
    void check() { for (Shown s : all.values()) check(s); }
    private static void check(Shown s) {
        // Walls come and go, but looking every few seconds is enough.
        boolean look = s.seconds++ % 8 == 0;
        for (int i = 0; i < s.now.length; i++) {
            if (s.pieces.get(i).spots != null) { if (look || s.held[i] != null && !s.now[i].isValid()) hold(s, i); continue; }
            if (s.now[i] != null && s.now[i].isValid()) continue;
            Location l = s.pieces.get(i).at;
            if (l.getWorld().isChunkLoaded(l.getBlockX() >> 4, l.getBlockZ() >> 4) && l.getChunk().isEntitiesLoaded()) s.now[i] = make(s.pieces.get(i));
        }
    }
    /** Puts the clamp on the best wall there is, or takes it away. */
    private static void hold(Shown s, int i) {
        Spot best = null;
        for (Spot k : s.pieces.get(i).spots) if (best == null && k.holds()) best = k;
        if (best != null && best.equals(s.held[i]) && s.now[i].isValid()) return;
        if (s.now[i] != null) s.now[i].remove();
        s.now[i] = null;
        s.held[i] = null;
        if (best == null || !best.at.getWorld().isChunkLoaded(best.at.getBlockX() >> 4, best.at.getBlockZ() >> 4) || !best.at.getChunk().isEntitiesLoaded()) return;
        // The same picture as the hook, only smaller. In it the cable is 0.38 before the wall.
        Vector to = best.to.getDirection(), away = best.to.getOppositeFace().getDirection();
        float deep = (float) (best.far() / 0.38);
        Location at = best.at;
        s.held[i] = best;
        s.now[i] = at.getWorld().spawn(at, ItemDisplay.class, d -> {
            basics(d, 0.6f);
            d.setDisplayWidth(1.3f);
            d.setDisplayHeight(0.8f);
            d.setItemStack(Look.item("power_hook"));
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            Vector back = to.clone().multiply(-0.12 * deep);
            d.setTransformation(new Transformation(new Vector3f((float) back.getX(), (float) back.getY(), (float) back.getZ()), Look.turn(away), new Vector3f(CLAMP, CLAMP, deep), new Quaternionf()));
        });
    }
    private static final float CLAMP = 0.55f;
    private static Display make(Piece p) {
        if (p.words != null) return p.at.getWorld().spawn(p.at, TextDisplay.class, t -> {
            basics(t, 0.4f);
            t.text(p.words);
            t.setBillboard(Display.Billboard.CENTER);
            t.setBackgroundColor(Color.fromARGB(150, 20, 24, 30));
            t.setBrightness(new Display.Brightness(15, 15));
            t.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(p.size), new Quaternionf()));
        });
        float l = (float) p.way.length();
        // The players' games leave out what is not in view, when they know its box. The box goes up from the display, so an upright piece begins at its lower end. One that goes askew has no box.
        double x = java.lang.Math.abs(p.way.getX()), y = java.lang.Math.abs(p.way.getY()), z = java.lang.Math.abs(p.way.getZ());
        boolean up = x < 0.06 && z < 0.06 && y > 0.3 || x < 0.01 && z < 0.01, boxed = up || y < 0.3;
        float down = up ? (float) (y / 2) : 0;
        return p.at.getWorld().spawn(p.at.clone().subtract(0, down, 0), ItemDisplay.class, d -> {
            basics(d, 1);
            if (boxed) { d.setDisplayWidth((float) java.lang.Math.max(x, z) + 0.3f); d.setDisplayHeight((float) y + 0.3f); }
            d.setItemStack(new ItemStack(Material.BLACK_CONCRETE));
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            d.setTransformation(new Transformation(new Vector3f(0, down, 0), Look.turn(p.way), new Vector3f(p.size, p.size, l + p.more), new Quaternionf()));
        });
    }
    private static void basics(Display d, float range) {
        d.setPersistent(false);
        d.getPersistentDataContainer().set(Look.PART, PersistentDataType.BYTE, (byte) 1);
        d.setViewRange(range);
    }
}
