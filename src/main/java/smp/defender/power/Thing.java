package smp.defender.power;

import java.util.*;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Light;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.util.*;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import smp.defender.common.Look;
import smp.defender.power.api.PowerUser;

/** A pole, a house box, a lamp or a light switch. The places in the models are in pack/make_house.py. */
final class Thing implements PowerUser {
    enum Kind {
        POLE(Items.POLE), BOX(Items.BOX), LAMP(Items.LAMP), SWITCH(Items.SWITCH), RAIL(Items.RAIL), TOWER(Items.TOWER), STATION(Items.STATION), HOOK(Items.HOOK), JUNCTION(Items.JUNCTION), STREET(Items.STREET),
        DEPOT(Items.DEPOT), RACK(Items.RACK), PANEL(Items.PANEL), BEACON(Items.BEACON);
        final Items item;
        Kind(Items item) { this.item = item; }
        /** Solid blocks, not something on a wall. */
        boolean stands() { return this == POLE || this == RAIL || this == STREET || this == DEPOT || soft() && !fresh() || big(); }
        /** Cables hang on it. */
        boolean node() { return stands() || this == HOOK || this == JUNCTION; }
        /** Only since 2.1. These are in cables.yml, because an older version cannot read them. */
        boolean fresh() { return this == HOOK || this == JUNCTION || this == STREET; }
        /** The train depot, only since 3.2. These are in depots.yml. */
        boolean depot() { return ordinal() >= DEPOT.ordinal(); }
        /** Only cables with hooks end here, and none from a pole or a tower. */
        boolean soft() { return fresh() || this == RACK || this == PANEL; }
        /** Cables with hooks end here. The Depot Transformer also has places for those of poles and towers. */
        boolean low() { return soft() || this == DEPOT; }
        /** Only since 1.2. These are in towers.yml, because an older version cannot read them. */
        boolean big() { return this == TOWER || this == STATION; }
        static Kind of(Items i) { if (Style.of(i) != null) return LAMP; for (Kind k : values()) if (k.item == i) return k; return null; }
    }
    /** The modern lamps, since 3.2.5. In the file they are a LAMP with one more word, so an older version still reads them, as Ceiling Lamps. */
    enum Style {
        RING(Items.RING), LINE(Items.LINE), PENDANT(Items.PENDANT), PANEL(Items.PANEL_LAMP);
        final Items item;
        Style(Items item) { this.item = item; }
        static Style of(Items i) { for (Style s : values()) if (s.item == i) return s; return null; }
        /** A word that nobody knows is an ordinary lamp, so one wrong word never stops the whole file. */
        static Style of(String s) { for (Style k : values()) if (k.name().equals(s)) return k; return null; }
    }
    /** How many blocks of a pole are solid, and where its cables hang. */
    static final int HIGH = 8;
    static final double HOOK = 8.5;
    /** Players walk and build through these, and pistons, water and explosions leave them alone. */
    private static BlockData dark, bright;
    static BlockData light(boolean on) {
        if (dark == null) { dark = Material.LIGHT.createBlockData(d -> ((Light) d).setLevel(0)); bright = Material.LIGHT.createBlockData(d -> ((Light) d).setLevel(15)); }
        return on ? bright : dark;
    }

    final String id;
    final Kind kind;
    final World world;
    final int x, y, z;
    /** Where it looks: away from the wall, or down from the ceiling. A pole has UP, and for a small power house it is where its door is. */
    final BlockFace face;
    final UUID owner;
    /** For lamps: how it looks, or null for the ordinary one. alongZ is for the long one. */
    final Style style;
    final boolean alongZ;
    /** Not paid for, so it gives nothing back. */
    final boolean free;
    /** The main switch of a box, or how a light switch stands. */
    boolean on = true;
    /** A box whose power station has too much to do: its lamps are dark for a second. Lifts and trains do not feel it. */
    boolean dim;
    /** For poles: who hung a small transformer on it, or null. */
    UUID small;
    boolean smallFree;
    /** For street boxes: the number that people see, 1 for the first one on the server. */
    int number;
    /** For boxes: what they used today and since they were built, in units of power, and which day that was. In cables.yml. */
    double today, total;
    String day = "";
    /** For boxes: what lifts and other things on it use in a second, and what they took in this one. */
    double guests, taking;
    /** For boxes where the cable comes from: a hook, a junction box or a street box. For lamps the switch that the player picked. Can be null. */
    String link;
    /** For battery racks: what is in it. */
    double charge;

