package smp.defender.power;

import java.util.*;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Barrel;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.util.Vector;
import org.joml.Vector3f;
import smp.defender.common.Look;

/** One machine of a power station: invisible solid blocks with one model. Players build the hall around it themselves. */
final class Machine {
    record Pos(int x, int y, int z) {}
    /** wide is across, deep to the back, and lift how high the middle of the model is. The same numbers are in scripts/train/build_power.py. */
    enum Kind {
        BOILER(Items.BOILER, "boiler", 3, 3, 2, true), TURBINE(Items.TURBINE, "turbine", 5, 3, 2, true), CHIMNEY(Items.CHIMNEY, "chimney", 2, 2, 6, true), BUNKER(Items.BUNKER, "bunker", 6, 6, 2, false),
        WHEEL(Items.WHEEL, "wheel", 8, 2, 3, false), TRANSFORMER(Items.TRANSFORMER, "transformer", 3, 3, 2, false), DESK(Items.DESK, "desk", 3, 1, 1, true),
        // Since 2.0. They are in plant.yml, because an older version cannot read them. The same numbers are in pack/make_plant.py.
        BIG_BOILER(Items.BIG_BOILER, "plant_boiler", 5, 5, 8, 4, 6), BIG_TURBINE(Items.BIG_TURBINE, "plant_turbine", 12, 5, 5, 3, 5), BIG_CHIMNEY(Items.BIG_CHIMNEY, "plant_chimney", 3, 3, 17, 14, 10), YARD(Items.YARD, "plant_bunker", 7, 7, 3, 1.5, 3),
        COOLER(Items.COOLER, "plant_cooler", 13, 13, 16, 12, 9), PUMP(Items.PUMP, "plant_pump", 3, 5, 2, 0, 3), WALL(Items.WALL, "plant_wall", 9, 3, 5, 2.5, 4),
        // Since 3.1: the transformer with its yard, 13 x 10 blocks with a fence.
        BIG_TRANSFORMER(Items.BIG_TRANSFORMER, "power_yard", 13, 10, 10, 5, 6);
        final Items item;
        final String model;
        final int wide, deep, high;
        final double lift;
        final float size;
        final boolean lights, big;
        /** How far it may be from its desk. */
        final double near;
        Kind(Items item, String model, int wide, int deep, int lift, boolean lights) { this.item = item; this.model = model; this.wide = wide; this.deep = deep; this.lift = lift; this.lights = lights; high = 9; size = 4; big = false; near = Numbers.MACHINES; }
        Kind(Items item, String model, int wide, int deep, int high, double lift, float size) { this.item = item; this.model = model; this.wide = wide; this.deep = deep; this.high = high; this.lift = lift; this.size = size; lights = false; big = true; near = Numbers.BIG_NEAR; }
        /** Does it hold fuel? */
        boolean fuel() { return this == BUNKER || this == YARD; }
        /** The power leaves the station here, so cables hang on it. */
        boolean gives() { return this == TRANSFORMER || this == BIG_TRANSFORMER; }
        /** Belongs to the steam, with pipes, water and a fuse. */
        boolean steam() { return big && this != BIG_TRANSFORMER; }
        /** All of its ground has to be flat, also where nothing solid stands. */
        boolean flat() { return this == BIG_TRANSFORMER; }

