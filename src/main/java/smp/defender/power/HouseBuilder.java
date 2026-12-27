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
    /** What a player points at with something in the hand. thing is where it would stand. */
    record Aim(Thing thing, String wrong, Houses.Plan plan, Location wire) { Aim(Thing thing, String wrong, Houses.Plan plan) { this(thing, wrong, plan, null); } }
    private final Plugin plugin;
    private final Grid grid;
    private final Houses houses;
    /** Players who look at the area of a house box, and how often they still see it. */
    private final Map<Player, int[]> areas = new HashMap<>();
    private final Map<Player, Thing> area = new HashMap<>();
    /** What a player with a cable in the hand clicked first, by its name. */
    private final Map<Player, String> first = new HashMap<>();
    /** The last hook, junction box or street box that a player placed or clicked. The next hook goes on from there, by its name. */
    private final Map<Player, String> last = new HashMap<>();

    HouseBuilder(Plugin plugin, Grid grid) { this.plugin = plugin; this.grid = grid; houses = grid.houses; }
    void forget(Player p) { areas.remove(p); area.remove(p); first.remove(p); last.remove(p); pressed.remove(p); }

    // ---- placing

    private Aim no(String wrong) { return new Aim(null, wrong, null); }
    Aim aim(Player p, Items item) {
        if (item.old()) return no(item.refused());
        if (houses.off) return no("The power for houses is turned off on this server");
        if (item.depot()) { if (houses.noDepots) return no("The train depots could not be read. An admin has to look at the log"); if (houses.resting) return no("Train depots and hooks are turned off. An admin turns them on with /power cables on"); }
        if (item.fresh()) { if (houses.noCables) return no("The new cables could not be read. An admin has to look at the log"); if (houses.resting) return no("Street Boxes and hooks are turned off. An admin turns them on with /power cables on"); }
        if (item == Items.TOWER) return tower(p);
        RayTraceResult hit = p.rayTraceBlocks(item == Items.POLE || item == Items.STREET || item.depot() && item != Items.BEACON ? 8 : item == Items.STATION ? 12 : 5, FluidCollisionMode.NEVER);
        Block b = hit == null ? null : hit.getHitBlock();
        BlockFace side = hit == null ? null : hit.getHitBlockFace();
        if (b == null || side == null) return no(null);
        Block on = b.isReplaceable() && !b.isLiquid() ? b : b.getRelative(side);
        if (item == Items.POLE) return pole(p, on);
        if (item == Items.STATION) return station(p, on);
        if (item == Items.STREET) return street(p, on);
        if (item.depot() && item != Items.BEACON) return depot(p, item, on);
        boolean lamp = Thing.Kind.of(item) == Thing.Kind.LAMP;
        boolean hook = item == Items.HOOK;
        if (hook && side == BlockFace.UP) return no("Right-click a wall or the ceiling with it");
        if (!item.fresh() && (lamp ? side != BlockFace.DOWN : side.getModY() != 0)) return no(lamp ? "Right-click the ceiling with it, from below" : "Right-click a wall with it");
        Block in = b.getRelative(side);
        Thing t = new Thing(item.fresh() ? fresh() : id(), Thing.Kind.of(item), in.getWorld(), in.getX(), in.getY(), in.getZ(), side, p.getUniqueId(), Builder.free(p), Thing.Style.of(item), along(p));
        String wrong = houses.at(in) != null ? "There is something here already" : grid.machine(b) || grid.nets.stream().anyMatch(n -> n.owns(b)) ? "It cannot hang on this" : !b.getBlockData().isFaceSturdy(side, BlockSupport.CENTER) ? "It needs a solid block to hang on" : !in.isEmpty() && (in.isLiquid() || !in.isReplaceable()) ? "There is no room for it here" : null;
        if (wrong == null && !in.isEmpty()) wrong = "There is " + in.getType().getKey().getKey().replace('_', ' ') + " in the way";
        if (wrong == null) for (PowerNet n : grid.nets) if (n.inTheWay(in) != null) wrong = n.inTheWay(in);
        if (wrong == null && t.style != null) wrong = wide(t);
        if (wrong == null && (lamp || item == Items.SWITCH)) {
            Thing box = houses.box(t);
            if (box == null) wrong = "Put a house box on a wall first, within " + (int) Numbers.AREA + " blocks";
            else if (lamp && box.lamps.size() >= Numbers.LAMPS) wrong = "This house has " + Numbers.LAMPS + " lamps already";
        }
        if (wrong == null && item == Items.BEACON && houses.near(t) == null) wrong = "Place the Depot Transformer first, within " + (int) Numbers.BEACON + " blocks";
        return new Aim(t, wrong, wrong == null && item.fresh() ? chain(p, t) : null);
    }
    /** Does this player look more along z than along x? */
    private static boolean along(Player p) { org.bukkit.util.Vector v = p.getEyeLocation().getDirection(); return Math.abs(v.getZ()) > Math.abs(v.getX()); }
    /** What is in the way of a modern lamp, or null. */
    private String wide(Thing t) {
        for (Machine.Pos c : t.cells) {
            Block k = t.world.getBlockAt(c.x(), c.y(), c.z());
            if (houses.cabled(k)) return CABLE;
            if (t.main(k)) continue;
            Thing o = houses.at(k);
            if (o != null || !k.isEmpty()) return (t.style == Thing.Style.RING ? "It needs 3 x 3 free blocks under the ceiling" : "It needs 3 free blocks in one line") + ". In the way at " + c.x() + " " + c.y() + " " + c.z() + ": " + (o != null ? o.item().name : k.getType().getKey().getKey().replace('_', ' '));
            for (PowerNet n : grid.nets) { String no = n.inTheWay(k); if (no != null) return no; }
            if (t.style == Thing.Style.LINE && !k.getRelative(0, 1, 0).getBlockData().isFaceSturdy(BlockFace.DOWN, BlockSupport.CENTER)) return "It needs 3 blocks of ceiling in one line";
        }
        return null;
    }
    /** The three big things of a train depot, with their front to the player. */
    private Aim depot(Player p, Items item, Block b) {
        Thing t = new Thing(fresh(), Thing.Kind.of(item), b.getWorld(), b.getX(), b.getY(), b.getZ(), facing(p), p.getUniqueId(), Builder.free(p));
        boolean gate = t.kind == Thing.Kind.DEPOT;
        String size = gate ? "It needs 9 x 6 blocks of flat ground, 7 high" : t.kind == Thing.Kind.RACK ? "It needs 5 x 2 blocks of room, 5 high" : "It needs 9 x 3 blocks of room, 5 high";
        String wrong = t.y + 8 > t.world.getMaxHeight() ? "Too high" : room(t, size);
        if (wrong == null) for (Machine.Pos c : t.ground()) {
            Block k = t.world.getBlockAt(c.x(), c.y(), c.z());
            if (!k.isEmpty() && (k.isLiquid() || !k.isReplaceable())) wrong = size + ". In the way at " + c.x() + " " + c.y() + " " + c.z() + ": " + k.getType().getKey().getKey().replace('_', ' ');
            else if (k.getRelative(0, -1, 0).isPassable()) wrong = size + ". There is a hole at " + c.x() + " " + (c.y() - 1) + " " + c.z();
            // The fence is closed, so nobody may be inside.
            else if (!t.world.getNearbyEntities(BoundingBox.of(k), e -> e instanceof org.bukkit.entity.LivingEntity).isEmpty()) wrong = "Someone is standing there";
            if (wrong != null) break;
        }
        if (wrong != null) return new Aim(t, wrong, null);
        // It goes on from the last hook, when that can be.
        if (!gate) return new Aim(t, null, chain(p, t));
        if (grid.nets.isEmpty()) return new Aim(t, "There is no railway on this server that uses power", null);
        PowerNet.Hook hook = null;
        PowerNet of = null;
        for (PowerNet n : grid.nets) if (hook == null) { hook = houses.wire(n, t); of = n; }
        if (hook == null) return new Aim(t, "No wire pole of yours within " + (int) Numbers.WIRE + " blocks. Its front has to look to the track", null);
        if (of.knowsLines()) { Set<String> line = of.line(hook); for (Thing r : houses.feeders()) if (r.kind == Thing.Kind.DEPOT && OldCables.meet(line, r.tracks) && r.wire != null) wrong = "This line has a train depot already, at " + r.x + " " + r.y + " " + r.z; }
        if (wrong == null) wrong = houses.between(t.out(), hook.at(), false, false);
        return new Aim(t, wrong, houses.plan(new Houses.Node(t), false), hook.at());
    }
    /** A new hook or junction box goes on from the last one. Why it does not is only said, because it can still hang there alone. */
    private Houses.Plan chain(Player p, Thing t) {
        Thing from = from(p);
        if (from == null) return new Houses.Plan(List.of(), null, true, null);
        String no = houses.low(from, t);
        return no != null ? new Houses.Plan(List.of(), no, false, null) : new Houses.Plan(List.of(new Houses.Node(from)), null, false, houses.plant(from.id));
    }
    private Thing from(Player p) {
        Thing t = last.containsKey(p) ? houses.all.get(last.get(p)) : null;
        return t != null && t.world.equals(p.getWorld()) && t.foot().distanceSquared(p.getLocation()) < 40 * 40 ? t : null;
    }
    /** A click on something with a hook or a junction box in the hand: the next one goes on from here. */
    void start(Player p, Thing t) {
        if (!grid.allowed(t.owner, p)) { Builder.tell(p, "This belongs to " + Builder.name(t.owner), false); return; }
        last.put(p, t.id);
        p.playSound(p, Sound.BLOCK_COPPER_PLACE, SoundCategory.BLOCKS, 0.5f, 1.2f);
        Builder.tell(p, "The cable starts here. Now place the next hook, at most " + (int) Numbers.HOOKS + " blocks away", true);
    }
    private static String fresh() { return Houses.NEW + id().substring(1); }
    private static String id() { return UUID.randomUUID().toString().substring(0, 13); }

    private Aim pole(Player p, Block b) {
        Thing t = new Thing(id(), Thing.Kind.POLE, b.getWorld(), b.getX(), b.getY(), b.getZ(), BlockFace.UP, p.getUniqueId(), Builder.free(p));
        String wrong = null;
        if (t.y + 9 > t.world.getMaxHeight()) wrong = "Too high";
        else if (b.getRelative(0, -1, 0).isPassable()) wrong = "It needs ground under it";
        else for (int i = 0; i < Thing.HIGH && wrong == null; i++) {
            Block k = t.block(i);
            for (PowerNet n : grid.nets) if (wrong == null) wrong = n.inTheWay(k);
            if (wrong == null && houses.cabled(k)) wrong = CABLE;
            if (wrong == null && (grid.machine(k) || !k.isEmpty() && (k.isLiquid() || !k.isReplaceable()))) wrong = "A pole is 9 blocks high. In the way: " + (grid.machine(k) ? "a power machine" : k.getType().getKey().getKey().replace('_', ' ')) + " at height " + k.getY();
        }
        if (wrong == null && !t.world.getNearbyEntities(new BoundingBox(t.x, t.y, t.z, t.x + 1, t.y + Thing.HIGH, t.z + 1), e -> e instanceof org.bukkit.entity.LivingEntity).isEmpty()) wrong = "Someone is standing there";
        if (wrong == null) for (Thing k : houses.all.values()) if (k.kind == Thing.Kind.POLE && k.world.equals(t.world) && Math.hypot(k.x - t.x, k.z - t.z) < 3 && Math.abs(k.y - t.y) < 9) { wrong = "Too close to the next pole"; break; }
        if (wrong != null) return new Aim(t, wrong, null);
        Houses.Plan plan = houses.plan(new Houses.Node(t), false);
        // Street boxes beside it that wait for a pole.
        if (plan.wrong() == null) { List<Houses.Node> to = new ArrayList<>(plan.to()); for (Houses.Node n : houses.without(t)) if (to.size() < Numbers.CABLES) to.add(n); if (to.size() > plan.to().size()) plan = new Houses.Plan(to, null, false, plan.plant()); }
        return new Aim(t, plan.wrong(), plan);
    }

    static final String CABLE = "A cable goes through here. Take it off first";
    /** What stops one of the big things here, or null. */
    private String room(Thing t, String size) {
        if (!t.loaded()) return "Too far away";
        for (Machine.Pos c : t.cells) {
            Block k = t.world.getBlockAt(c.x(), c.y(), c.z());
            for (PowerNet n : grid.nets) { String no = n.inTheWay(k); if (no != null) return no; }
            if (houses.cabled(k)) return CABLE;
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
        if (wrong != null) return new Aim(t, wrong, null);
        Houses.Plan plan = houses.plan(new Houses.Node(t), false);
        return new Aim(t, plan.wrong(), plan);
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
        if (wrong != null) return new Aim(t, wrong, null);
        Houses.Plan plan = houses.plan(new Houses.Node(t), false);
        return new Aim(t, plan.wrong(), plan);
    }
    private static BlockFace facing(Player p) { return new BlockFace[]{BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST}[Math.floorMod(Math.round(p.getYaw() / 90), 4)]; }

    /** A green box, 2 wide, with its doors to the player. */
    private Aim street(Player p, Block b) {
        Thing t = new Thing(fresh(), Thing.Kind.STREET, b.getWorld(), b.getX(), b.getY(), b.getZ(), facing(p), p.getUniqueId(), Builder.free(p));
        String wrong = t.y + 2 > t.world.getMaxHeight() ? "Too high" : room(t, "It needs 2 blocks of room, 2 high");
        for (int side = 0; side < 2 && wrong == null; side++) { Machine.Pos c = t.cell(side, -1, 0); if (t.world.getBlockAt(c.x(), c.y(), c.z()).isPassable()) wrong = "It needs ground under it"; }
        if (wrong != null) return new Aim(t, wrong, null);
        Houses.Beside pole = houses.beside(t);
        return new Aim(t, pole.wrong(), pole.pole() == null ? null : new Houses.Plan(List.of(new Houses.Node(pole.pole())), null, false, houses.plant(pole.pole().id)));
    }

    // ---- cables that the player joins

    /** The name of the thing that was clicked, or null. */
    private static String name(Thing t, Machine m) { return t != null ? Houses.ends(t) ? t.id : null : m != null && m.kind.gives() ? "m" + m.id : null; }
    /** The switch where the wire of this player starts, or null. */
    private Thing begun(Player p) { Thing s = first.containsKey(p) ? houses.all.get(first.get(p)) : null; return s != null && s.kind == Thing.Kind.SWITCH ? s : null; }
    /** The wire from a light switch to its lamps. Nobody sees it, and the switch stays the start for one lamp after the other. */
    private boolean lead(Player p, Thing t) {
        Thing s = begun(p);
        boolean lamp = t != null && t.kind == Thing.Kind.LAMP;
        if (!lamp && (t == null || t.kind != Thing.Kind.SWITCH)) { if (s != null) first.remove(p); return false; }
        if (houses.off) { Builder.tell(p, aim(p, Items.HOOK).wrong, false); return true; }
        if (!grid.allowed(t.owner, p)) { Builder.tell(p, "This belongs to " + Builder.name(t.owner), false); return true; }
        if (!lamp) {
            // The game goes on clicking while the button is held.
            if (again(p, t)) return true;
            if (t == s) { first.remove(p); Builder.tell(p, "Done. This switch is for " + lamps(s.lamps.size()), true); return true; }
            first.put(p, t.id);
            p.playSound(p, Sound.BLOCK_COPPER_PLACE, SoundCategory.BLOCKS, 0.5f, 1.2f);
            Builder.tell(p, "This is the switch. Now click its lamps, one after the other", true);
            return true;
        }
        if (s == null) { Builder.tell(p, "Click the light switch first, then this lamp", false); return true; }
        if (again(p, t)) return true;
        if (!grid.allowed(s.owner, p)) { first.remove(p); Builder.tell(p, "The switch belongs to " + Builder.name(s.owner), false); return true; }
        boolean off = t.listens == s;
        String no = off ? null : houses.wire(s, t);
        if (no != null) { Builder.tell(p, no, false); return true; }
        houses.wired(t, off ? null : s);
        p.playSound(p, off ? Sound.BLOCK_COPPER_BREAK : Sound.BLOCK_COPPER_PLACE, SoundCategory.BLOCKS, 0.7f, 1);
        Builder.tell(p, off ? "The wire is gone. This lamp is always on now" : "Joined. This switch is for " + lamps(s.lamps.size()) + " now", true);
        return true;
    }
    private record Press(String id, int tick) {}
    private final Map<Player, Press> pressed = new HashMap<>();
    private boolean again(Player p, Thing t) { Press was = pressed.put(p, new Press(t.id, Bukkit.getCurrentTick())); return was != null && was.id.equals(t.id) && Bukkit.getCurrentTick() - was.tick < 8; }
    /** With a Cable Connector in the hand: which lamps belong to the switch. Only this player sees it. */
    private boolean showLead(Player p, Thing t) {
        Thing s = begun(p), at = s != null ? s : t == null ? null : t.kind == Thing.Kind.SWITCH ? t : t.kind == Thing.Kind.LAMP ? t.listens : null;
        boolean lamp = t != null && t.kind == Thing.Kind.LAMP;
        if (at != null && at.world.equals(p.getWorld())) {
            Particle.DustOptions dust = new Particle.DustOptions(Color.fromRGB(90, 200, 255), 0.8f);
            Location from = middle(at), me = p.getLocation();
            ring(p, from, 0.25, dust);
            for (Thing l : at.lamps) {
                Location to = middle(l);
                if (to.distanceSquared(me) > 24 * 24) continue;
                // At most 12 dots for one lamp, because a switch may have 40.
                Vector way = to.toVector().subtract(from.toVector());
                double n = Math.clamp(Math.ceil(way.length() / 0.5), 2, 12);
                for (int i = 1; i <= n; i++) dot(p, from.clone().add(way.clone().multiply(i / n)), dust);
            }
        }
        if (s == null && !lamp && (t == null || t.kind != Thing.Kind.SWITCH)) return false;
        String mine = t == null || grid.allowed(t.owner, p) ? null : "This belongs to " + Builder.name(t.owner), no = mine != null ? mine : s != null && lamp && t.listens != s ? houses.wire(s, t) : null;
        if (houses.off) Builder.tell(p, aim(p, Items.HOOK).wrong, false);
        else if (no != null) Builder.tell(p, no, false);
        else if (s == null) Builder.tell(p, !lamp ? "Right-click: start at this switch. It is for " + lamps(t.lamps.size()) : t.listens == null ? "It has no switch. Click a light switch first, then this lamp" : "Its switch is " + far(t, t.listens) + " away. Click a switch first to change it", true);
        else if (lamp) Builder.tell(p, t.listens == s ? "Right-click: take the wire off" : t.listens != null ? "Right-click: join it. It leaves its old switch" : "Right-click: join it with the switch", t.listens != s);
        else Builder.tell(p, t == s ? "This is the start. Right-click: done" : t != null && t.kind == Thing.Kind.SWITCH ? "Right-click: go on with this switch" : "Now click the lamps. Click the switch again when you are done", true);
        return true;
    }
    private static Location middle(Thing t) { return t.shape().getCenter().toLocation(t.world); }
    /** One click with the Cable Connector in the hand: the first end, or the second one. */
    void cable(Player p, Items item, Thing t, Machine m) {
        if (p.getGameMode() == GameMode.ADVENTURE) return;
        if (lead(p, t)) return;
        if (houses.off || houses.noCables || houses.resting) { Builder.tell(p, aim(p, Items.HOOK).wrong, false); return; }
        String to = name(t, m), from = first.get(p);
        if (to == null) { Builder.tell(p, "A cable goes to a pole, a Street Box, a hook, a junction box, a house box or something of a train depot", false); return; }
        if (!grid.allowed(houses.ownerOf(to), p)) { Builder.tell(p, "This belongs to " + Builder.name(houses.ownerOf(to)), false); return; }
        if (from != null && houses.ownerOf(from) == null) from = null;
        if (from == null || from.equals(to)) {
            if (from != null) { first.remove(p); Builder.tell(p, "Start again: click the first end", true); return; }
            first.put(p, to);
            p.playSound(p, Sound.BLOCK_COPPER_PLACE, SoundCategory.BLOCKS, 0.5f, 1.2f);
            Builder.tell(p, "That is the start. Now click the end", true);
            return;
        }
        Houses.Tie k = houses.tie(from, to);
        if (k.wrong() == null && !grid.allowed(houses.ownerOf(from), p)) { first.remove(p); Builder.tell(p, "The start belongs to " + Builder.name(houses.ownerOf(from)), false); return; }
        if (k.wrong() != null) { Builder.tell(p, k.wrong(), false); return; }
        first.remove(p);
        Set<String> before = grid.fed();
        if (k.off()) houses.part(k); else houses.join(k);
        // The next hook goes on from here.
        if (!k.off() && t != null && (t.kind == Thing.Kind.HOOK || t.kind == Thing.Kind.JUNCTION)) last.put(p, t.id);
        p.playSound(p, k.off() ? Sound.BLOCK_COPPER_BREAK : Sound.BLOCK_COPPER_PLACE, SoundCategory.BLOCKS, 0.7f, 1);
        Builder.tell(p, k.off() ? "The cable is gone" : "Joined" + (power(to) || power(from) ? ". There is power" : ". No power station yet"), true);
        grid.lost(p, before);
    }
    private boolean power(String id) { Thing t = houses.all.get(id); return t != null && t.kind == Thing.Kind.BOX ? t.link != null && houses.root(t.link) != null && houses.plantOf(t) != null : houses.plant(id) != null; }
    /** Twice a second with a cable in the hand: what the next click would do. */
    private void showCable(Player p) {
        holds.add(p);
        String from = first.get(p);
        RayTraceResult hit = p.rayTraceBlocks(5, FluidCollisionMode.NEVER);
        Block b = hit == null ? null : hit.getHitBlock();
        Thing t = b == null || hit.getHitBlockFace() == null ? null : houses.hit(p, b, hit.getHitBlockFace());
        if (showLead(p, t)) return;
        if (houses.off || houses.noCables || houses.resting) { Builder.tell(p, aim(p, Items.HOOK).wrong, false); return; }
        if (from != null && houses.ownerOf(from) == null) { first.remove(p); from = null; }
        String to = name(t, b == null || t != null ? null : grid.at(b));
        if (from == null) { if (to == null) Builder.tell(p, "Click the start of the cable", true); else Builder.tell(p, "Right-click: start here", true); return; }
        if (to == null || to.equals(from)) { Builder.tell(p, to == null ? "Now click the end. Click the start again to stop" : "This is the start. Now click the end", true); return; }
        Houses.Tie k = houses.tie(from, to);
        Builder.tell(p, k.wrong() != null ? k.wrong() : k.off() ? "They are joined. Right-click: take the cable off" : "Right-click: join them. " + Math.round(k.far()) + " blocks", k.wrong() == null && !k.off());
    }

    void place(Player p, Items item, ItemStack held) {
        if (item.cable()) { Builder.tell(p, begun(p) != null ? "Now click a lamp. Click the switch again when you are done" : "Click a pole, a Street Box, a hook, a junction box, a house box or a light switch with it", false); return; }
        Aim a = aim(p, item);
        if (a.wrong != null || a.thing == null) { Builder.tell(p, a.wrong != null ? a.wrong : item == Items.TOWER ? "Right-click the ground or the water with it" : Thing.Kind.of(item) != null && Thing.Kind.of(item).stands() ? "Right-click the ground with it" : Thing.Kind.of(item) == Thing.Kind.LAMP ? "Right-click the ceiling with it" : "Right-click a wall with it", false); return; }
        boolean free = Builder.free(p);
        houses.add(a.thing, a.plan == null ? List.of() : a.plan.to());
        if (item.fresh()) last.put(p, a.thing.id);
        if (!free) held.subtract();
        p.playSound(p, Thing.Kind.of(item).stands() ? Sound.BLOCK_ANVIL_PLACE : Sound.BLOCK_WOOD_PLACE, SoundCategory.BLOCKS, 0.4f, 1.1f);
        Thing t = a.thing;
        switch (t.kind) {
            case POLE -> Builder.tell(p, a.plan.alone() ? "The first pole. Go on to the power station or to the house" : houses.plant(t.id) != null ? "This pole has power" : "Joined. The line does not reach a power station yet", true);
            case TOWER -> Builder.tell(p, a.plan.alone() ? "The first tower. Go on to the big transformer or to a substation" : houses.plant(t.id) != null ? "This tower has power" : "Joined. The line does not reach a power station yet", true);
            case STATION -> Builder.tell(p, houses.plant(t.id) != null ? "The substation has power. Now place normal poles" : "The substation stands. Now bring power towers to it", true);
            case BOX -> Builder.tell(p, "Now join it: take a Cable Connector, click the last hook or the Street Box, then this box", true);
            case HOOK, JUNCTION -> Builder.tell(p, houses.plant(t.id) != null ? "It has power" : a.plan.to().isEmpty() ? a.plan.wrong() != null ? "It hangs, but without a cable. " + a.plan.wrong() : t.kind == Thing.Kind.HOOK ? "The first hook. The next one may be " + (int) Numbers.HOOKS + " blocks away" : "Now bring a cable to it" : "Joined. The line does not reach a power station yet", true);
            case STREET -> Builder.tell(p, "Street Box " + t.number + (houses.plant(t.id) != null ? " has power. " : " stands. Its pole does not reach a power station yet. ") + "Now place Cable Hooks up to the house", true);
            case DEPOT -> {
                Plant plant = houses.plant(t.id);
                Builder.say(p, plant != null ? "The Depot Transformer has a power station. Now place a battery and join it with Cable Hooks: click the transformer with a hook first" : "Now bring Power Towers or Power Poles to it, from the big transformer", plant != null);
                if (t.wire == null) Builder.say(p, "The small power house gives power to this line until then", true);
            }
            case RACK, PANEL -> Builder.tell(p, houses.depotOf(t) != null ? "It hangs on the Depot Transformer" : "Now join it: place Cable Hooks from the Depot Transformer, then take a Cable Connector", true);
            case BEACON -> Builder.tell(p, "It is on while the trains drive with the battery", true);
            case LAMP -> Builder.tell(p, t.box != null && !t.box.power ? "No power: " + t.box.why : "It is always on. For a switch: take a Cable Connector, click the switch, then this lamp", true);
            case SWITCH -> Builder.tell(p, "Now take a Cable Connector: click this switch, then its lamps", true);
        }
    }
    private static String lamps(int n) { return n == 1 ? "1 lamp" : n + " lamps"; }
    private static String far(Thing a, Thing b) { long d = Math.max(1, Math.round(a.foot().distance(b.foot()))); return d + (d == 1 ? " block" : " blocks"); }

    /** Twice a second, for a player with one of these in the hand. */
    void show(Player p, Items item) {
        if (item.cable()) { showCable(p); return; }
        Aim a = aim(p, item);
        Particle.DustOptions dust = new Particle.DustOptions(a.wrong == null ? Color.fromRGB(248, 196, 60) : Color.fromRGB(230, 50, 40), 1);
        String ok = "Right-click: place it here";
        if (a.thing == null) { if (a.wrong != null) Builder.tell(p, a.wrong, false); return; }
        if (a.thing.kind == Thing.Kind.POLE) {
            Location foot = a.thing.foot();
            for (double y = 0; y <= 8.5; y += 0.5) dot(p, foot.clone().add(0, y, 0), dust);
            if (a.plan != null) {
                for (Houses.Node n : a.plan.to()) if (n.kind() != Thing.Kind.STREET) line(p, n.at(), a.thing.hook(), dust);
                if (a.plan.alone()) ok = "Right-click: the first pole of a new line";
                else if (!a.plan.to().isEmpty()) ok = a.plan.to().getFirst().kind() == Thing.Kind.STREET ? "Right-click: place it. The Street Box joins it" : "Right-click: place it. The cable is " + Math.round(a.plan.to().getFirst().at().distance(a.thing.hook())) + " of " + (int) Numbers.POLES + " blocks long" + (a.plan.plant() == null ? ". No power station yet" : "");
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
        } else if (a.thing.kind == Thing.Kind.STATION || a.thing.kind.depot() && a.thing.kind.stands()) {
            BoundingBox s = null;
            for (Machine.Pos c : a.thing.cells) { BoundingBox k = new BoundingBox(c.x(), c.y(), c.z(), c.x() + 1, c.y() + 1, c.z() + 1); s = s == null ? k : s.union(k); }
            for (double t = 0; t <= 1; t += 0.125) for (double u : new double[]{0, 1}) for (double v : new double[]{0, 1}) {
                dot(p, new Location(a.thing.world, s.getMinX() + t * s.getWidthX(), s.getMinY() + u * s.getHeight(), s.getMinZ() + v * s.getWidthZ()), dust);
                dot(p, new Location(a.thing.world, s.getMinX() + u * s.getWidthX(), s.getMinY() + v * s.getHeight(), s.getMinZ() + t * s.getWidthZ()), dust);
                dot(p, new Location(a.thing.world, s.getMinX() + u * s.getWidthX(), s.getMinY() + t * s.getHeight(), s.getMinZ() + v * s.getWidthZ()), dust);
            }
            if (a.wire != null) { line(p, a.thing.out(), a.wire, dust); ring(p, a.wire, 0.5, dust); ok = "Right-click: place it. It joins the wire pole " + Math.round(a.wire.distance(a.thing.out())) + " blocks away" + (a.plan.to().isEmpty() ? ". Then bring power poles to it" : ""); }
            if (a.thing.kind.soft()) {
                if (a.wrong == null) ok = a.plan.to().isEmpty() ? a.plan.wrong() != null ? "Without a cable: " + a.plan.wrong() : "Right-click: place it here. Then bring a cable with hooks to it" : "Right-click: place it here. The cable goes on to it";
                if (a.wrong == null) for (Houses.Node n : a.plan.to()) { List<Location> way = shape(houses.all.get(n.id()), a.thing); for (int i = 1; i < way.size(); i++) straight(p, way.get(i - 1), way.get(i), dust); }
            } else if (a.plan != null && a.wrong == null) for (Houses.Node n : a.plan.to()) if (n.kind() == Thing.Kind.TOWER) thick(p, n.high(), a.thing.high(), dust); else line(p, n.at(), a.thing.hook(), dust);
            if (a.thing.kind == Thing.Kind.STATION && a.plan != null) ok = "Right-click: place it here. " + (a.plan.to().isEmpty() ? "Then bring power towers to it" : a.plan.to().size() == 1 ? "1 cable joins it" : a.plan.to().size() + " cables join it");
        } else {
            BoundingBox s = a.thing.kind == Thing.Kind.STREET ? null : a.thing.shape();
            if (s == null) for (Machine.Pos c : a.thing.cells) { BoundingBox k = new BoundingBox(c.x(), c.y(), c.z(), c.x() + 1, c.y() + 1, c.z() + 1); s = s == null ? k : s.union(k); }
            for (double x : new double[]{s.getMinX(), s.getMaxX()}) for (double y : new double[]{s.getMinY(), s.getMaxY()}) for (double z : new double[]{s.getMinZ(), s.getMaxZ()}) dot(p, new Location(a.thing.world, x, y, z), dust);
            if (a.thing.style == Thing.Style.LINE) ok = "Right-click: place it along the way you look";
            if (a.thing.kind == Thing.Kind.BOX) ok = "Right-click: place it here. Then join it with a Cable Connector";
            if (a.thing.kind == Thing.Kind.STREET && a.plan != null) { Thing pole = houses.all.get(a.plan.to().getFirst().id()); for (Location[] l : a.thing.down(pole)) straight(p, l[0], l[1], dust); ok = "Right-click: place it here. The cable comes down from this pole"; }
            else if (a.wrong == null && a.plan != null) {
                if (a.plan.to().isEmpty()) ok = a.plan.wrong() != null ? "No cable: " + a.plan.wrong() : "Right-click: place it. Click a Street Box first, and the cable starts there";
                else {
                    List<Location> way = shape(houses.all.get(a.plan.to().getFirst().id()), a.thing);
                    for (int i = 1; i < way.size(); i++) straight(p, way.get(i - 1), way.get(i), dust);
                    ok = "Right-click: place it. The cable is " + Math.max(1, Math.round(way.getFirst().distance(way.getLast()))) + " of " + (int) Numbers.HOOKS + " blocks long";
                }
            }
        }
        Builder.tell(p, a.wrong == null ? ok : a.wrong, a.wrong == null);
    }
    /** How the next cable would lie. The look for a way over the walls is only done again when the place is another one. */
    private List<Location> shape(Thing from, Thing to) {
        Houses.Way w = houses.way(from, to);
        String key = from.id + to.x + " " + to.y + " " + to.z + to.face + to.kind + w.place();
        if (!key.equals(shapeOf) || Bukkit.getCurrentTick() - shapeAt > 60) { shapeOf = key; shapeAt = Bukkit.getCurrentTick(); shape = houses.look(from, to, w).points; }
        return shape;
    }
    private String shapeOf;
    private int shapeAt;
    private List<Location> shape;
    private static void dot(Player p, Location l, Particle.DustOptions d) { p.spawnParticle(Particle.DUST, l, 1, 0, 0, 0, 0, d); }
    private static void ring(Player p, Location l, double r, Particle.DustOptions d) { for (int i = 0; i < 12; i++) dot(p, l.clone().add(Math.cos(i * Math.PI / 6) * r, 0, Math.sin(i * Math.PI / 6) * r), d); }
    private static void line(Player p, Location a, Location b, Particle.DustOptions d) {
        Vector way = b.toVector().subtract(a.toVector());
        double l = way.length();
        for (double t = 0; t <= 1; t += 0.6 / l) dot(p, a.clone().add(way.clone().multiply(t)).add(0, Lines.hang(l, t), 0), d);
    }

    private static void straight(Player p, Location a, Location b, Particle.DustOptions d) {
        Vector way = b.toVector().subtract(a.toVector());
        double l = way.length();
        for (double t = 0; t <= l; t += 0.4) dot(p, a.clone().add(way.clone().multiply(t / Math.max(0.01, l))), d);
    }

    /** Also seen from far away. */
    private static void thick(Player p, Location a, Location b, Particle.DustOptions d) {
        Vector way = b.toVector().subtract(a.toVector());
        double l = way.length();
        for (double t = 0; t <= 1; t += 1.2 / l) p.spawnParticle(Particle.DUST, a.clone().add(way.clone().multiply(t)).add(0, -4 * Lines.heavy(l) * t * (1 - t), 0), 1, 0, 0, 0, 0, d, true);
    }

    /** Picks up a machine, see Builder. */
    java.util.function.BiConsumer<Player, Machine> pick;
    private final Set<Player> holds = new HashSet<>();
    /** The edges of what a house box supplies, for ten seconds. */
    void tick() {
        // Whoever put the Cable Connector away starts again.
        if (!holds.isEmpty()) holds.removeIf(p -> { Items held = p.isOnline() ? Items.of(p.getInventory().getItemInMainHand()) : null; if (held != null && held.cable()) return false; first.remove(p); return true; });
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
        if (t.lamps.isEmpty()) { Builder.tell(p, "It has no lamp. Take a Cable Connector: click this switch, then its lamps", false); return; }
        for (Thing l : t.lamps) if (l.box != null && l.box.power) return;
        Thing box = t.lamps.getFirst().box;
        Builder.tell(p, box == null ? "There is no house box within " + (int) Numbers.AREA + " blocks" : "No power: " + box.why, false);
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
                int burn = Houses.burning(t), from = houses.placeOf(t);
                Thing street = t.link == null ? null : houses.root(t.link);
                Component c = t.power ? text("There is power", OK, "Now: " + Houses.watts(Houses.watts(t)), GO) : text("No power", NO, t.why, GO);
                c = c.append(text("\n" + (t.lamps.isEmpty() ? "There is no lamp yet" : (t.power ? burn : 0) + " of " + lamps(t.lamps.size()) + (burn == 1 && t.power ? " is on" : " are on")), t.power ? GO : SOFT));
                if (t.guests > 0) c = c.append(text("\nLifts and other things: " + Houses.watts(1000 * t.guests), GO));
                c = c.append(text("\nToday: " + Houses.kwh(houses.today(t)), SOFT, "Since you built it: " + Houses.kwh(t.total), SOFT));
                if (street != null) c = c.append(text("\nFrom Street Box " + street.number + ", cable " + from, SOFT));
                window(p, "House of " + Builder.name(t.owner), c, with(p, t,
                    button(p, t, t.on ? "Turn off" : "Turn on", () -> { houses.flip(t); open(p, t); }),
                    button(p, t, "Show the area", () -> { areas.put(p, new int[]{20}); area.put(p, t); Builder.tell(p, "Everything inside the green lines gets power", true); })));
            }
            case POLE -> {
                boolean power = houses.plant(t.id) != null;
                Object[] state = {power ? "Joined to the power station" : "It does not reach a power station", power ? OK : NO};
                List<Object> all = new ArrayList<>(List.of(state));
                if (t.small != null) all.addAll(List.of("Its small transformer gives no power to houses any more. Place a Street Box beside this pole", GO));
                List<ActionButton> b = new ArrayList<>();
                if (t.small != null && grid.allowed(t.small, p)) b.add(button(p, t, "Take the transformer", () -> { if (t.small != null && grid.allowed(t.small, p)) { back(p, Items.SMALL, t.smallFree); houses.unhang(t); } }));
                window(p, "Power Pole", text(all.toArray()), with(p, t, b.toArray(ActionButton[]::new)));
            }
            case TOWER, STATION -> {
                Plant plant = houses.plant(t.id);
                String no = plant == null ? "It does not reach a power station" : plant.dark() != null ? plant.dark() : !plant.live() ? "The power station is empty. It needs fuel" : null;
                int thick = houses.cablesOf(t, true), thin = houses.cablesOf(t, false);
                window(p, t.kind.item.name, text(no == null ? "It has power" : no, no == null ? OK : NO, t.kind == Thing.Kind.TOWER ? thick + " of " + Numbers.CABLES + " cables" : thick + " of " + Numbers.CABLES + " tower cables, " + thin + " of " + Numbers.CABLES + " pole lines", GO), with(p, t));
            }
            case HOOK, JUNCTION, STREET -> {
                Plant plant = houses.plant(t.id);
                String no = plant == null ? "It does not reach a power station" : plant.dark() != null ? plant.dark() : !plant.live() ? "The power station is empty. It needs fuel" : null;
                List<Object> all = new ArrayList<>(List.of(no == null ? "It has power" : no, no == null ? OK : NO));
                if (t.kind == Thing.Kind.STREET) {
                    List<Thing> on = houses.housesOf(t);
                    for (int n = 1; n <= Numbers.HOUSES; n++) {
                        int place = n;
                        List<Thing> here = on.stream().filter(b -> houses.placeOf(b) == place).toList();
                        all.addAll(List.of("Cable " + n + ": " + (!here.isEmpty() ? String.join(", ", here.stream().map(b -> "House of " + Builder.name(b.owner) + " " + Houses.watts(Houses.watts(b))).toList()) : houses.used(t, n) ? "no house yet" : "free"), here.isEmpty() ? SOFT : GO));
                    }
                } else {
                    Thing street = houses.root(t.id);
                    all.addAll(List.of(houses.cablesOf(t, false) + " of " + Houses.most(new Houses.Node(t)) + " cables", GO, street != null ? "Cable " + houses.placeOf(t) + " of Street Box " + street.number : houses.depotOf(t) != null ? "It belongs to a train depot" : "Its cable does not come from a Street Box", street == null && houses.depotOf(t) == null ? NO : SOFT));
                }
                window(p, t.kind == Thing.Kind.STREET ? "Street Box " + t.number : t.kind.item.name, text(all.toArray()), with(p, t));
            }
            case LAMP -> {
                String no = t.box == null ? "There is no house box within " + (int) Numbers.AREA + " blocks" : !t.box.power ? "No power: " + t.box.why : !t.supplied ? "One house has only " + Numbers.LAMPS + " lamps" : null;
                boolean on = no == null && Houses.switchedOn(t);
                List<ActionButton> b = new ArrayList<>();
                if (t.listens != null && grid.allowed(t.owner, p)) b.add(button(p, t, "Take the wire off", () -> { if (grid.allowed(t.owner, p)) { if (t.listens != null) houses.wired(t, null); open(p, t); } }));
                if (t.listens != null) spark(p, t.listens);
                window(p, t.style == null ? "Lamp" : t.item().name, text(no != null ? no : on ? "It is on" : "It is off", no != null ? NO : on ? OK : SOFT, t.listens == null ? "It has no wire to a light switch, so it is always on" : "Its light switch is " + far(t, t.listens) + " away", GO, "Another switch: take a Cable Connector, click the switch, then this lamp", SOFT), with(p, t, b.toArray(ActionButton[]::new)));
            }
            case RAIL -> {
                Plant plant = houses.plant(t.id);
                String no = t.idle ? "A train depot gives power to this line now. You can pick this one up" : t.wire == null ? "There is no wire pole within " + (int) Numbers.WIRE + " blocks" : plant == null ? "No power poles come here from a power station" : plant.dark() != null ? plant.dark() : !plant.live() ? "The power station is empty. It needs fuel" : null;
                window(p, "Small Power House", text(no == null ? "The train line has power" : t.idle ? "It is not needed any more" : "It gives no power", no == null || t.idle ? OK : NO, no == null ? "Its cable goes to the wire pole " + Math.round(t.wire.distance(t.out())) + " blocks away" : no, GO, t.idle ? "You get its materials back" : "It is not made any more. A Depot Transformer takes its place", SOFT), with(p, t));
            }
            case DEPOT -> {
                Depot d = houses.depotOf(t);
                String no = t.wire == null ? "There is no wire pole within " + (int) Numbers.WIRE + " blocks" : d.why();
                window(p, t.kind.item.name, text(no != null ? "It gives no power" : d.battery() ? "The trains drive with the battery" : "The train line has power", no != null ? NO : d.battery() ? GO : OK, no != null ? big(no) : "Its cable goes to the wire pole " + Math.round(t.wire.distance(t.out())) + " blocks away", GO, houses.cablesOf(t, true) + " of " + Numbers.CABLES + " tower cables, " + houses.cablesOf(t, false) + " of " + Numbers.CABLES + " pole lines", SOFT, battery(d), d.racks.isEmpty() ? NO : SOFT), with(p, t));
            }
            case RACK -> {
                Depot d = houses.depotOf(t);
                window(p, t.kind.item.name, d == null ? text("No cable comes here from a Depot Transformer", NO, "It keeps what is in it", SOFT) : text(battery(d), GO, d.battery() ? "The trains use it now" : d.charge() >= d.full() - 0.5 ? "It is full" : !d.mains() ? "It is empty, and there is no power to fill it" : d.plant.stored() < Numbers.STORE * Numbers.CHARGE_FROM ? "It fills when the power station has " + (int) (100 * Numbers.CHARGE_FROM) + " % in its store" : "It is filling", d.battery() ? NO : OK), with(p, t));
            }
            case PANEL -> room(p, t);
            case BEACON -> window(p, t.kind.item.name, text(t.dock == null ? "There is no Depot Transformer within " + (int) Numbers.BEACON + " blocks" : t.dock.battery() ? "On: the trains drive with the battery, " + Depot.time(t.dock.minutes()) + " are left" : "Off: the trains do not use the battery", t.dock == null || t.dock.battery() ? NO : OK), with(p, t));
            case SWITCH -> window(p, "Light Switch", text(t.lamps.isEmpty() ? "It has no lamp" : "It is for " + lamps(t.lamps.size()), t.lamps.isEmpty() ? NO : GO, "Add or remove lamps: take a Cable Connector, click this switch, then the lamps", SOFT), with(p, t));
        }
    }
    private static String big(String s) { return Character.toUpperCase(s.charAt(0)) + s.substring(1); }
    private static String battery(Depot d) { return d.racks.isEmpty() ? "No battery hangs on it. Join a Depot Battery with Cable Hooks" : "Battery " + d.percent() + " %, enough for " + Depot.time(d.minutes()) + (d.battery() && d.use() > 1 ? "" : " with one train"); }
    /** The control room: the trains, the wire and the battery. */
    private void room(Player p, Thing t) {
        Depot d = houses.depotOf(t);
        if (d == null) { window(p, t.kind.item.name, text("No cable comes here from a Depot Transformer", NO, "Click the transformer with a Cable Hook, then place one hook after the other", GO), with(p, t)); return; }
        String no = d.thing.wire == null ? "there is no wire pole within " + (int) Numbers.WIRE + " blocks of the transformer" : d.why();
        List<Object> all = new ArrayList<>(List.of(no != null ? "No power on the wire" : d.battery() ? "The trains drive with the battery, at 40 km/h" : "The power comes from the power station", no != null ? NO : d.battery() ? GO : OK));
        if (no != null) all.addAll(List.of(big(no), GO));
        all.addAll(List.of(battery(d), d.racks.isEmpty() ? NO : GO));
        if (d.loading()) all.addAll(List.of(d.plant.stored() < Numbers.STORE * Numbers.CHARGE_FROM ? "It fills when the power station has " + (int) (100 * Numbers.CHARGE_FROM) + " % in its store" : "It is filling", SOFT));
        List<String> trains = new ArrayList<>();
        for (PowerNet n : grid.nets) trains.addAll(n.users(d));
        // An older version of the trains tells only who uses power.
        if (trains.isEmpty()) d.used.forEach((who, much) -> { if (who != d) trains.add(big(who.name())); });
        all.addAll(List.of(trains.isEmpty() ? "No train is on this line" : trains.size() == 1 ? "1 train:" : trains.size() + " trains:", trains.isEmpty() ? SOFT : GO));
        for (String s : trains.subList(0, Math.min(8, trains.size()))) all.addAll(List.of("    " + s, SOFT));
        if (trains.size() > 8) all.addAll(List.of("    and " + (trains.size() - 8) + " more", SOFT));
        Thing gate = d.thing;
        window(p, t.kind.item.name, text(all.toArray()), with(p, t,
            button(p, t, gate.on ? "Turn the wire off" : "Turn the wire on", () -> { if (houses.all.get(gate.id) == gate && houses.depotOf(t) == d && grid.mayUse(gate.owner, p)) { gate.on = !gate.on; houses.changed(); } room(p, t); }),
            button(p, t, "Look again", () -> room(p, t))));
    }
    /** A click on the big transformer. */
    void yard(Player p, Machine m) {
        String no = m.plant == null ? "There is no Control Desk within " + (int) m.kind.near + " blocks" : m.plant.dark() != null ? m.plant.dark() : !m.plant.live() ? "The power station is empty. It needs fuel" : null;
        window(p, m.kind.item.name, text(no == null ? "It has power" : no, no == null ? OK : NO, houses.cablesOf(m, true) + " of " + Numbers.CABLES + " tower cables, " + houses.cablesOf(m, false) + " of " + Numbers.CABLES + " pole lines", GO), grid.allowed(m.owner, p) ? List.of(button("Pick up", () -> { if (p.isOnline() && grid.machines.get(m.id) == m && grid.allowed(m.owner, p)) pick.accept(p, m); })) : List.of());
    }
    /** Every street box of a power station with what it uses, and then the trains. */
    static List<String> lines(Grid grid, Plant plant) {
        List<String> all = new ArrayList<>();
        grid.houses.list(plant).forEach((t, in) -> all.add("Street Box " + t.number + ", " + in.size() + (in.size() == 1 ? " house: " : " houses: ") + Houses.watts(in.stream().mapToDouble(Houses::watts).sum())));
        Works.others(plant).forEach((name, w) -> all.add(name + ": " + Houses.watts(1000 * w)));
        return all;
    }
    private static final int ROWS = 12;
    /** A click on the screens of a control wall: what is wrong, and every street box. The next window shows the houses. */
    void station(Player p, Machine wall) {
        if (wall.plant == null) return;
        List<Object> all = new ArrayList<>();
        List<String> wrong = wall.plant.problems(grid.nets), uses = lines(grid, wall.plant);
        if (wrong.isEmpty()) all.addAll(List.of("Everything works", OK));
        for (String t : wrong.subList(0, Math.min(6, wrong.size()))) all.addAll(List.of(t, NO));
        for (String t : uses.subList(0, Math.min(ROWS, uses.size()))) all.addAll(List.of(t, GO));
        if (uses.size() > ROWS) all.addAll(List.of("and " + (uses.size() - ROWS) + " more", SOFT));
        List<Thing> streets = List.copyOf(grid.houses.list(wall.plant).keySet());
        if (streets.isEmpty()) all.addAll(List.of("No Street Box hangs on this power station", SOFT));
        window(p, "Power station", text(all.toArray()), streets.isEmpty() ? List.of() : List.of(near(p, wall, "Show the houses", () -> street(p, wall, 0))));
    }
    private void street(Player p, Machine wall, int n) {
        Map<Thing, List<Thing>> map = grid.houses.list(wall.plant);
        List<Thing> streets = List.copyOf(map.keySet());
        if (streets.isEmpty()) { station(p, wall); return; }
        Thing t = streets.get(n % streets.size());
        List<Object> all = new ArrayList<>();
        for (Thing b : map.get(t)) all.addAll(List.of("Cable " + houses.placeOf(b) + ": House of " + Builder.name(b.owner) + ", " + (b.power ? Houses.watts(Houses.watts(b)) : b.on ? "no power" : "turned off"), b.power ? GO : SOFT, "    " + Houses.burning(b) + " of " + lamps(b.lamps.size()) + " on, today " + Houses.kwh(houses.today(b)), SOFT));
        if (all.isEmpty()) all.addAll(List.of("No house hangs on it", SOFT));
        all.addAll(List.of("It stands at " + t.x + " " + t.y + " " + t.z, SOFT));
        List<ActionButton> b = new ArrayList<>();
        if (streets.size() > 1) b.add(near(p, wall, "Next Street Box", () -> street(p, wall, n % streets.size() + 1)));
        b.add(near(p, wall, "Back", () -> station(p, wall)));
        window(p, "Street Box " + t.number + ", " + Houses.watts(map.get(t).stream().mapToDouble(Houses::watts).sum()), text(all.toArray()), b);
    }
    private ActionButton near(Player p, Machine wall, String label, Runnable job) { return button(label, () -> { if (p.isOnline() && grid.machines.get(wall.id) == wall && wall.plant != null && grid.mayUse(wall.owner, p) && p.getWorld() == wall.world && p.getLocation().distanceSquared(wall.middle()) < 16 * 16) job.run(); }); }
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
            List<Object> say = new ArrayList<>();
            if (cut.houses() > 0) say.addAll(List.of("Then " + cut.houses() + (cut.houses() == 1 ? " house" : " houses") + (cut.train() ? " and the train line have no power" : cut.houses() == 1 ? " has no power" : " have no power"), NO));
            else if (cut.train()) say.addAll(grid.nets.stream().anyMatch(PowerNet::knowsLines) ? List.of("Then the train line has no power", NO, "The old cable does not come back", GO) : List.of("Then the train line gets no power from here", NO));
            if (t.kind == Thing.Kind.SWITCH && !t.lamps.isEmpty()) say.addAll(List.of("Then " + (t.lamps.size() == 1 ? "1 lamp has" : t.lamps.size() + " lamps have") + " no switch and " + (t.lamps.size() == 1 ? "is" : "are") + " always on", NO));
            if (t.kind.item.old()) say.addAll(List.of(Builder.last(t.kind.item, t.free), GO));
            if (say.isEmpty()) gone(p, t); else window(p, "Pick it up?", text(say.toArray()), List.of(button(p, t, "Pick up", () -> gone(p, t))));
        });
    }
    private void gone(Player p, Thing t) {
            if (!grid.allowed(t.owner, p)) return;
            Set<String> before = grid.fed();
            houses.remove(t);
            back(p, t.item(), t.free);
            if (t.small != null) back(p, Items.SMALL, t.smallFree);
            grid.lost(p, before);
    }
    void back(Player p, Items item, boolean free) {
        if (!free) Builder.give(p, item);
        Builder.tell(p, Builder.gone(item, free), true);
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