    /** For small power houses: the names of the tracks that it gives power to, so a new line beside it does not take its cable away. */
    final Set<String> tracks = new LinkedHashSet<>();
    /** All blocks that it fills. */
    final List<Machine.Pos> cells = new ArrayList<>();

    private final Set<Long> chunks = new HashSet<>();
    /** For towers: how far its feet go down, and whether it stands in water. */
    int deep;
    boolean sea;

    // Worked out by Houses and Grid.
    /** For small power houses: the wire pole where its cable goes, or null. */
    Location wire;
    /** For lamps and switches. */
    Thing box;
    /** For lamps: the switch at the other end of its wire, or null when it is always on. The name of it is in link. */
    Thing listens;
    /** What stands in link when a lamp has no wire. An older version finds no switch with this name. A lamp with nothing there at all is from before 3.2.6. */
    static final String NONE = "none";
    /** For boxes. A switch has its own lamps in the first list, also those of another box. */
    final List<Thing> lamps = new ArrayList<>(), switches = new ArrayList<>();
    boolean power;
    /** Why there is no power, for people. */
    String why;
    /** For lamps: what the block in the world shows. For boxes and lamps it is written down, so nothing changes after a restart. */
    boolean lit;
    /** For lamps: one of the first that its house can take. */
    boolean supplied;
    /** For small power houses: a train depot gives power to that line now, so this one rests. */
    boolean idle;
    /** For red lamps: the depot that it shows. */
    Depot dock;
    /** For poles: how far it is turned. */
    double turn;
    int flipped = -100;

    Thing(String id, Kind kind, World world, int x, int y, int z, BlockFace face, UUID owner, boolean free) { this(id, kind, world, x, y, z, face, owner, free, null, false); }
    Thing(String id, Kind kind, World world, int x, int y, int z, BlockFace face, UUID owner, boolean free, Style style, boolean alongZ) { this.style = kind == Kind.LAMP ? style : null; this.alongZ = this.style == Style.LINE && alongZ; this.id = id; this.kind = kind; this.world = world; this.x = x; this.y = y; this.z = z; this.face = face; this.owner = owner; this.free = free;
        // The brick house is 3 wide and high, and the transformer with its fence beside it 2 wide and high.
        if (kind == Kind.RAIL) { for (int k = 0; k < 3; k++) for (int side = -2; side <= (k < 2 ? 2 : 0); side++) for (int back = 0; back < 3; back++) cells.add(new Machine.Pos(x - face.getModZ() * side - face.getModX() * back, y + k, z + face.getModX() * side - face.getModZ() * back)); }
        else if (kind == Kind.TOWER) {
            // Four legs that come together, then the mast.
            for (int k = 0; k < 23; k++) for (int a : new int[]{-1, 1}) for (int b : new int[]{-1, 1}) { int r = k < 9 ? 2 : k < 13 ? 1 : 0; Machine.Pos c = new Machine.Pos(x + a * r, y + k, z + b * r); if (!cells.contains(c)) cells.add(c); }
        } else if (kind == Kind.STATION) {
            Set<Machine.Pos> all = new LinkedHashSet<>();
            for (int k = 0; k < 2; k++) for (int side = -6; side <= 6; side++) for (int back = 0; back < 10; back++) if (Math.abs(side) == 6 || back == 0 || back == 9) all.add(cell(side, k, back));
            for (int k = 0; k < 3; k++) for (int side = 2; side <= 4; side++) for (int back = 3; back <= 5; back++) { all.add(cell(side, k, back)); all.add(cell(-side, k, back)); }
            for (int k = 0; k < 8; k++) for (int side : new int[]{-5, 5}) { all.add(cell(side, k, 8)); if (k < 6) all.add(cell(side, k, 1)); }
            cells.addAll(all);
        } else if (kind == Kind.STREET) { for (int k = 0; k < 2; k++) for (int side = 0; side < 2; side++) cells.add(cell(side, k, 0)); }
        else if (kind == Kind.DEPOT) {
            Set<Machine.Pos> all = new LinkedHashSet<>();
            // The fence, the body, the post for the wire and the two at the back for the towers.
            for (int k = 0; k < 2; k++) for (int side = -4; side <= 4; side++) for (int back = 0; back < 6; back++) if (Math.abs(side) == 4 || back == 0 || back == 5) all.add(cell(side, k, back));
            for (int k = 0; k < 4; k++) for (int side = -2; side <= 2; side++) for (int back = 2; back < 5; back++) all.add(cell(side, k, back));
            for (int k = 0; k < 6; k++) { if (k < 5) all.add(cell(-3, k, 0)); all.add(cell(-4, k, 5)); all.add(cell(4, k, 5)); }
            cells.addAll(all);
        }
        else if (kind == Kind.RACK) { for (int k = 0; k < 5; k++) for (int side = -2; side <= 2; side++) for (int back = 0; back < 2; back++) cells.add(cell(side, k, back)); }
        // A desk in front, and the screens behind it.
        else if (kind == Kind.PANEL) { for (int k = 0; k < 5; k++) for (int side = -4; side <= 4; side++) for (int back = 0; back < 3; back++) if (k == 0 || back == 2) cells.add(cell(side, k, back)); }
        // The middle one is first. That is the one with the light.
        else if (this.style == Style.RING || this.style == Style.LINE) {
            cells.add(new Machine.Pos(x, y, z));
            for (int a = -1; a < 2; a++) for (int b = -1; b < 2; b++) if ((a != 0 || b != 0) && (this.style == Style.RING || (this.alongZ ? a : b) == 0)) cells.add(new Machine.Pos(x + a, y, z + b));
        }
        else for (int k = 0; k < (kind == Kind.POLE ? HIGH : 1); k++) cells.add(new Machine.Pos(x, y + k, z));
        for (Machine.Pos p : cells) chunks.add((long) (p.x() >> 4) << 32 | (p.z() >> 4) & 0xffffffffL);
    }
    Machine.Pos cell(int side, int up, int back) { return new Machine.Pos(x - face.getModZ() * side - face.getModX() * back, y + up, z + face.getModX() * side - face.getModZ() * back); }

