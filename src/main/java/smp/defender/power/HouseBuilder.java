package smp.defender.power;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.*;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.*;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.*;
import org.bukkit.util.Vector;
import smp.defender.power.api.PowerNet;

/** Placing poles, transformers, house boxes, lamps and switches, and their windows. */
class HouseBuilder {
    /** What a player points at with something in the hand. thing is where it would stand, pole is for the small transformer. */
    record Aim(Thing thing, Thing pole, String wrong, Houses.Plan plan, Location wire) { Aim(Thing thing, Thing pole, String wrong, Houses.Plan plan) { this(thing, pole, wrong, plan, null); } }
    private final Plugin plugin;
    private final Grid grid;
    private final Houses houses;
    /** Players who look at the area of a house box, and how often they still see it. */
    private final Map<Player, int[]> areas = new HashMap<>();
    private final Map<Player, Thing> area = new HashMap<>();

    HouseBuilder(Plugin plugin, Grid grid) { this.plugin = plugin; this.grid = grid; houses = grid.houses; }
    void forget(Player p) { areas.remove(p); area.remove(p); }

    // ---- placing

    private Aim no(String wrong) { return new Aim(null, null, wrong, null); }
    Aim aim(Player p, Items item) {
        if (houses.off) return no("The power for houses is turned off on this server");
        if (item == Items.TOWER) return tower(p);
        RayTraceResult hit = p.rayTraceBlocks(item == Items.POLE || item == Items.RAIL ? 8 : item == Items.STATION ? 12 : 5, FluidCollisionMode.NEVER);
        Block b = hit == null ? null : hit.getHitBlock();
        BlockFace side = hit == null ? null : hit.getHitBlockFace();
        if (b == null || side == null) return no(null);
        if (item == Items.SMALL) return transformer(p, b);
        Block on = b.isReplaceable() && !b.isLiquid() ? b : b.getRelative(side);
        if (item == Items.POLE) return pole(p, on);
        if (item == Items.RAIL) return rail(p, on);
        if (item == Items.STATION) return station(p, on);
        boolean lamp = item == Items.LAMP;
        if (lamp ? side != BlockFace.DOWN : side.getModY() != 0) return no(lamp ? "Right-click the ceiling with it, from below" : "Right-click a wall with it");
        Block in = b.getRelative(side);
        Thing t = new Thing(id(), Thing.Kind.of(item), in.getWorld(), in.getX(), in.getY(), in.getZ(), side, p.getUniqueId(), Builder.free(p));
        String wrong = houses.at(in) != null ? "There is something here already" : grid.machine(b) || grid.nets.stream().anyMatch(n -> n.owns(b)) ? "It cannot hang on this" : !b.getBlockData().isFaceSturdy(side, BlockSupport.CENTER) ? "It needs a solid block to hang on" : !in.isEmpty() && (in.isLiquid() || !in.isReplaceable()) ? "There is no room for it here" : null;
        if (wrong == null && !in.isEmpty()) wrong = "There is " + in.getType().getKey().getKey().replace('_', ' ') + " in the way";
        if (wrong == null) for (PowerNet n : grid.nets) if (n.inTheWay(in) != null) wrong = n.inTheWay(in);
        if (wrong == null && t.kind != Thing.Kind.BOX) {
            Thing box = houses.box(t);
            if (box == null) wrong = "Put a house box on a wall first, within " + (int) Numbers.AREA + " blocks";
            else if (lamp && box.lamps.size() >= Numbers.LAMPS) wrong = "This house has " + Numbers.LAMPS + " lamps already";
        }
        return new Aim(t, null, wrong, null);
    }
    private static String id() { return UUID.randomUUID().toString().substring(0, 13); }

