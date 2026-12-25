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

/** A pole, a house box, a lamp or a light switch. The places in the models are in scripts/power/make_house.py in DefenderPack. */
final class Thing implements PowerUser {
    enum Kind {
        POLE(Items.POLE), BOX(Items.BOX), LAMP(Items.LAMP), SWITCH(Items.SWITCH), RAIL(Items.RAIL), TOWER(Items.TOWER), STATION(Items.STATION);
        final Items item;
        Kind(Items item) { this.item = item; }
        /** Solid blocks, not something on a wall. */
        boolean stands() { return this == POLE || this == RAIL || big(); }
        /** Only since 1.2. These are in towers.yml, because an older version cannot read them. */
        boolean big() { return this == TOWER || this == STATION; }
        static Kind of(Items i) { for (Kind k : values()) if (k.item == i) return k; return null; }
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
    /** Not paid for, so it gives nothing back. */
    final boolean free;
    /** The main switch of a box, or how a light switch stands. */
    boolean on = true;
    /** For poles: who hung a small transformer on it, or null. */
    UUID small;
    boolean smallFree;
    /** For boxes the pole with its transformer, for lamps the switch that the player picked. Can be null. */
    String link;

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
    /** For lamps: the switch that it listens to. */
    Thing listens;
    /** For boxes. */
    final List<Thing> lamps = new ArrayList<>(), switches = new ArrayList<>();
    boolean power;
    /** Why there is no power, for people. */
    String why;
    /** For lamps: what the block in the world shows. For boxes and lamps it is written down, so nothing changes after a restart. */
    boolean lit;
    /** For lamps: one of the first that its house can take. */
    boolean supplied;
    /** For poles: how far it is turned. */
    double turn;
    int flipped = -100;

    Thing(String id, Kind kind, World world, int x, int y, int z, BlockFace face, UUID owner, boolean free) { this.id = id; this.kind = kind; this.world = world; this.x = x; this.y = y; this.z = z; this.face = face; this.owner = owner; this.free = free;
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
        } else for (int k = 0; k < (kind == Kind.POLE ? HIGH : 1); k++) cells.add(new Machine.Pos(x, y + k, z));
        for (Machine.Pos p : cells) chunks.add((long) (p.x() >> 4) << 32 | (p.z() >> 4) & 0xffffffffL);
    }
    Machine.Pos cell(int side, int up, int back) { return new Machine.Pos(x - face.getModZ() * side - face.getModX() * back, y + up, z + face.getModX() * side - face.getModZ() * back); }

    static Thing read(String id, ConfigurationSection c) {
        World w = Bukkit.getWorld(c.getString("world", ""));
        if (w == null) return null;
        Thing t = new Thing(id, Kind.valueOf(c.getString("kind")), w, c.getInt("x"), c.getInt("y"), c.getInt("z"), BlockFace.valueOf(c.getString("face")), UUID.fromString(c.getString("owner")), c.getBoolean("free"));
        t.on = c.getBoolean("on", true); t.lit = c.getBoolean("lit"); t.power = c.getBoolean("power"); t.link = c.getString("link"); t.smallFree = c.getBoolean("small-free");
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
        if (!on) c.put("on", false);
        if (lit) c.put("lit", true);
        if (power) c.put("power", true);
        if (link != null) c.put("link", link);
        if (deep > 0) c.put("deep", deep);
        if (sea) c.put("sea", true);
        if (!tracks.isEmpty()) c.put("tracks", List.copyOf(tracks));
        if (small != null) { c.put("small", small.toString()); c.put("small-free", smallFree); }
        return c;
    }

    @Override public String name() { return "The house of " + Builder.name(owner); }