    static Thing read(String id, ConfigurationSection c) {
        World w = Bukkit.getWorld(c.getString("world", ""));
        if (w == null) return null;
        Thing t = new Thing(id, Kind.valueOf(c.getString("kind")), w, c.getInt("x"), c.getInt("y"), c.getInt("z"), BlockFace.valueOf(c.getString("face")), UUID.fromString(c.getString("owner")), c.getBoolean("free"), Style.of(c.getString("style")), "Z".equals(c.getString("along")));
        t.on = c.getBoolean("on", true); t.lit = c.getBoolean("lit"); t.power = c.getBoolean("power"); t.link = c.getString("link"); t.smallFree = c.getBoolean("small-free"); t.number = c.getInt("number"); t.charge = Math.clamp(c.getDouble("charge"), 0, Numbers.RACK);
        t.tracks.addAll(c.getStringList("tracks"));
        t.deep = Math.clamp(c.getInt("deep"), 0, Numbers.DEEP); t.sea = c.getBoolean("sea");
        if (c.isString("small")) t.small = UUID.fromString(c.getString("small"));
        return t;
    }
    /** For the file. */
    Map<String, Object> values() {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("kind", kind.name()); c.put("world", world.getName()); c.put("x", x); c.put("y", y); c.put("z", z); c.put("face", face.name()); c.put("owner", owner.toString());
        if (free) c.put("free", true);
        if (style != null) c.put("style", style.name());
        if (style == Style.LINE) c.put("along", alongZ ? "Z" : "X");
        if (!on) c.put("on", false);
        if (lit) c.put("lit", true);
        if (power) c.put("power", true);
        if (link != null) c.put("link", link);
        if (number > 0) c.put("number", number);
        if (charge > 0) c.put("charge", Math.round(charge));
        if (deep > 0) c.put("deep", deep);
        if (sea) c.put("sea", true);
        if (!tracks.isEmpty()) c.put("tracks", List.copyOf(tracks));
        if (small != null) { c.put("small", small.toString()); c.put("small-free", smallFree); }
        return c;
    }