    private Aim pole(Player p, Block b) {
        Thing t = new Thing(id(), Thing.Kind.POLE, b.getWorld(), b.getX(), b.getY(), b.getZ(), BlockFace.UP, p.getUniqueId(), Builder.free(p));
        String wrong = null;
        if (t.y + 9 > t.world.getMaxHeight()) wrong = "Too high";
        else if (b.getRelative(0, -1, 0).isPassable()) wrong = "It needs ground under it";
        else for (int i = 0; i < Thing.HIGH && wrong == null; i++) {
            Block k = t.block(i);
            for (PowerNet n : grid.nets) if (wrong == null) wrong = n.inTheWay(k);
            if (wrong == null && (grid.machine(k) || !k.isEmpty() && (k.isLiquid() || !k.isReplaceable()))) wrong = "A pole is 9 blocks high. In the way: " + (grid.machine(k) ? "a power machine" : k.getType().getKey().getKey().replace('_', ' ')) + " at height " + k.getY();
        }
        if (wrong == null && !t.world.getNearbyEntities(new BoundingBox(t.x, t.y, t.z, t.x + 1, t.y + Thing.HIGH, t.z + 1), e -> e instanceof org.bukkit.entity.LivingEntity).isEmpty()) wrong = "Someone is standing there";
        if (wrong == null) for (Thing k : houses.all.values()) if (k.kind == Thing.Kind.POLE && k.world.equals(t.world) && Math.hypot(k.x - t.x, k.z - t.z) < 3 && Math.abs(k.y - t.y) < 9) { wrong = "Too close to the next pole"; break; }
        if (wrong != null) return new Aim(t, null, wrong, null);
        Houses.Plan plan = houses.plan(new Houses.Node(t), false);
        return new Aim(t, null, plan.wrong(), plan);
    }

    /** What stops one of the big things here, or null. */
    private String room(Thing t, String size) {
        if (!t.loaded()) return "Too far away";
        for (Machine.Pos c : t.cells) {
            Block k = t.world.getBlockAt(c.x(), c.y(), c.z());
            for (PowerNet n : grid.nets) { String no = n.inTheWay(k); if (no != null) return no; }
            if (grid.machine(k) || !k.isEmpty() && (k.isLiquid() || !k.isReplaceable())) return size + ". In the way at " + c.x() + " " + c.y() + " " + c.z() + ": " + (grid.machine(k) ? "a power machine" : k.getType().getKey().getKey().replace('_', ' '));
        }
        for (Machine.Pos c : t.cells) if (c.y() < t.y + 3 && !t.world.getNearbyEntities(BoundingBox.of(t.world.getBlockAt(c.x(), c.y(), c.z())), e -> e instanceof org.bukkit.entity.LivingEntity).isEmpty()) return "Someone is standing there";
        return null;
    }
    private static boolean wet(Block b) { return b.getType() == Material.WATER || b.getType() == Material.BUBBLE_COLUMN || b.getType() == Material.KELP || b.getType() == Material.KELP_PLANT || b.getType() == Material.SEAGRASS || b.getType() == Material.TALL_SEAGRASS || b.getBlockData() instanceof org.bukkit.block.data.Waterlogged l && l.isWaterlogged(); }
    /** On land, or on the water with feet down to the ground. */
    private Aim tower(Player p) {
        if (houses.noTowers) return no("The towers could not be read. An admin has to look at the log");
        RayTraceResult hit = p.rayTraceBlocks(12, FluidCollisionMode.ALWAYS);
        Block b = hit == null ? null : hit.getHitBlock();
        if (b == null || hit.getHitBlockFace() == null) return no(null);
        if (b.getType() == Material.LAVA) return no("Not in lava");
        boolean sea = wet(b);
        if (sea) while (wet(b)) b = b.getRelative(0, 1, 0); else if (!b.isReplaceable()) b = b.getRelative(hit.getHitBlockFace());
        Thing t = new Thing(id(), Thing.Kind.TOWER, b.getWorld(), b.getX(), b.getY(), b.getZ(), BlockFace.UP, p.getUniqueId(), Builder.free(p));
        t.sea = sea || wet(b.getRelative(0, -1, 0));
        String wrong = t.y + 25 > t.world.getMaxHeight() ? "Too high" : room(t, "A tower is 24 blocks high and 5 wide");
        // Every leg goes down to the ground by itself.
        for (int i = 0; i < 4 && wrong == null; i++) {
            Block k = t.world.getBlockAt(t.x + (i < 2 ? -2 : 2), t.y - 1, t.z + (i % 2 == 0 ? -2 : 2));
            int down = 0;
            while (down <= Numbers.DEEP && k.isPassable()) { k = k.getRelative(0, -1, 0); down++; }
            if (down > Numbers.DEEP) wrong = "It is too deep here. The feet reach " + Numbers.DEEP + " blocks down";
            t.deep = Math.max(t.deep, Math.min(down, Numbers.DEEP));
        }
        if (wrong == null) for (Thing k : houses.all.values()) if (k.kind == Thing.Kind.TOWER && k.world.equals(t.world) && Math.hypot(k.x - t.x, k.z - t.z) < 12) { wrong = "Too close to the next tower"; break; }
        if (wrong != null) return new Aim(t, null, wrong, null);
        Houses.Plan plan = houses.plan(new Houses.Node(t), false);
        return new Aim(t, null, plan.wrong(), plan);
    }
    /** Its gate is where the player stands. */
    private Aim station(Player p, Block b) {
        if (houses.noTowers) return no("The towers could not be read. An admin has to look at the log");
        Thing t = new Thing(id(), Thing.Kind.STATION, b.getWorld(), b.getX(), b.getY(), b.getZ(), facing(p), p.getUniqueId(), Builder.free(p));
        String wrong = t.y + 9 > t.world.getMaxHeight() ? "Too high" : room(t, "A substation needs 13 x 10 blocks of room, 8 high");
        for (int side = -6; side <= 6 && wrong == null; side++) for (int back = 0; back < 10 && wrong == null; back++) {
            Machine.Pos c = t.cell(side, 0, back);
            Block k = t.world.getBlockAt(c.x(), c.y(), c.z());
            if (!k.isEmpty() && (k.isLiquid() || !k.isReplaceable())) wrong = "It needs 13 x 10 blocks of flat ground. In the way at " + c.x() + " " + c.y() + " " + c.z() + ": " + k.getType().getKey().getKey().replace('_', ' ');
            else if (k.getRelative(0, -1, 0).isPassable()) wrong = "It needs 13 x 10 blocks of flat ground. There is a hole at " + c.x() + " " + (c.y() - 1) + " " + c.z();
        }
        // The fence is closed, so nobody may be inside.
        Machine.Pos a = t.cell(-6, 0, 0), z = t.cell(6, 0, 9);
        if (wrong == null && !t.world.getNearbyEntities(BoundingBox.of(new Vector(Math.min(a.x(), z.x()), t.y, Math.min(a.z(), z.z())), new Vector(Math.max(a.x(), z.x()) + 1, t.y + 3, Math.max(a.z(), z.z()) + 1)), e -> e instanceof org.bukkit.entity.LivingEntity).isEmpty()) wrong = "Someone is standing there";
        if (wrong != null) return new Aim(t, null, wrong, null);
        Houses.Plan plan = houses.plan(new Houses.Node(t), false);
        return new Aim(t, null, plan.wrong(), plan);
    }
    private static BlockFace facing(Player p) { return new BlockFace[]{BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST}[Math.floorMod(Math.round(p.getYaw() / 90), 4)]; }