        /** Is this place inside the machine solid? */
        boolean solid(int i, int j, int k) {
            return switch (this) {
                case BOILER -> k < 4;
                case TURBINE -> k < 3;
                case CHIMNEY -> k < 9;
                case BUNKER -> k == 0 || k == 1 && j > 0;
                case WHEEL -> k < 7 && Math.hypot(i - 3.5, k - 2.5) < 3.9;
                case TRANSFORMER, DESK -> k < 2;
                case BIG_BOILER -> k < 7 || j < 4;
                case BIG_TURBINE -> k < 2 || j > 0 && k < 4 || i > 2 && i < 11 && j > 0 && j < 4;
                case BIG_CHIMNEY -> k < 2 || i == 1 || j == 1;
                case YARD -> k == 0 || k == 1 && j > 0 || k == 2 && (j == 6 || i == 0);
                // Hollow, but with a floor inside at the top, so nobody falls in.
                case COOLER -> { double r = Math.hypot(i - 6, j - 6), wall = k < 3 ? 6.4 : k < 6 ? 5.6 : k < 9 ? 5 : 4.6; yield r < wall && (k == 0 || k == 14 || r > wall - 1.5); }
                // Its front row hangs over the edge.
                case PUMP -> j > 0;
                case WALL -> k == 0 || j == 2;
                // The fence, the body, and the two posts of the steel frame.
                case BIG_TRANSFORMER -> k < 2 && (i == 0 || i == 12 || j == 0 || j == 9) || k < 5 && i > 2 && i < 10 && j > 1 && j < 7 || j == 8 && (i == 1 || i == 11);
            };
        }
        static Kind of(Items item) { for (Kind k : values()) if (k.item == item) return k; return null; }
    }

    final String id;
    final Kind kind;
    final World world;
    /** The middle block of its front row, and where its front looks, as quarter turns. */
    final int x, y, z, turn;
    final UUID owner;
    /** Not paid for, so it gives nothing back. */
    final boolean free;
    /** Only a control desk has one. */
    final Store store;
    /** Only a big boiler has one. */
    final Steam.Kettle kettle;
    /** A pump: is there water, as far as anybody could see? A yard: how much fuel lies in it. */
    boolean wet = true;
    double lies;
    final Map<Pos, BlockData> cells = new LinkedHashMap<>();
    /** Its power station, or null when there is no desk near enough. */
    Plant plant;
    /** Does it work right now? */
    boolean on;
    private float angle;
    private final Set<Long> chunks = new HashSet<>();

    Machine(String id, Kind kind, World world, int x, int y, int z, int turn, UUID owner, boolean free) {
        this.id = id; this.kind = kind; this.world = world; this.x = x; this.y = y; this.z = z; this.turn = Math.floorMod(turn, 4); this.owner = owner; this.free = free;
        store = kind == Kind.DESK ? new Store() : null;
        kettle = kind == Kind.BIG_BOILER ? new Steam.Kettle() : null;
        BlockData wall = Material.BARRIER.createBlockData();
        for (int k = 0; k < kind.high; k++) for (int i = 0; i < kind.wide; i++) for (int j = 0; j < kind.deep; j++) if (kind.solid(i, j, k)) cells.put(cell(i, j, k), wall);
        if (kind.fuel()) cells.put(barrel(), Material.BARREL.createBlockData(d -> ((Barrel) d).setFacing(face())));
        for (Pos p : cells.keySet()) chunks.add((long) (p.x() >> 4) << 32 | (p.z() >> 4) & 0xffffffffL);
    }

    static Machine read(String id, ConfigurationSection c) {
        World w = Bukkit.getWorld(c.getString("world", ""));
        if (w == null) return null;
        Machine m = new Machine(id, Kind.valueOf(c.getString("kind")), w, c.getInt("x"), c.getInt("y"), c.getInt("z"), c.getInt("turn"), UUID.fromString(c.getString("owner")), c.getBoolean("free"));
        if (m.store != null) { m.store.stored = Math.clamp(c.getDouble("stored"), 0, Store.MOST); m.store.fuel = Math.max(0, c.getDouble("fuel")); m.store.on = c.getBoolean("on", true); m.store.backup = c.getBoolean("backup"); }
        if (m.kettle != null) { m.kettle.heat = Math.clamp(c.getDouble("heat"), 0, 1); m.kettle.wanted = c.getBoolean("switch", true); }
        return m;
    }
    void write(ConfigurationSection c) {
        c.set("kind", kind.name()); c.set("world", world.getName()); c.set("x", x); c.set("y", y); c.set("z", z); c.set("turn", turn); c.set("owner", owner.toString()); c.set("free", free);
        if (store != null) { c.set("stored", store.stored); c.set("fuel", store.fuel); c.set("on", store.on); c.set("backup", store.backup); }
        if (kettle != null) { c.set("heat", Math.round(kettle.heat * 1000) / 1000.0); c.set("switch", kettle.wanted); }
    }