    @Override public String name() { return "The house of " + Builder.name(owner); }

    /** What a player gets back for it. */
    Items item() { return style == null ? kind.item : style.item; }
    /** Is this the block where it hangs? The wide lamps also keep the ones beside it free. */
    boolean main(Block b) { return kind != Kind.LAMP || b.getX() == x && b.getZ() == z; }
    Block block(int up) { return world.getBlockAt(x, y + up, z); }
    Set<Long> chunks() { return chunks; }
    boolean loaded() { for (long c : chunks) if (!world.isChunkLoaded((int) (c >> 32), (int) c)) return false; return true; }
    /** What it hangs on, or null for what stands on the ground. */
    Machine.Pos holder() { return kind.stands() ? null : new Machine.Pos(x - face.getModX(), y - face.getModY(), z - face.getModZ()); }
    Location foot() { return new Location(world, x + 0.5, y, z + 0.5); }
    /** A place in a small power house or a substation: to the side, up and to the back from the middle of its front row. */
    private Location point(double side, double up, double back) { return new Location(world, x + 0.5 - face.getModZ() * side - face.getModX() * back, y + up, z + 0.5 + face.getModX() * side - face.getModZ() * back); }
    /** The middle of the block of a hook or a junction box, and so far to the wall that it hangs on. */
    private Location on(double back) { return new Location(world, x + 0.5 - face.getModX() * back, y + 0.5 - face.getModY() * back, z + 0.5 - face.getModZ() * back); }
    Location hook() { return kind == Kind.HOOK ? on(0.12) : kind == Kind.JUNCTION ? on(0.35) : kind == Kind.STREET ? point(0.5, 0.9, 0) : kind == Kind.RAIL ? point(-1, 5.35, 1) : kind == Kind.STATION ? point(0, 4.5, 1.4) : kind == Kind.TOWER ? high() : kind == Kind.DEPOT ? point(0, 6.95, 4.9) : kind == Kind.RACK ? point(0, 4.6, -0.4) : kind == Kind.PANEL ? point(0, 4.97, 1.55) : new Location(world, x + 0.5, y + HOOK, z + 0.5); }
    /** Where people see the cable end. A hook is flat and holds it right at the wall. hook() is a little further away: the ways in the files were checked from there. */
    Location clip() { return kind == Kind.HOOK ? on(0.5 - Hug.DEEP) : kind == Kind.BOX ? inlet() : kind == Kind.DEPOT ? outlet() : hook(); }
    /** In the picture of the hook the cable is 0.38 before the wall. So much flatter it is shown. */
    static final float FLAT = (float) (Hug.DEEP / 0.38);
    /** Where the thick cables end, for working out what they hit. */
    Location high() { return kind == Kind.STATION ? point(0, 6.5, 7.8) : kind == Kind.DEPOT ? point(0, 6.95, 4.9) : new Location(world, x + 0.5, y + 15.8, z + 0.5); }
    /** Where each of the four thick cables ends, from one side to the other: low, high, high, low. */
    List<Location> ends() {
        List<Location> l = new ArrayList<>();
        if (kind == Kind.DEPOT) { for (int i = 0; i < 4; i++) l.add(point(2 * i - 3, 6.95, 4.9)); return l; }
        for (int i = 0; i < 4; i++) {
            double side = i < 2 ? -1 : 1, w = i == 0 || i == 3 ? 4.85 : 3.65;
            l.add(kind == Kind.STATION ? point(i == 0 ? -2 : i == 3 ? 2 : 0, 6.5, 7.8) : new Location(world, x + 0.5 + Math.cos(turn) * side * w, y + (w > 4 ? 15.8 : 19.4), z + 0.5 - Math.sin(turn) * side * w));
        }
        return l;
    }
    /** Where its cable to the wire begins. */
    Location out() { return kind == Kind.DEPOT ? point(-3, 5.5, 0) : point(1.5, 2.6, 1.05); }
    /** Where the cables with hooks leave the Depot Transformer: in the middle of its front. */
    Location outlet() { return point(0, 1.5, -0.45); }
    /** The blocks that stand on the ground, for what has to be flat. */
    List<Machine.Pos> ground() {
        if (kind != Kind.DEPOT) return cells.stream().filter(c -> c.y() == y).toList();
        List<Machine.Pos> l = new ArrayList<>();
        for (int side = -4; side <= 4; side++) for (int back = 0; back < 6; back++) l.add(cell(side, 0, back));
        return l;
    }
    /** Where the cable comes into a house box. It is still in the block of the box, so nothing over it is in the way. */
    Location inlet() { return new Location(world, x + 0.5 - face.getModX() * 0.38, y + 0.97, z + 0.5 - face.getModZ() * 0.38); }