    /** A small power house, with its door to the player. */
    private Aim rail(Player p, Block b) {
        Thing t = new Thing(id(), Thing.Kind.RAIL, b.getWorld(), b.getX(), b.getY(), b.getZ(), facing(p), p.getUniqueId(), Builder.free(p));
        String wrong = t.y + 6 > t.world.getMaxHeight() ? "Too high" : !t.loaded() ? "Too far away" : null;
        for (Machine.Pos c : t.cells) {
            if (wrong != null) break;
            Block k = t.world.getBlockAt(c.x(), c.y(), c.z());
            for (PowerNet n : grid.nets) if (wrong == null) wrong = n.inTheWay(k);
            if (wrong == null && (grid.machine(k) || !k.isEmpty() && (k.isLiquid() || !k.isReplaceable()))) wrong = "It needs 5 x 3 blocks of room, 3 high. In the way at " + c.x() + " " + c.y() + " " + c.z() + ": " + (grid.machine(k) ? "a power machine" : k.getType().getKey().getKey().replace('_', ' '));
            if (wrong == null && c.y() == t.y && k.getRelative(0, -1, 0).isPassable()) wrong = "It needs flat ground under it";
            if (wrong == null && !t.world.getNearbyEntities(BoundingBox.of(k), e -> e instanceof org.bukkit.entity.LivingEntity).isEmpty()) wrong = "Someone is standing there";
        }
        if (wrong != null) return new Aim(t, null, wrong, null);
        if (grid.nets.isEmpty()) return new Aim(t, null, "There is no railway on this server that uses power", null);
        PowerNet.Hook hook = null;
        PowerNet of = null;
        for (PowerNet n : grid.nets) if (hook == null) { hook = houses.wire(n, t); of = n; }
        if (hook == null) return new Aim(t, null, "No wire pole of yours within " + (int) Numbers.WIRE + " blocks", null);
        if (of.knowsLines()) { Set<String> line = of.line(hook); for (Thing r : houses.rails()) if (OldCables.meet(line, r.tracks) && r.wire != null) wrong = "This line has a small power house already, at " + r.x + " " + r.y + " " + r.z; }
        if (wrong == null) wrong = houses.between(t.out(), hook.at(), false, false);
        Houses.Plan plan = houses.plan(new Houses.Node(t), false);
        return new Aim(t, null, wrong, plan, hook.at());
    }