    int fx() { return turn == 0 ? 1 : turn == 2 ? -1 : 0; }
    int fz() { return turn == 1 ? 1 : turn == 3 ? -1 : 0; }
    private BlockFace face() { return turn == 0 ? BlockFace.EAST : turn == 1 ? BlockFace.SOUTH : turn == 2 ? BlockFace.WEST : BlockFace.NORTH; }

    private Pos cell(int i, int j, int k) { int side = i - (kind.wide - 1) / 2; return new Pos(x - fz() * side - fx() * j, y + k, z + fx() * side - fz() * j); }
    /** Where fuel goes in: a real barrel, so hoppers work. */
    Pos barrel() { return cell(kind == Kind.YARD ? 3 : 2, 0, 0); }
    /** A point in the machine, in blocks: across, up and to the back. */
    Location point(double across, double up, double back) {
        double side = across - (kind.wide - 1) / 2 - 0.5, b = back - 0.5;
        return new Location(world, x + 0.5 - fz() * side - fx() * b, y + up, z + 0.5 + fx() * side - fz() * b);
    }
    /** Where the thin cables to poles hang, and the middle of where the thick ones to towers hang. */
    Location thin() { return kind == Kind.BIG_TRANSFORMER ? point(6.5, 6.4, 3.2) : point(2.125, 3.2, 1.5); }
    Location thick() { return kind == Kind.BIG_TRANSFORMER ? point(6.5, 7.9, 8.5) : thin(); }
    /** Where each of the four thick cables of a tower ends, from one side to the other. */
    List<Location> ends() {
        if (kind == Kind.BIG_TRANSFORMER) return List.of(point(3.5, 7.9, 8.5), point(5.5, 7.9, 8.5), point(7.5, 7.9, 8.5), point(9.5, 7.9, 8.5));
        Location l = point(0.875, 3.2, 1.5), r = point(2.125, 3.2, 1.5);
        return List.of(l, l, r, r);
    }
    /** Every block of its ground, for what has to be flat. */
    List<Pos> ground() { List<Pos> l = new ArrayList<>(); for (int i = 0; i < kind.wide; i++) for (int j = 0; j < kind.deep; j++) l.add(cell(i, j, 0)); return l; }
    /** Grass and flowers inside of the fence go. */
    void mow() { for (Pos g : ground()) for (int k = 0; k < 2; k++) { Block b = world.getBlockAt(g.x(), g.y() + k, g.z()); if (!b.isEmpty() && !b.isLiquid() && b.isReplaceable()) b.setType(Material.AIR, false); } }
    Location middle() { return point(kind.wide / 2.0, 1, kind.deep / 2.0); }

    Block block(Pos p) { return world.getBlockAt(p.x(), p.y(), p.z()); }
    boolean loaded() { for (long c : chunks) if (!world.isChunkLoaded((int) (c >> 32), (int) c)) return false; return true; }
    Set<Long> chunks() { return chunks; }
    void build() { cells.forEach((p, d) -> block(p).setBlockData(d, false)); mark(); }
    /** Marks the barrel as ours, so the one of a player is never taken away. */
    private void mark() { if (kind.fuel() && block(barrel()).getState() instanceof org.bukkit.block.Barrel b) { b.getPersistentDataContainer().set(Look.PART, org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1); b.customName(net.kyori.adventure.text.Component.text(kind == Kind.YARD ? "Coal yard" : "Coal bunker")); b.update(true, false); } }
    private static boolean ours(Block b) { return b.getType() == Material.BARRIER || b.getState(false) instanceof org.bukkit.block.Barrel c && c.getPersistentDataContainer().has(Look.PART); }
    /** After a crash the world can be a little older than the list. Only fills in air. */
    void repair() { boolean[] made = new boolean[1]; cells.forEach((p, d) -> { Block b = block(p); if (b.isEmpty()) { b.setBlockData(d, false); if (d.getMaterial() == Material.BARREL) made[0] = true; } }); if (made[0]) mark(); }
    void clear(java.util.function.Predicate<Block> also) { cells.forEach((p, d) -> { Block b = block(p); if (b.getType() == d.getMaterial() && ours(b) && also.test(b)) { if (b.getState(false) instanceof Container c) c.getInventory().clear(); b.setType(Material.AIR, false); } }); }