    /** Where cable 1 to 4 leaves a street box: under it, or on one of its sides. */
    enum Out { UNDER, LEFT, RIGHT, BACK }
    Location out(int place, Out out) {
        double n = -0.6 + 0.4 * (place - 1);
        return switch (out) { case UNDER -> point(0.5 + n, 0, 0); case BACK -> point(0.5 + n, 0.7, 0.42); case LEFT -> point(-0.48, 0.25 + 0.35 * (place - 1), 0); case RIGHT -> point(1.48, 0.25 + 0.35 * (place - 1), 0); };
    }
    /** Is this street box right beside that pole? At most one block is between them. */
    boolean beside(Thing pole) {
        int near = 99;
        for (Machine.Pos c : cells) near = Math.min(near, Math.max(Math.abs(c.x() - pole.x), Math.abs(c.z() - pole.z)));
        return world.equals(pole.world) && near <= Numbers.BESIDE && Math.abs(y - pole.y) <= 2;
    }
    /** The cable from the arm of a pole down on its outside and over to this street box. The first two only join both cables of the line. */
    List<Location[]> down(Thing pole) {
        double bx = point(0.5, 0, 0).getX(), bz = point(0.5, 0, 0).getZ(), dx = bx - pole.x - 0.5, dz = bz - pole.z - 0.5, l = Math.max(0.1, Math.hypot(dx, dz)), px = pole.x + 0.5 + dx / l * 0.28, pz = pole.z + 0.5 + dz / l * 0.28;
        Location high = new Location(world, px, pole.y + 7.4, pz), low = new Location(world, px, Math.max(y + 2.5, pole.y + 0.8), pz);
        // Onto the roof, a little inside its edge.
        double w = face.getModX() == 0 ? 0.8 : 0.25, d = face.getModX() == 0 ? 0.25 : 0.8;
        Location roof = new Location(world, Math.clamp(px, bx - w, bx + w), y + 1.88, Math.clamp(pz, bz - d, bz + d));
        List<Location[]> all = new ArrayList<>();
        for (int k : new int[]{-1, 1}) all.add(new Location[]{new Location(world, pole.x + 0.5 + Math.cos(pole.turn) * 0.75 * k, pole.y + 8.45, pole.z + 0.5 - Math.sin(pole.turn) * 0.75 * k), high});
        all.add(new Location[]{high, low});
        all.add(new Location[]{low, roof});
        return all;
    }

    /** Only fills in air, and only takes away what is ours. */
    void build() { for (Machine.Pos c : cells) { Block b = world.getBlockAt(c.x(), c.y(), c.z()); if (b.isEmpty() || !kind.stands() && b.getType() == Material.LIGHT) { if (!main(b) && b.getType() == Material.LIGHT) continue; b.setBlockData(kind.stands() ? Material.BARRIER.createBlockData() : light(kind == Kind.LAMP && lit && main(b)), false); } } }
    /** Grass and flowers go, as under every block that somebody places. */
    void mow() {
        List<Machine.Pos> all = new ArrayList<>(cells);
        if (kind == Kind.STATION) for (int side = -6; side <= 6; side++) for (int back = 0; back < 10; back++) for (int k = 0; k < 2; k++) all.add(cell(side, k, back));
        if (kind == Kind.DEPOT) for (Machine.Pos c : ground()) for (int k = 0; k < 2; k++) all.add(new Machine.Pos(c.x(), c.y() + k, c.z()));
        for (Machine.Pos c : all) { Block b = world.getBlockAt(c.x(), c.y(), c.z()); if (!b.isEmpty() && !b.isLiquid() && b.isReplaceable()) b.setType(Material.AIR, false); }
    }
    void clear() { clear(b -> true); }
    void clear(java.util.function.Predicate<Block> also) { for (Machine.Pos c : cells) { Block b = world.getBlockAt(c.x(), c.y(), c.z()); if (also.test(b) && b.getType() == (kind.stands() ? Material.BARRIER : Material.LIGHT)) b.setType(Material.AIR, false); } }