    /** The pole that was clicked, or one beside the click. */
    private Aim transformer(Player p, Block b) {
        Thing best = houses.at(b);
        if (best != null && best.kind != Thing.Kind.POLE) best = null;
        double least = 4;
        if (best == null) for (Thing t : houses.all.values()) if (t.kind == Thing.Kind.POLE && t.world.equals(b.getWorld())) { double d = Math.hypot(t.x - b.getX(), t.z - b.getZ()); if (d <= least && b.getY() >= t.y - 3 && b.getY() <= t.y + 9) { least = d; best = t; } }
        if (best == null) return no("Right-click a power pole with it");
        return new Aim(null, best, !grid.allowed(best.owner, p) ? "This pole belongs to " + Builder.name(best.owner) : best.small != null ? "This pole has a small transformer already" : null, null);
    }

    void place(Player p, Items item, ItemStack held) {
        Aim a = aim(p, item);
        if (a.wrong != null || a.thing == null && a.pole == null) { Builder.tell(p, a.wrong != null ? a.wrong : item == Items.TOWER ? "Right-click the ground or the water with it" : Thing.Kind.of(item) != null && Thing.Kind.of(item).stands() ? "Right-click the ground with it" : item == Items.LAMP ? "Right-click the ceiling with it" : item == Items.SMALL ? "Right-click a power pole with it" : "Right-click a wall with it", false); return; }
        boolean free = Builder.free(p);
        if (a.pole != null) houses.hang(a.pole, p.getUniqueId(), free); else houses.add(a.thing, a.plan == null ? List.of() : a.plan.to());
        if (!free) held.subtract();
        p.playSound(p, item == Items.SMALL || Thing.Kind.of(item).stands() ? Sound.BLOCK_ANVIL_PLACE : Sound.BLOCK_WOOD_PLACE, SoundCategory.BLOCKS, 0.4f, 1.1f);
        Thing t = a.thing;
        if (a.pole != null) { int n = houses.housesOf(a.pole).size(); Builder.tell(p, houses.plant(a.pole.id) == null ? "The small transformer hangs. The poles do not reach a power station yet" : n > 0 ? "The small transformer gives power to " + n + (n == 1 ? " house" : " houses") : "Now put a house box on a wall, within " + (int) Numbers.HOUSE + " blocks", true); }
        else switch (t.kind) {
            case POLE -> Builder.tell(p, a.plan.alone() ? "The first pole. Go on to the power station or to the house" : houses.plant(t.id) != null ? "This pole has power" : "Joined. The line does not reach a power station yet", true);
            case TOWER -> Builder.tell(p, a.plan.alone() ? "The first tower. Go on to the big transformer or to a substation" : houses.plant(t.id) != null ? "This tower has power" : "Joined. The line does not reach a power station yet", true);
            case STATION -> Builder.tell(p, houses.plant(t.id) != null ? "The substation has power. Now place normal poles" : "The substation stands. Now bring power towers to it", true);
            case RAIL -> {
                Plant plant = houses.plant(t.id);
                boolean stays = !grid.oldCable.isEmpty() && a.wire != null;
                Builder.say(p, plant != null && plant.live() ? "The train line gets its power from this small power house now" : (plant != null ? "This power station has no power now. " : "Now bring power poles to it, from the big transformer. ") + (stays ? "Until then an old cable that is there stays" : "Until then the train line has no power from here"), plant != null && plant.live());
            }
            case BOX -> Builder.tell(p, t.power ? "The house has power. Now hang up a lamp" : t.why == null ? "The house box hangs" : t.why, t.power);
            case LAMP -> Builder.tell(p, t.box != null && !t.box.power ? "No power: " + t.box.why : t.listens == null ? "The lamp is always on. A light switch turns it off" : "The lamp hangs. Its switch is " + far(t, t.listens) + " away", true);
            case SWITCH -> Builder.tell(p, "This switch is for " + lamps(count(t)), true);
        }
    }
    private static String lamps(int n) { return n == 1 ? "1 lamp" : n + " lamps"; }
    private static int count(Thing s) { return s.box == null ? 0 : (int) s.box.lamps.stream().filter(l -> l.listens == s).count(); }
    private static String far(Thing a, Thing b) { long d = Math.max(1, Math.round(a.foot().distance(b.foot()))); return d + (d == 1 ? " block" : " blocks"); }