    Block block(int up) { return world.getBlockAt(x, y + up, z); }
    boolean loaded() { for (long c : chunks) if (!world.isChunkLoaded((int) (c >> 32), (int) c)) return false; return true; }
    /** What it hangs on, or null for what stands on the ground. */
    Machine.Pos holder() { return kind.stands() ? null : new Machine.Pos(x - face.getModX(), y - face.getModY(), z - face.getModZ()); }
    Location foot() { return new Location(world, x + 0.5, y, z + 0.5); }
    /** A place in a small power house or a substation: to the side, up and to the back from the middle of its front row. */
    private Location point(double side, double up, double back) { return new Location(world, x + 0.5 - face.getModZ() * side - face.getModX() * back, y + up, z + 0.5 + face.getModX() * side - face.getModZ() * back); }
    Location hook() { return kind == Kind.RAIL ? point(-1, 5.35, 1) : kind == Kind.STATION ? point(0, 4.5, 1.4) : kind == Kind.TOWER ? high() : new Location(world, x + 0.5, y + HOOK, z + 0.5); }
    /** Where the thick cables end, for working out what they hit. */
    Location high() { return kind == Kind.STATION ? point(0, 6.5, 7.8) : new Location(world, x + 0.5, y + 15.8, z + 0.5); }
    /** Where each of the four thick cables ends, from one side to the other: low, high, high, low. */
    List<Location> ends() {
        List<Location> l = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            double side = i < 2 ? -1 : 1, w = i == 0 || i == 3 ? 4.85 : 3.65;
            l.add(kind == Kind.STATION ? point(i == 0 ? -2 : i == 3 ? 2 : 0, 6.5, 7.8) : new Location(world, x + 0.5 + Math.cos(turn) * side * w, y + (w > 4 ? 15.8 : 19.4), z + 0.5 - Math.sin(turn) * side * w));
        }
        return l;
    }
    /** Where its cable to the wire begins. */
    Location out() { return point(1.5, 2.6, 1.05); }
    /** Where the cable to a house begins, over the small transformer. */
    Location lead() { return new Location(world, x + 0.5 + Math.sin(turn) * 0.65, y + 7.3, z + 0.5 + Math.cos(turn) * 0.65); }
    /** Where the cable comes into a house box. */
    Location inlet() { return new Location(world, x + 0.5 - face.getModX() * 0.4, y + 1, z + 0.5 - face.getModZ() * 0.4); }

    /** Only fills in air, and only takes away what is ours. */
    void build() { for (Machine.Pos c : cells) { Block b = world.getBlockAt(c.x(), c.y(), c.z()); if (b.isEmpty() || !kind.stands() && b.getType() == Material.LIGHT) b.setBlockData(kind.stands() ? Material.BARRIER.createBlockData() : light(kind == Kind.LAMP && lit), false); } }
    /** Grass and flowers go, as under every block that somebody places. */
    void mow() {
        List<Machine.Pos> all = new ArrayList<>(cells);
        if (kind == Kind.STATION) for (int side = -6; side <= 6; side++) for (int back = 0; back < 10; back++) for (int k = 0; k < 2; k++) all.add(cell(side, k, back));
        for (Machine.Pos c : all) { Block b = world.getBlockAt(c.x(), c.y(), c.z()); if (!b.isEmpty() && !b.isLiquid() && b.isReplaceable()) b.setType(Material.AIR, false); }
    }
    void clear() { clear(b -> true); }
    void clear(java.util.function.Predicate<Block> also) { for (Machine.Pos c : cells) { Block b = world.getBlockAt(c.x(), c.y(), c.z()); if (also.test(b) && b.getType() == (kind.stands() ? Material.BARRIER : Material.LIGHT)) b.setType(Material.AIR, false); } }

    /** The box that people click. */
    BoundingBox shape() {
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
            case LAMP -> lit ? "power_lamp_on" : "power_lamp";
            case SWITCH -> on ? "power_switch_on" : "power_switch";
            case RAIL -> power ? "power_rail_on" : "power_rail";
            case TOWER -> sea ? "power_tower_sea" : "power_tower";
            case STATION -> "power_station";
        };
    }
    /** The first one is the thing itself. A tower has a head that turns with its cables, and feet when the ground is lower. */
    List<Look> looks() {
        if (kind == Kind.STATION) return List.of(Look.picture(point(0, 0, 4.5), model(), Look.turn(face.getDirection()), new Vector3f(6), 17, 9, 1.75f));
        if (kind != Kind.TOWER) return List.of(look());
        List<Look> l = new ArrayList<>(List.of(Look.picture(foot(), model(), new Quaternionf(), new Vector3f(16), sea ? 0 : 7, sea ? 0 : 18, 1.75f), Look.picture(foot(), "power_head", new Quaternionf().rotationY((float) turn), new Vector3f(16), 11, 25, 1.75f)));
        if (deep > 0) l.add(Look.picture(foot(), "power_foot", new Quaternionf(), new Vector3f(3, deep, 3), 0, 0, 1.75f));
        return l;
    }
    private Look look() {
        if (kind == Kind.POLE) return Look.picture(foot(), model(), new Quaternionf().rotationY((float) turn), new Vector3f(6), 2.4f, 9, 1.75f);
        if (kind == Kind.RAIL) return Look.picture(foot(), model(), Look.turn(face.getDirection()), new Vector3f(4), 7, 6, 1.75f);
        return Look.picture(foot(), model(), kind == Kind.LAMP ? new Quaternionf() : Look.turn(face.getDirection()), new Vector3f(1), 1.2f, 1, 1);
    }
}