    /** Does somebody who looks from there along that way see it? People look through the middle of a ring. */
    boolean hit(Vector from, Vector way) {
        RayTraceResult in = shape().rayTrace(from, way, 6);
        if (in == null || style != Style.RING) return in != null;
        for (double d = 0; d < 2.2; d += 0.05) {
            Vector p = in.getHitPosition().clone().add(way.clone().normalize().multiply(d));
            double r = Math.hypot(p.getX() - x - 0.5, p.getZ() - z - 0.5);
            if (p.getY() < y - 0.01 || p.getY() > y + 0.23 || r > 1.45) return false;
            if (r > 0.8 && r < 1.08) return true;
        }
        return false;
    }
    /** The box that people click. */
    BoundingBox shape() {
        if (kind == Kind.HOOK || kind == Kind.JUNCTION) {
            // Flat on what it hangs on, in all directions.
            double w = kind == Kind.HOOK ? 0.22 : 0.4, deep = kind == Kind.HOOK ? 0.5 : 0.32;
            Vector m = new Vector(x + 0.5 - face.getModX() * (0.5 - deep / 2), y + 0.5 - face.getModY() * (0.5 - deep / 2), z + 0.5 - face.getModZ() * (0.5 - deep / 2));
            Vector h = new Vector(face.getModX() != 0 ? deep / 2 : w, face.getModY() != 0 ? deep / 2 : w, face.getModZ() != 0 ? deep / 2 : w);
            return BoundingBox.of(m.clone().subtract(h), m.clone().add(h));
        }
        if (style != null) {
            double a = switch (style) { case RING -> 1.01; case LINE -> alongZ ? 0.12 : 1.5; case PENDANT -> 0.2; case PANEL -> 0.5; }, b = style == Style.LINE ? alongZ ? 1.5 : 0.12 : a;
            return new BoundingBox(x + 0.5 - a, y + (style == Style.LINE ? 0.8 : style == Style.PANEL ? 0.88 : 0), z + 0.5 - b, x + 0.5 + a, y + (style == Style.RING ? 0.22 : 1), z + 0.5 + b);
        }
        double w = kind == Kind.SWITCH ? 0.16 : 0.36, low = kind == Kind.LAMP ? 0.76 : kind == Kind.BOX ? 0.08 : 0.3, high = kind == Kind.SWITCH ? 0.74 : 1;
        if (kind == Kind.LAMP) return new BoundingBox(x + 0.5 - w, y + low, z + 0.5 - w, x + 0.5 + w, y + high, z + 0.5 + w);
        // Flat on the wall.
        double deep = kind == Kind.BOX ? 0.32 : 0.1, a = x + 0.5 - face.getModX() * 0.5, b = z + 0.5 - face.getModZ() * 0.5;
        double sx = Math.abs(face.getModZ()) * w, sz = Math.abs(face.getModX()) * w;
        return BoundingBox.of(new Vector(a - sx, y + low, b - sz), new Vector(a + sx + face.getModX() * deep, y + high, b + sz + face.getModZ() * deep));
    }