    /** Twice a second, for a player with one of these in the hand. */
    void show(Player p, Items item) {
        Aim a = aim(p, item);
        Particle.DustOptions dust = new Particle.DustOptions(a.wrong == null ? Color.fromRGB(248, 196, 60) : Color.fromRGB(230, 50, 40), 1);
        String ok = "Right-click: place it here";
        if (a.thing == null && a.pole == null) { if (a.wrong != null) Builder.tell(p, a.wrong, false); return; }
        if (a.pole != null) { ring(p, a.pole.foot().add(0, 6.2, 0), 0.8, dust); ok = "Right-click: hang it on this pole"; }
        else if (a.thing.kind == Thing.Kind.POLE) {
            Location foot = a.thing.foot();
            for (double y = 0; y <= 8.5; y += 0.5) dot(p, foot.clone().add(0, y, 0), dust);
            if (a.plan != null) {
                for (Houses.Node n : a.plan.to()) line(p, n.at(), a.thing.hook(), dust);
                if (a.plan.alone()) ok = "Right-click: the first pole of a new line";
                else if (!a.plan.to().isEmpty()) ok = "Right-click: place it. The cable is " + Math.round(a.plan.to().getFirst().at().distance(a.thing.hook())) + " of " + (int) Numbers.POLES + " blocks long" + (a.plan.plant() == null ? ". No power station yet" : "");
            }
        } else if (a.thing.kind == Thing.Kind.TOWER) {
            Location foot = a.thing.foot();
            for (int x : new int[]{-1, 1}) for (int z : new int[]{-1, 1}) {
                for (double y = 0; y <= 17; y += 1) { double r = 2.2 - y * 0.08; dot(p, foot.clone().add(x * r, y, z * r), dust); }
                for (double y = 1; y <= a.thing.deep; y += 1.5) dot(p, foot.clone().add(x * 2.2, -y, z * 2.2), dust);
            }
            for (double y = 17; y <= 24; y++) dot(p, foot.clone().add(0, y, 0), dust);
            String feet = a.thing.deep > 1 ? ". Its feet go " + a.thing.deep + " blocks down" : "";
            if (a.plan != null) {
                for (Houses.Node n : a.plan.to()) thick(p, n.high(), a.thing.high(), dust);
                if (a.plan.alone()) ok = "Right-click: the first tower of a new line" + feet;
                else if (!a.plan.to().isEmpty()) { Houses.Node n = a.plan.to().getFirst(); ok = "Right-click: place it. The cable is " + Math.round(n.high().distance(a.thing.high())) + " of " + (int) Houses.reach(n, new Houses.Node(a.thing)) + " blocks long" + feet; }
            }
        } else if (a.thing.kind == Thing.Kind.RAIL || a.thing.kind == Thing.Kind.STATION) {
            BoundingBox s = null;
            for (Machine.Pos c : a.thing.cells) { BoundingBox k = new BoundingBox(c.x(), c.y(), c.z(), c.x() + 1, c.y() + 1, c.z() + 1); s = s == null ? k : s.union(k); }
            for (double t = 0; t <= 1; t += 0.125) for (double u : new double[]{0, 1}) for (double v : new double[]{0, 1}) {
                dot(p, new Location(a.thing.world, s.getMinX() + t * s.getWidthX(), s.getMinY() + u * s.getHeight(), s.getMinZ() + v * s.getWidthZ()), dust);
                dot(p, new Location(a.thing.world, s.getMinX() + u * s.getWidthX(), s.getMinY() + v * s.getHeight(), s.getMinZ() + t * s.getWidthZ()), dust);
                dot(p, new Location(a.thing.world, s.getMinX() + u * s.getWidthX(), s.getMinY() + t * s.getHeight(), s.getMinZ() + v * s.getWidthZ()), dust);
            }
            if (a.wire != null) { line(p, a.thing.out(), a.wire, dust); ring(p, a.wire, 0.5, dust); ok = "Right-click: place it. It joins the wire pole " + Math.round(a.wire.distance(a.thing.out())) + " blocks away" + (a.plan.to().isEmpty() ? ". Then bring power poles to it" : ""); }
            if (a.plan != null && a.wrong == null) for (Houses.Node n : a.plan.to()) if (n.kind() == Thing.Kind.TOWER) thick(p, n.high(), a.thing.high(), dust); else line(p, n.at(), a.thing.hook(), dust);
            if (a.thing.kind == Thing.Kind.STATION && a.plan != null) ok = "Right-click: place it here. " + (a.plan.to().isEmpty() ? "Then bring power towers to it" : a.plan.to().size() == 1 ? "1 cable joins it" : a.plan.to().size() + " cables join it");
        } else {
            BoundingBox s = a.thing.shape();
            for (double x : new double[]{s.getMinX(), s.getMaxX()}) for (double y : new double[]{s.getMinY(), s.getMaxY()}) for (double z : new double[]{s.getMinZ(), s.getMaxZ()}) dot(p, new Location(a.thing.world, x, y, z), dust);
            if (a.thing.kind == Thing.Kind.BOX && a.wrong == null) {
                Thing t = houses.transformer(a.thing, null);
                if (t != null) line(p, t.lead(), a.thing.inlet(), dust); else ok = "No small transformer with a free place within " + (int) Numbers.HOUSE + " blocks. You can still place it";
            }
        }
        Builder.tell(p, a.wrong == null ? ok : a.wrong, a.wrong == null);
    }
    private static void dot(Player p, Location l, Particle.DustOptions d) { p.spawnParticle(Particle.DUST, l, 1, 0, 0, 0, 0, d); }
    private static void ring(Player p, Location l, double r, Particle.DustOptions d) { for (int i = 0; i < 12; i++) dot(p, l.clone().add(Math.cos(i * Math.PI / 6) * r, 0, Math.sin(i * Math.PI / 6) * r), d); }
    private static void line(Player p, Location a, Location b, Particle.DustOptions d) {
        Vector way = b.toVector().subtract(a.toVector());
        double l = way.length();
        for (double t = 0; t <= 1; t += 0.6 / l) dot(p, a.clone().add(way.clone().multiply(t)).add(0, Lines.hang(l, t), 0), d);
    }

