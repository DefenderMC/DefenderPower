package smp.defender.power;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.configuration.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;
import org.joml.Vector3f;
import org.bukkit.plugin.Plugin;
import smp.defender.common.Look;
import smp.defender.power.api.*;

/** All machines, and which power station gives power to which net. What is joined is only worked out again when something is built or taken away. */
final class Grid implements PowerGrid {
    /** Set by a command and not by a player. */
    static final UUID SERVER = new UUID(0, 0);
    private final Plugin plugin;
    private final File folder;
    private final Look.Group looks = new Look.Group();
    final Map<String, Machine> machines = new LinkedHashMap<>();
    final List<Plant> plants = new ArrayList<>();
    final Set<PowerNet> nets = new LinkedHashSet<>();
    /** Machines that were picked up since the server last closed normally. true when their blocks are gone for sure. */
    private final Map<Machine, Boolean> gone = new LinkedHashMap<>();
    private final Set<Machine> unseen = new HashSet<>();
    private final Map<World, Map<Machine.Pos, Machine>> cells = new HashMap<>();
    private int seconds;
    /** The poles and houses. They are not a PowerNet, because those join by one cable from the transformer. */
    final Houses houses;
    final OldCables old = new OldCables();
    /** The tracks that are joined to a power station now, and the transformers whose old cable goes there. */
    private Set<String> fed = new HashSet<>();
    final Set<Machine> oldCable = new HashSet<>();
    /** Power stations whose small power house could take over a line, but they are empty. */
    private final Set<Plant> waits = new HashSet<>();
    private boolean knows;
    /** The big machines since 2.0: their pictures, what stations remember, by their desk, and those that wait because they are turned off. */
    private Map<String, Pic> pics = new LinkedHashMap<>();
    private final Map<Machine, Integer> seen = new HashMap<>();
    private final Map<String, Works> works = new HashMap<>();
    final Map<String, Machine> resting = new LinkedHashMap<>();
    /** plant.yml could not be read. Then there are no big machines, and nothing is written over it. */
    boolean broken;
    /** What this server cannot read, for example because a world is missing. It is written back as it was. */
    private final Map<String, ConfigurationSection> strange = new LinkedHashMap<>();

    /** folder is where power.yml is. */
    Grid(Plugin plugin, File folder) { this.plugin = plugin; this.folder = folder; houses = new Houses(plugin, folder, this); }

    // ---- file

    private File file() { return new File(folder, "power.yml"); }

