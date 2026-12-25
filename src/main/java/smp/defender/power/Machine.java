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
    /** wide is across, deep to the back, and lift how high the middle of the model is. The same numbers are in scripts/train/build_power.py in DefenderPack. */
    enum Kind {
        BOILER(Items.BOILER, "boiler", 3, 3, 2, true), TURBINE(Items.TURBINE, "turbine", 5, 3, 2, true), CHIMNEY(Items.CHIMNEY, "chimney", 2, 2, 6, true), BUNKER(Items.BUNKER, "bunker", 6, 6, 2, false),
        WHEEL(Items.WHEEL, "wheel", 8, 2, 3, false), TRANSFORMER(Items.TRANSFORMER, "transformer", 3, 3, 2, false), DESK(Items.DESK, "desk", 3, 1, 1, true);
        final Items item;
        final String model;
        final int wide, deep, lift;
        final boolean lights;
        Kind(Items item, String model, int wide, int deep, int lift, boolean lights) { this.item = item; this.model = model; this.wide = wide; this.deep = deep; this.lift = lift; this.lights = lights; }

        /** Is this place inside the machine solid? */
        boolean solid(int i, int j, int k) {
            return switch (this) {
                case BOILER -> k < 4;
                case TURBINE -> k < 3;
                case CHIMNEY -> k < 9;
                case BUNKER -> k == 0 || k == 1 && j > 0;
                case WHEEL -> k < 7 && Math.hypot(i - 3.5, k - 2.5) < 3.9;
                case TRANSFORMER, DESK -> k < 2;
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
    final Map<Pos, BlockData> cells = new LinkedHashMap<>();
    /** Its power station, or null when there is no desk near enough. */
    Plant plant;
    /** Does it work right now? */
    boolean on;
    private float angle;

    Machine(String id, Kind kind, World world, int x, int y, int z, int turn, UUID owner, boolean free) {
        this.id = id; this.kind = kind; this.world = world; this.x = x; this.y = y; this.z = z; this.turn = Math.floorMod(turn, 4); this.owner = owner; this.free = free;
        store = kind == Kind.DESK ? new Store() : null;
        BlockData wall = Material.BARRIER.createBlockData();
        for (int k = 0; k < 9; k++) for (int i = 0; i < kind.wide; i++) for (int j = 0; j < kind.deep; j++) if (kind.solid(i, j, k)) cells.put(cell(i, j, k), wall);
        if (kind == Kind.BUNKER) cells.put(barrel(), Material.BARREL.createBlockData(d -> ((Barrel) d).setFacing(face())));
    }

    static Machine read(String id, ConfigurationSection c) {
        World w = Bukkit.getWorld(c.getString("world", ""));
        if (w == null) return null;
        Machine m = new Machine(id, Kind.valueOf(c.getString("kind")), w, c.getInt("x"), c.getInt("y"), c.getInt("z"), c.getInt("turn"), UUID.fromString(c.getString("owner")), c.getBoolean("free"));
        if (m.store != null) { m.store.stored = Math.clamp(c.getDouble("stored"), 0, Store.MOST); m.store.fuel = Math.max(0, c.getDouble("fuel")); m.store.on = c.getBoolean("on", true); m.store.backup = c.getBoolean("backup"); }
        return m;
    }
    void write(ConfigurationSection c) {
        c.set("kind", kind.name()); c.set("world", world.getName()); c.set("x", x); c.set("y", y); c.set("z", z); c.set("turn", turn); c.set("owner", owner.toString()); c.set("free", free);
        if (store != null) { c.set("stored", store.stored); c.set("fuel", store.fuel); c.set("on", store.on); c.set("backup", store.backup); }
    }

    private int fx() { return turn == 0 ? 1 : turn == 2 ? -1 : 0; }
    private int fz() { return turn == 1 ? 1 : turn == 3 ? -1 : 0; }
    private BlockFace face() { return turn == 0 ? BlockFace.EAST : turn == 1 ? BlockFace.SOUTH : turn == 2 ? BlockFace.WEST : BlockFace.NORTH; }

    private Pos cell(int i, int j, int k) { int side = i - (kind.wide - 1) / 2; return new Pos(x - fz() * side - fx() * j, y + k, z + fx() * side - fz() * j); }
    /** Where fuel goes in: a real barrel, so hoppers work. */
    Pos barrel() { return cell(2, 0, 0); }
    /** A point in the machine, in blocks: across, up and to the back. */
    Location point(double across, double up, double back) {
        double side = across - (kind.wide - 1) / 2 - 0.5, b = back - 0.5;
        return new Location(world, x + 0.5 - fz() * side - fx() * b, y + up, z + 0.5 + fx() * side - fz() * b);
    }
    Location middle() { return point(kind.wide / 2.0, 1, kind.deep / 2.0); }

    Block block(Pos p) { return world.getBlockAt(p.x(), p.y(), p.z()); }
    boolean loaded() { return cells.keySet().stream().allMatch(p -> world.isChunkLoaded(p.x() >> 4, p.z() >> 4)); }
    void build() { cells.forEach((p, d) -> block(p).setBlockData(d, false)); mark(); }
    /** Marks the barrel as ours, so the one of a player is never taken away. */
    private void mark() { if (kind == Kind.BUNKER && block(barrel()).getState() instanceof org.bukkit.block.Barrel b) { b.getPersistentDataContainer().set(Look.PART, org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1); b.customName(net.kyori.adventure.text.Component.text("Coal bunker")); b.update(true, false); } }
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

    Look look() { return Look.picture(point(kind.wide / 2.0, kind.lift, kind.deep / 2.0), model(), Look.turn(new Vector(fx(), 0, fz())), new Vector3f(4)); }
    String model() { return kind.model + (on && kind.lights ? "_on" : ""); }
    /** The players' games turn the wheel, the server only says every two seconds how far. */
    void spin(Look l) { angle = (angle + (float) Math.PI / (on ? 4 : 10)) % (float) (2 * Math.PI); l.glide(Look.turn(new Vector(fx(), 0, fz())).rotateZ(angle), 40); }
}