    /** Also seen from far away. */
    private static void thick(Player p, Location a, Location b, Particle.DustOptions d) {
        Vector way = b.toVector().subtract(a.toVector());
        double l = way.length();
        for (double t = 0; t <= 1; t += 1.2 / l) p.spawnParticle(Particle.DUST, a.clone().add(way.clone().multiply(t)).add(0, -4 * Lines.heavy(l) * t * (1 - t), 0), 1, 0, 0, 0, 0, d, true);
    }

    /** The edges of what a house box supplies, for ten seconds. */
    void tick() {
        if (areas.isEmpty()) return;
        Particle.DustOptions dust = new Particle.DustOptions(Color.fromRGB(110, 220, 130), 1.6f);
        for (Player p : List.copyOf(areas.keySet())) {
            Thing b = area.get(p);
            if (areas.get(p)[0]-- <= 0 || !p.isOnline() || houses.all.get(b.id) != b || p.getWorld() != b.world) { forget(p); continue; }
            double r = Numbers.AREA, x = b.x + 0.5, y = b.y + 0.5, z = b.z + 0.5, h = r + 0.5;
            for (double i = -h; i <= h; i += 1.5) for (int s : new int[]{-1, 1}) for (int t : new int[]{-1, 1}) { dot(p, new Location(b.world, x + i, y + s * h, z + t * h), dust); dot(p, new Location(b.world, x + s * h, y + i, z + t * h), dust); dot(p, new Location(b.world, x + s * h, y + t * h, z + i), dust); }
        }
    }

    // ---- using