    /** @return how many machines were taken over from the file of the trains, or -1 when that was not needed */
    int load() throws IOException, InvalidConfigurationException {
        int n = loadOld();
        try { loadBig(); } catch (Exception e) {
            broken = true;
            machines.values().removeIf(m -> m.kind.big);
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "plant.yml could not be read, so the big machines stay off. Everything else works, and nothing was changed", e);
        }
        return n;
    }
    private File bigFile() { return new File(folder, "plant.yml"); }
    private void loadBig() throws IOException, InvalidConfigurationException {
        if (!bigFile().exists()) return;
        YamlConfiguration c = new YamlConfiguration();
        c.load(bigFile());
        boolean off = c.getBoolean("off");
        for (String id : keys(c, "machines")) {
            ConfigurationSection s = c.getConfigurationSection("machines." + id);
            Machine m = null;
            try { m = Machine.read(id, s); } catch (IllegalArgumentException | NullPointerException e) { /* from a newer version */ }
            if (m == null || !m.kind.big) { strange.put(id, s); plugin.getLogger().warning("Could not read the machine " + id + " in plant.yml. It stays in the file"); }
            else if (off) resting.put(id, m);
            else { machines.put(id, m); unseen.add(m); }
        }
        for (String id : keys(c, "machines-gone")) { Machine m = Machine.read(id, c.getConfigurationSection("machines-gone." + id)); if (m != null) gone.put(m, false); }
        for (String id : keys(c, "stations")) { Works w = new Works(); w.steam.blown = c.getBoolean("stations." + id + ".fuse-out"); works.put(id, w); }
        rebuild();
    }
    private void writeBig() throws IOException {
        if (broken || !bigFile().exists() && resting.isEmpty() && machines.values().stream().noneMatch(m -> m.kind.big)) return;
        YamlConfiguration c = new YamlConfiguration();
        c.set("version", 1);
        c.set("off", !resting.isEmpty());
        strange.forEach((id, s) -> { for (String k : s.getKeys(true)) if (!s.isConfigurationSection(k)) c.set("machines." + id + "." + k, s.get(k)); });
        for (Map<String, Machine> all : List.of(machines, resting)) all.forEach((id, m) -> { if (m.kind.big) m.write(c.createSection("machines." + id)); });
        gone.keySet().forEach(m -> { if (m.kind.big) m.write(c.createSection("machines-gone." + m.id)); });
        works.forEach((id, w) -> { if (w.steam.blown && machines.containsKey(id)) c.set("stations." + id + ".fuse-out", true); });
        File next = new File(folder, "plant.new");
        c.save(next);
        Files.move(next.toPath(), bigFile().toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    private int loadOld() throws IOException, InvalidConfigurationException {
        YamlConfiguration c = new YamlConfiguration();
        if (file().exists()) { c.load(file()); read(c); return -1; }
        // Up to StalinTrain 0.7.0 the machines were in the file of the trains. DefenderTrain starts later and copies that file, so it may be in either folder.
        File old = new File(new File(folder.getParentFile(), "DefenderTrain"), "track.yml");
        if (!old.getParentFile().exists()) old = new File(new File(folder.getParentFile(), "StalinTrain"), "track.yml");
        if (!old.exists()) return -1;
        c.load(old);
        if (keys(c, "machines").isEmpty() && keys(c, "machines-gone").isEmpty()) return -1;
        folder.mkdirs();
        Files.copy(old.toPath(), new File(folder, "track-before-split.yml").toPath(), StandardCopyOption.REPLACE_EXISTING);
        read(c);
        // Has to work, or the trains would forget machines that are written nowhere.
        write();
        return machines.size();
    }
    private void read(YamlConfiguration c) {
        for (String id : keys(c, "machines")) { Machine m = Machine.read(id, c.getConfigurationSection("machines." + id)); if (m != null) { machines.put(id, m); unseen.add(m); looks.put("m" + id, List.of(m.look())); } else plugin.getLogger().warning("Could not read a machine, because its world is missing"); }
        for (String id : keys(c, "machines-gone")) { Machine m = Machine.read(id, c.getConfigurationSection("machines-gone." + id)); if (m != null) gone.put(m, false); }
        rebuild();
    }
    private static Set<String> keys(ConfigurationSection c, String name) { return c.isConfigurationSection(name) ? c.getConfigurationSection(name).getKeys(false) : Set.of(); }

    private void write() throws IOException {
        YamlConfiguration c = new YamlConfiguration();
        c.set("version", 1);
        machines.forEach((id, m) -> { if (!m.kind.big) m.write(c.createSection("machines." + id)); });
        gone.keySet().forEach(m -> { if (!m.kind.big) m.write(c.createSection("machines-gone." + m.id)); });
        // First next to the old file, so a crash in the middle never leaves half a file.
        folder.mkdirs();
        File next = new File(folder, "power.new");
        c.save(next);
        Files.move(next.toPath(), file().toPath(), StandardCopyOption.REPLACE_EXISTING);
    }
    void save() {
        try { write(); } catch (IOException e) { plugin.getLogger().warning("Could not save the power stations: " + e); }
        try { writeBig(); } catch (IOException e) { plugin.getLogger().warning("Could not save the big machines: " + e); }
    }

    void close() {
        gone.values().removeIf(done -> done);
        looks.clear();
        pics.values().forEach(Pic::remove);
        pics.clear();
        houses.close();
        save();
    }

    // ---- finding things

    Machine at(Block b) {
        if (b.getType() != Material.BARRIER && b.getType() != Material.BARREL) return null;
        Map<Machine.Pos, Machine> all = cells.get(b.getWorld());
        return all == null ? null : all.get(new Machine.Pos(b.getX(), b.getY(), b.getZ()));
    }
    @Override public boolean machine(Block b) { return at(b) != null || houses.at(b) != null; }
    int pictures() { return looks.count(); }
    int bigPictures() { int n = 0; for (Pic p : pics.values()) if (p.there()) n++; return n; }

    /** The owner, their friends and admins. */
    /** Everyone may use everything, but only owners, friends and admins take things away. A setting. */
    boolean everyone;
    boolean mayUse(UUID owner, Player p) { return everyone || allowed(owner, p); }
    boolean allowed(UUID owner, Player p) { return owner.equals(p.getUniqueId()) || friends(owner, p.getUniqueId()) || p.hasPermission("defender.power"); }
    /** The lists of friends are in the plugins of the nets. */
    private boolean friends(UUID owner, UUID who) { for (PowerNet n : nets) if (n.friends(owner).contains(who)) return true; return false; }
    @Override public boolean friend(UUID owner, UUID who) { return friends(owner, who); }
    @Override public void join(PowerPlace place) { houses.join(place); }
    @Override public void leave(PowerPlace place) { houses.leave(place); }
    @Override public String missing(PowerPlace place) { return houses.missing(place); }
    @Override public double take(PowerPlace place, double much) { return houses.take(place, much); }
    boolean friendly(UUID a, UUID b) { return a.equals(b) || friends(a, b) || friends(b, a); }

    // ---- nets

    @Override public void add(PowerNet net) { nets.add(net); rebuild(); }
    @Override public void remove(PowerNet net) { nets.remove(net); rebuild(); }
    @Override public void changed() { rebuild(); }

    // ---- what is joined

    void rebuild() {
        cells.clear();
        plants.clear();
        for (Machine m : machines.values()) {
            m.plant = null;
            Map<Machine.Pos, Machine> all = cells.computeIfAbsent(m.world, w -> new HashMap<>());
            for (Machine.Pos p : m.cells.keySet()) all.put(p, m);
            if (m.kind == Machine.Kind.DESK) { m.plant = new Plant(m); m.plant.all.add(m); plants.add(m.plant); }
        }
        for (Machine m : machines.values()) if (m.plant == null) {
            m.plant = nearest(m);
            if (m.plant != null) m.plant.all.add(m); else m.on = false;
        }
        big();
        houses.rebuild();
        List<Look> cables = new ArrayList<>();
        // Depots first. They take a line over from a small power house.
        List<Thing> rails = houses.feeders();
        for (Thing r : rails) { r.wire = null; r.idle = false; }
        fed = new HashSet<>();
        oldCable.clear();
        waits.clear();
        for (PowerNet net : nets) {
            List<PowerNet.Join> all = new ArrayList<>();
            knows |= net.knowsLines();
            Map<Plant, Set<String>> now = new LinkedHashMap<>();
            Set<String> depots = new HashSet<>();
            for (Thing r : rails) {
                PowerNet.Hook hook = r.wire != null ? null : houses.wire(net, r);
                if (hook == null) continue;
                r.wire = hook.at();
                Set<String> line = net.knowsLines() ? net.line(hook) : Set.of();
                if (!line.isEmpty() && !line.equals(r.tracks)) { r.tracks.clear(); r.tracks.addAll(line); houses.changed(); }
                Plant p = houses.plant(r.id);
                if (r.kind == Thing.Kind.DEPOT) {
                    Depot d = houses.depots.get(r.id);
                    if (p != null && !p.live()) waits.add(p);
                    // The small power house goes on until the depot has power, so there is no moment without.
                    if (!d.mains() && other(net, rails, line, d.charge() > 0)) continue;
                    if (p == null && d.charge() <= 0) continue;
                    depots.addAll(line);
                    all.add(new PowerNet.Join(d, hook));
                    fed.addAll(line);
                    if (p == null) continue;
                    p.nets.add(net);
                    now.computeIfAbsent(p, k -> new LinkedHashSet<>()).addAll(line);
                    continue;
                }
                if (OldCables.meet(line, depots)) { r.wire = null; r.idle = true; continue; }
                if (p == null) continue;
                p.nets.add(net);
                all.add(new PowerNet.Join(p, hook));
                now.computeIfAbsent(p, k -> new LinkedHashSet<>()).addAll(line);
                fed.addAll(line);
            }
            // The old cable of a line goes when that line has power from its small power house. So there is no moment without.
            now.forEach((p, line) -> { if (!line.isEmpty()) { if (p.live() || has(net, p, line)) old.replaced(line); else waits.add(p); } });
            for (Plant p : plants) for (Machine t : p.of(Machine.Kind.TRANSFORMER)) {
                Location from = t.point(0.875, 3.2, 1.5);
                PowerNet.Hook hook = old.hook(net, t.id, from, Plant.CABLE, p.desk.owner);
                if (hook == null) continue;
                oldCable.add(t);
                if (net.knowsLines()) fed.addAll(net.line(hook));
                Vector way = hook.at().toVector().subtract(from.toVector());
                if (way.length() > 0.5) cables.add(Look.picture(from.clone().add(way.clone().multiply(0.5)), "cable", Look.turn(way), new Vector3f(3, 3, (float) (3 * way.length() / 9))));
                p.nets.add(net);
                all.add(new PowerNet.Join(p, hook));
            }
            net.joined(all);
        }
        looks.put("cables", cables);
        houses.sights();
    }

    /** Is there a small power house for this line? live: one that has power now. */
    private boolean other(PowerNet net, List<Thing> rails, Set<String> line, boolean live) {
        for (Thing r : rails) if (r.kind == Thing.Kind.RAIL) {
            Plant p = houses.plant(r.id);
            PowerNet.Hook h = p == null || live && !p.live() ? null : houses.wire(net, r);
            if (h != null && net.knowsLines() && OldCables.meet(net.line(h), line)) return true;
        }
        return false;
    }

    /** The power station that this machine belongs to, or would belong to. */
    Plant nearest(Machine m) {
        Plant best = null;
        double least = m.kind.near;
        for (Plant p : plants) if (p.desk.world.equals(m.world) && friendly(p.desk.owner, m.owner)) { double d = p.desk.middle().distance(m.middle()); if (d <= least) { least = d; best = p; } }
        return best;
    }

    /** Pipes, belts and pictures of the big machines. Pictures that stay the same are not touched. */
    private void big() {
        Map<String, Pic> want = new LinkedHashMap<>();
        for (Plant p : plants) {
            if (p.all.stream().noneMatch(m -> m.kind.steam())) continue;
            p.works = works.computeIfAbsent(p.desk.id, k -> new Works());
            p.works.join(this, p);
            for (Pic q : p.works.pipes.pics) want.put(q.spec, q);
        }
        for (Machine m : machines.values()) if (m.kind.big) m.pictures(want);
        if (want.isEmpty() && pics.isEmpty()) return;
        Map<String, Pic> now = new LinkedHashMap<>();
        want.forEach((id, q) -> { Pic was = pics.get(id); now.put(id, was != null && was.spec.equals(q.spec) && was.of == q.of ? was : q); });
        pics.forEach((id, q) -> { if (now.get(id) != q) q.remove(); });
        pics = now;
        seen.keySet().removeIf(m -> machines.get(m.id) != m);
    }
    /** Puts pictures there while somebody is near, and takes them away 10 seconds after everyone has left. */
    private void see() {
        if (pics.isEmpty()) return;
        for (Machine m : machines.values()) {
            if (!m.kind.big) continue;
            boolean near = false;
            Location l = m.middle();
            for (Player k : m.world.getPlayers()) { Location q = k.getLocation(); double dx = q.getX() - l.getX(), dz = q.getZ() - l.getZ(); if (dx * dx + dz * dz < Numbers.SEEN * Numbers.SEEN) { near = true; break; } }
            if (near) seen.put(m, seconds); else if (seen.getOrDefault(m, seconds - 10) <= seconds - 10) seen.remove(m);
        }
        for (Pic p : pics.values()) if (seen.containsKey(p.of)) p.check(); else if (p.there()) p.remove();
        for (Plant p : plants) if (p.works != null && p.all.stream().anyMatch(seen::containsKey)) p.works.show(pics);
        for (Machine m : machines.values()) if (m.kind.big && m.plant == null) { Pic p = pics.get(m.id); if (p != null) p.show(m.kind.model); }
    }
    /** Twice a second: the blades. */
    void half() { if (!seen.isEmpty()) for (Plant p : plants) if (p.works != null) p.works.spin(pics); }

    /** Takes the big machines out of the world, or puts them back. For going back to 1.3: that version does not know them, and their solid blocks would stay. @return how many */
    int turnBig(boolean on) {
        if (broken) return 0;
        int n = 0;
        if (on) {
            for (Machine m : List.copyOf(resting.values())) { gone.keySet().removeIf(g -> g == m); machines.put(m.id, m); unseen.add(m); n++; }
            resting.clear();
        } else for (Machine m : List.copyOf(machines.values())) if (m.kind.big) {
            machines.remove(m.id);
            unseen.remove(m);
            resting.put(m.id, m);
            gone.put(m, false);
            // The land is loaded for a moment, then second() takes the blocks away.
            for (long c : m.chunks()) if (!m.world.isChunkLoaded((int) (c >> 32), (int) c)) m.world.getChunkAtAsync((int) (c >> 32), (int) c);
            n++;
        }
        rebuild();
        save();
        return n;
    }
    /** Is this a machine that is only turned off, or that could not be read? Its cables wait for it. */
    boolean away(String id) { return broken || resting.containsKey(id) || strange.containsKey(id); }
    /** How many blocks of big machines still have to go. */
    int leaving() { int n = 0; for (Map.Entry<Machine, Boolean> e : gone.entrySet()) if (e.getKey().kind.big && !e.getValue()) n++; return n; }
    /** A yard that is only turned off keeps its barrel with the fuel. */
    private boolean keeps(Machine m, Block b) { return resting.get(m.id) == m && b.getState(false) instanceof Container c && !c.getInventory().isEmpty(); }

    /** Does this power station already give power to that line by an old cable? */
    private boolean has(PowerNet net, Plant p, Set<String> line) {
        for (Machine t : p.of(Machine.Kind.TRANSFORMER)) { PowerNet.Hook h = old.hook(net, t.id, t.point(0.875, 3.2, 1.5), Plant.CABLE, p.desk.owner); if (h != null && OldCables.meet(net.line(h), line)) return true; }
        return false;
    }
    /** The tracks that are joined to a power station. Compare it before and after something is taken away. */
    Set<String> fed() { return Set.copyOf(fed); }
    /** Says it clearly when a railway lost its power because the player took something away. */
    void lost(Player p, Set<String> before) { if (!fed.containsAll(before)) Builder.say(p, "The train line has no power now. It needs a train depot beside the track, with a line to a power station", false); }

    // ---- building

    /** The land has to be loaded and checked. @return how many cables of the small transformer hang on this one now */
    int add(Machine m) {
        machines.put(m.id, m);
        rebuild();
        save();
        if (m.kind.flat()) m.mow();
        m.build();
        if (!m.kind.big) looks.put("m" + m.id, List.of(m.look()));
        return m.kind.gives() ? houses.joinMachine(m) : 0;
    }

    /** The land has to be loaded. Gives back what was in it, if that was fuel. */
    List<ItemStack> remove(Machine m) {
        List<ItemStack> in = new ArrayList<>();
        if (m.kind.fuel() && m.block(m.barrel()).getState(false) instanceof Container c) { for (ItemStack i : c.getInventory().getContents()) if (i != null) in.add(i.clone()); c.getInventory().clear(); }
        if (m.store != null) for (int n = (int) (m.store.fuel / Numbers.COAL); n > 0; n -= 64) in.add(new ItemStack(Material.COAL, Math.min(64, n)));
        // Another transformer of this station takes the cables that reach it.
        if (m.kind.gives() && m.plant != null) for (Machine t : m.plant.all) if (t != m && t.kind.gives()) houses.move(m, t);
        machines.remove(m.id);
        old.lines.remove(m.id);
        if (old.old != null) old.old.remove(m.id);
        old.changed = true;
        unseen.remove(m);
        looks.remove("m" + m.id);
        m.clear(b -> true);
        gone.put(m, true);
        rebuild();
        save();
        return in;
    }

    // ---- once a second

    void second() {
        seconds++;
        looks.check();
        unseen.removeIf(m -> { if (!m.loaded()) return false; m.repair(); return true; });
        for (Map.Entry<Machine, Boolean> e : gone.entrySet()) if (!e.getValue() && e.getKey().loaded()) {
            // Not where something new stands already.
            Machine m = e.getKey();
            m.clear(b -> at(b) == null && !keeps(m, b) && nets.stream().noneMatch(n -> n.owns(b)));
            e.setValue(true);
        }
        for (Plant p : plants) {
            if (p.works != null && p.works.pipes.unsure && seconds % 5 == 0 && p.all.stream().allMatch(Machine::loaded)) { rebuild(); break; }
        }
        for (Plant p : plants) {
            int was = p.store.lit + p.store.turning;
            p.second();
            boolean near = false;
            for (Player k : p.desk.world.getPlayers()) if (k.getLocation().distanceSquared(p.desk.middle()) < 72 * 72) { near = true; break; }
            if (was == 0 && p.store.lit + p.store.turning > 0 && near) sound(p.desk, "p_start", 0.5f);
            if (near && p.works != null) p.works.sounds(seconds);
            for (Machine m : p.all) {
                List<Look> l = looks.get("m" + m.id);
                if (l.isEmpty()) continue;
                l.getFirst().show(m.model());
                if (!near) continue;
                // With a full store it turns slowly and makes nothing. Only the look.
                if (m.kind == Machine.Kind.WHEEL && seconds % 2 == 0 && p.store.on && p.isWet(m)) m.spin(l.getFirst());
                if (!m.on) continue;
                if (m.kind == Machine.Kind.WHEEL && seconds % 4 == 0) sound(m, "p_wheel", 0.5f);
                if (m.kind == Machine.Kind.BOILER && seconds % 4 == 1) sound(m, "p_fire", 0.5f);
                if (m.kind == Machine.Kind.TURBINE && seconds % 3 == 0) sound(m, "p_run", 0.35f);
            }
        }
        for (Machine m : machines.values()) if (m.plant == null) { List<Look> l = looks.get("m" + m.id); if (!l.isEmpty()) l.getFirst().show(m.model()); }
        see();
        if (!waits.isEmpty() && waits.stream().anyMatch(Plant::live)) rebuild();
        // Everything that was joined before the update has been seen by now.
        if (knows && !old.settled && seconds > 60 && old.old != null) { old.settled = true; old.changed = true; }
        for (Depot d : houses.depots.values()) d.second();
        houses.second();
        // So a crash costs at most five minutes of power.
        if (seconds % 300 == 0 && !plants.isEmpty()) save();
    }
    static void sound(Machine m, String name, float loud) { m.world.playSound(m.middle(), "stalin:train." + name, SoundCategory.BLOCKS, loud, 1); }
}