    /** The water under a wheel. Most of it has to be there. */
    static boolean water(World w, Machine m) {
        int n = 0;
        for (int i = 2; i < 6; i++) for (int j = 0; j < 2; j++) { Pos p = m.cell(i, j, -1); Block b = m.block(p); if (b.getType() == Material.WATER || b.getBlockData() instanceof org.bukkit.block.data.Waterlogged l && l.isWaterlogged()) n++; }
        return n >= 5;
    }

    /** Is there water where the pipe of this pump hangs, at most 4 blocks under it? And enough around it, so a bucket in a hole is not a river. */
    boolean pumps() {
        for (int k = 0; k >= -4; k--) {
            Block b = block(cell(1, -1, k));
            if (liquid(b)) { int n = 0; for (int i = 0; i < 3; i++) for (int j = -3; j < 0; j++) if (liquid(block(cell(i, j, k)))) n++; return n >= 5; }
            if (!b.isPassable()) return false;
        }
        return false;
    }
    private static boolean liquid(Block b) { return b.getType() == Material.WATER || b.getBlockData() instanceof org.bukkit.block.data.Waterlogged l && l.isWaterlogged(); }
    /** The other way of point: a place or a way of the world, seen from the machine. */
    double[] inside(double wx, double wy, double wz) { double dx = wx - x - 0.5, dz = wz - z - 0.5; return new double[]{-fz() * dx + fx() * dz + (kind.wide - 1) / 2 + 0.5, wy - y, -fx() * dx - fz() * dz + 0.5}; }

    /** The pictures of a big machine, under the names that Works uses. */
    void pictures(Map<String, Pic> all) {
        double up = kind.high - kind.lift, down = kind.lift, wide = Math.max(kind.wide, kind.deep) + 1, range = 1.5;
        switch (kind) { case BIG_CHIMNEY -> { up += 11; wide = 11; range = 2.5; } case COOLER -> { up += 11; wide = 17; range = 2.5; } case BIG_BOILER -> { up += 1; range = 2; } case PUMP -> { down = 4; up = 2.5; } default -> { } }
        Vector way = new Vector(fx(), 0, fz());
        all.put(id, new Pic(this, point(kind.wide / 2.0, kind.lift, kind.deep / 2.0), kind.model, Look.turn(way), new Vector3f(kind.size), wide, down, up, range));
        if (kind == Kind.BIG_TURBINE) all.put(id + " blades", new Pic(this, point(3.35, 2.85, 2.5), "plant_rotor", Look.turn(way), new Vector3f(4), 7, 2.2, 2.2, 1.2));
        if (kind == Kind.WALL) all.put(id + " text", new Pic(this, point(4.91, 2.16, 2.12), way, 0.9f));
    }

    Look look() { return Look.picture(point(kind.wide / 2.0, kind.lift, kind.deep / 2.0), model(), Look.turn(new Vector(fx(), 0, fz())), new Vector3f(4)); }
    String model() { return kind.model + (on && kind.lights ? "_on" : ""); }
    /** The players' games turn the wheel, the server only says every two seconds how far. */
    void spin(Look l) { angle = (angle + (float) Math.PI / (on ? 4 : 10)) % (float) (2 * Math.PI); l.glide(Look.turn(new Vector(fx(), 0, fz())).rotateZ(angle), 40); }
}