    void use(Player p, Thing t) {
        if (p.getGameMode() == GameMode.SPECTATOR) return;
        if (!grid.mayUse(t.owner, p) && !(t.kind == Thing.Kind.POLE && t.small != null && grid.allowed(t.small, p))) { Builder.tell(p, "This belongs to " + Builder.name(t.owner), false); return; }
        if (t.kind != Thing.Kind.SWITCH || p.isSneaking()) { open(p, t); return; }
        if (!houses.flip(t)) return;
        t.world.playSound(t.foot(), Sound.BLOCK_LEVER_CLICK, SoundCategory.BLOCKS, 0.4f, t.on ? 1.2f : 1);
        if (t.box == null) Builder.tell(p, "There is no house box within " + (int) Numbers.AREA + " blocks", false);
        else if (!t.box.power) Builder.tell(p, "No power: " + t.box.why, false);
        else if (count(t) == 0) Builder.tell(p, "No lamp listens to this switch", false);
    }

    private static Component text(Object... parts) {
        Component c = Component.empty();
        for (int i = 0; i < parts.length; i += 2) c = c.append(Component.text((i == 0 ? "" : "\n") + parts[i], (TextColor) parts[i + 1]));
        return c;
    }
    private static final TextColor OK = NamedTextColor.GREEN, NO = NamedTextColor.RED, GO = NamedTextColor.GOLD, SOFT = NamedTextColor.GRAY;

    /** The windows. None has more than 3 buttons. */
    void open(Player p, Thing t) {
        switch (t.kind) {
            case BOX -> {
                int on = 0;
                for (Thing l : t.lamps) if (l.lit) on++;
                int burn = houses.burning(t);
                String first = t.power ? "There is power" : "No power", second = t.power ? null : t.why;
                Component c = second == null ? text(first, OK) : text(first, NO, second, GO);
                c = c.append(Component.text("\n" + (t.lamps.isEmpty() ? "There is no lamp yet" : (t.power ? burn : on) + " of " + lamps(t.lamps.size()) + (burn == 1 && t.power ? " is on" : " are on")), t.power ? GO : SOFT));
                if (t.power && burn > 0) c = c.append(Component.text("\nOne coal lasts " + Math.round(Numbers.COAL / (burn * Numbers.LAMP * 60)) + " minutes", SOFT));
                window(p, "House of " + Builder.name(t.owner), c, with(p, t,
                    button(p, t, t.on ? "Turn off" : "Turn on", () -> { houses.flip(t); open(p, t); }),
                    button(p, t, "Show the area", () -> { areas.put(p, new int[]{20}); area.put(p, t); Builder.tell(p, "Everything inside the green lines gets power", true); })));
            }
            case POLE -> {
                boolean power = houses.plant(t.id) != null;
                Object[] state = {power ? "Joined to the power station" : "It does not reach a power station", power ? OK : NO};
                List<Object> all = new ArrayList<>(List.of(state));
                if (t.small != null) all.addAll(List.of("Small transformer: " + houses.housesOf(t).size() + " of " + Numbers.HOUSES + " houses", GO));
                List<ActionButton> b = new ArrayList<>();
                if (t.small != null && grid.allowed(t.small, p)) b.add(button(p, t, "Take the transformer", () -> { if (t.small != null && grid.allowed(t.small, p)) { back(p, Items.SMALL, t.smallFree); houses.hang(t, null, false); } }));
                window(p, "Power Pole", text(all.toArray()), with(p, t, b.toArray(ActionButton[]::new)));
            }
            case TOWER, STATION -> {
                Plant plant = houses.plant(t.id);
                String no = plant == null ? "It does not reach a power station" : !plant.store.on ? "The power station is turned off" : !plant.live() ? "The power station is empty. It needs fuel" : null;
                int thick = houses.cablesOf(t, true), thin = houses.cablesOf(t, false);
                window(p, t.kind.item.name, text(no == null ? "It has power" : no, no == null ? OK : NO, t.kind == Thing.Kind.TOWER ? thick + " of " + Numbers.CABLES + " cables" : thick + " of " + Numbers.CABLES + " tower cables, " + thin + " of " + Numbers.CABLES + " pole lines", GO), with(p, t));
            }
            case LAMP -> {
                String no = t.box == null ? "There is no house box within " + (int) Numbers.AREA + " blocks" : !t.box.power ? "No power: " + t.box.why : !t.supplied ? "One house has only " + Numbers.LAMPS + " lamps" : null;
                boolean on = no == null && Houses.switchedOn(t);
                List<ActionButton> b = new ArrayList<>();
                if (t.box != null && t.box.switches.size() > 1 && grid.allowed(t.owner, p)) b.add(button(p, t, "Other switch", () -> { if (grid.allowed(t.owner, p) && houses.next(t)) { spark(p, t.listens); open(p, t); } }));
                window(p, "Lamp", text(no != null ? no : on ? "It is on" : "It is off", no != null ? NO : on ? OK : SOFT, t.listens == null ? "It has no light switch, so it is always on" : "Its light switch is " + far(t, t.listens) + " away", GO), with(p, t, b.toArray(ActionButton[]::new)));
            }
            case RAIL -> {
                Plant plant = houses.plant(t.id);
                String no = t.wire == null ? "There is no wire pole within " + (int) Numbers.WIRE + " blocks" : plant == null ? "No power poles come here from a power station" : !plant.store.on ? "The power station is turned off" : !plant.live() ? "The power station is empty. It needs fuel" : null;
                window(p, "Small Power House", text(no == null ? "The train line has power" : "It gives no power", no == null ? OK : NO, no == null ? "Its cable goes to the wire pole " + Math.round(t.wire.distance(t.out())) + " blocks away" : no, GO), with(p, t));
            }
            case SWITCH -> window(p, "Light Switch", text(t.box == null ? "There is no house box within " + (int) Numbers.AREA + " blocks" : "It is for " + lamps(count(t)), t.box == null ? NO : GO), with(p, t));
        }
    }
    private static void spark(Player p, Thing s) { ring(p, s.foot().add(0, 0.5, 0), 0.3, new Particle.DustOptions(Color.fromRGB(110, 220, 130), 1)); }