    String model() {
        return switch (kind) {
            case POLE -> small == null ? "power_pole" : "power_pole_full";
            case BOX -> "power_box_" + (!on ? "off" : power ? "on" : "none");
            case LAMP -> item().id + (lit ? "_on" : "");
            case SWITCH -> on ? "power_switch_on" : "power_switch";
            case RAIL -> power ? "power_rail_on" : "power_rail";
            case TOWER -> sea ? "power_tower_sea" : "power_tower";
            case STATION -> "power_station";
            case HOOK -> "power_hook";
            case JUNCTION -> power ? "power_junction_on" : "power_junction";
            case STREET -> power ? "power_street_on" : "power_street";
            case DEPOT -> "power_depot";
            case RACK -> "power_rack_" + step();
            case PANEL -> power ? "power_panel_on" : "power_panel";
            case BEACON -> lit ? "power_beacon_on" : "power_beacon";
        };
    }
    /** How many of the 4 lights of a rack are on. */
    int step() { return charge <= 0 ? 0 : (int) Math.ceil(4 * charge / Numbers.RACK - 0.02); }
    /** The first one is the thing itself. A tower has a head that turns with its cables, and feet when the ground is lower. */
    List<Look> looks() {
        if (kind == Kind.STATION) return List.of(Look.picture(point(0, 0, 4.5), model(), Look.turn(face.getDirection()), new Vector3f(6), 17, 9, 1.75f));
        if (kind == Kind.DEPOT) return List.of(Look.picture(point(0, 0, 2.5), model(), Look.turn(face.getDirection()), new Vector3f(6), 12, 8, 1.75f));
        if (kind == Kind.RACK) return List.of(Look.picture(point(0, 0, 0.5), model(), Look.turn(face.getDirection()), new Vector3f(4), 6, 5.2f, 1));
        if (kind == Kind.PANEL) return List.of(Look.picture(point(0, 0, 1), model(), Look.turn(face.getDirection()), new Vector3f(4), 10, 5.2f, 1), Look.sign(point(0, 2.35, 1.38), face.getDirection(), net.kyori.adventure.text.Component.empty(), 1.1f, org.bukkit.Color.fromARGB(0)));
        if (kind == Kind.BOX || kind == Kind.STREET) return List.of(look(), Look.sign(screen(), face.getDirection(), net.kyori.adventure.text.Component.empty(), kind == Kind.BOX ? 0.3f : 0.5f, org.bukkit.Color.fromARGB(0)));
        if (kind != Kind.TOWER) return List.of(look());
        List<Look> l = new ArrayList<>(List.of(Look.picture(foot(), model(), new Quaternionf(), new Vector3f(16), sea ? 0 : 7, sea ? 0 : 18, 1.75f), Look.picture(foot(), "power_head", new Quaternionf().rotationY((float) turn), new Vector3f(16), 11, 25, 1.75f)));
        if (deep > 0) l.add(Look.picture(foot(), "power_foot", new Quaternionf(), new Vector3f(3, deep, 3), 0, 0, 1.75f));
        return l;
    }
    /** The little screen of a house box, and the sign on the doors of a street box. */
    private Location screen() { return kind == Kind.STREET ? point(0.5, 1.02, -0.47) : new Location(world, x + 0.5 - face.getModX() * 0.225 + face.getModZ() * 0.06, y + 0.665, z + 0.5 - face.getModZ() * 0.225 - face.getModX() * 0.06); }
    private Look look() {
        if (kind == Kind.POLE) return Look.picture(foot(), model(), new Quaternionf().rotationY((float) turn), new Vector3f(6), 2.4f, 9, 1.75f);
        if (kind == Kind.RAIL) return Look.picture(foot(), model(), Look.turn(face.getDirection()), new Vector3f(4), 7, 6, 1.75f);
        if (kind == Kind.STREET) return Look.picture(point(0.5, 0, 0), model(), Look.turn(face.getDirection()), new Vector3f(3), 2.4f, 2.1f, 1.75f);
        // From the middle of the block, so it can also look up and down.
        if (kind == Kind.HOOK) return Look.picture(on(0.5 - 0.5 * FLAT), model(), Look.turn(face.getDirection()), new Vector3f(0.75f, 0.75f, FLAT), 0, 0, 1);
        if (kind == Kind.JUNCTION) return Look.picture(on(0), model(), Look.turn(face.getDirection()), new Vector3f(1), 0, 0, 1);
        if (style != null) return Look.picture(foot(), model(), new Quaternionf().rotationY(alongZ ? (float) (Math.PI / 2) : 0), new Vector3f(1), style == Style.LINE ? 3.2f : style == Style.RING ? 2.2f : 1.2f, 1, 1);
        return Look.picture(foot(), model(), kind == Kind.LAMP ? new Quaternionf() : Look.turn(face.getDirection()), new Vector3f(1), 1.2f, 1, 1);
    }
}