    /** These buttons, and Pick up only for the owner, friends and admins. */
    private List<ActionButton> with(Player p, Thing t, ActionButton... more) {
        List<ActionButton> all = new ArrayList<>(List.of(more));
        if (grid.allowed(t.owner, p)) all.add(take(p, t));
        return all;
    }
    private ActionButton take(Player p, Thing t) {
        return button(p, t, "Pick up", () -> {
            Houses.Cut cut = houses.cut(t);
            if (cut.houses() > 0) window(p, "Pick it up?", text("Then " + cut.houses() + (cut.houses() == 1 ? " house" : " houses") + (cut.train() ? " and the train line have no power" : cut.houses() == 1 ? " has no power" : " have no power"), NO), List.of(button(p, t, "Pick up", () -> gone(p, t))));
            else if (cut.train()) window(p, "Pick it up?", grid.nets.stream().anyMatch(PowerNet::knowsLines) ? text("Then the train line has no power", NO, "The old cable does not come back", GO) : text("Then the train line gets no power from here", NO), List.of(button(p, t, "Pick up", () -> gone(p, t))));
            else gone(p, t);
        });
    }
    private void gone(Player p, Thing t) {
            if (!grid.allowed(t.owner, p)) return;
            Set<String> before = grid.fed();
            houses.remove(t);
            back(p, t.kind.item, t.free);
            if (t.small != null) back(p, Items.SMALL, t.smallFree);
            grid.lost(p, before);
    }
    void back(Player p, Items item, boolean free) {
        if (!free) item.give(p, 1);
        Builder.tell(p, free ? item.name + " is gone. It was free, so you get nothing back" : "You picked up the " + item.name, true);
    }

    /** The world may have changed since the window was opened. */
    private ActionButton button(Player p, Thing t, String label, Runnable job) {
        return button(label, () -> { if (p.isOnline() && !houses.off && houses.all.get(t.id) == t && p.getWorld().equals(t.world) && p.getLocation().distanceSquared(t.foot()) < 24 * 24 && t.loaded() && (grid.mayUse(t.owner, p) || t.small != null && grid.allowed(t.small, p))) job.run(); });
    }
    ActionButton button(String label, Runnable job) {
        return ActionButton.builder(Component.text(label)).width(150).action(DialogAction.customClick((view, who) -> Bukkit.getScheduler().runTask(plugin, job), ClickCallback.Options.builder().uses(1).lifetime(java.time.Duration.ofMinutes(10)).build())).build();
    }
    void window(Player p, String title, Component text, List<ActionButton> buttons) {
        p.showDialog(Dialog.create(f -> f.empty()
            .base(DialogBase.builder(Component.text(title)).canCloseWithEscape(true).body(List.of(DialogBody.plainMessage(text, 300))).build())
            .type(buttons.isEmpty() ? DialogType.notice(ActionButton.builder(Component.text("Close")).build()) : DialogType.multiAction(buttons, ActionButton.builder(Component.text("Close")).build(), 2))));
    }
}
