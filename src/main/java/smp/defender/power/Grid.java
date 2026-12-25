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

    /** folder is where power.yml is. */
    Grid(Plugin plugin, File folder) { this.plugin = plugin; this.folder = folder; houses = new Houses(plugin, folder, this); }

    // ---- file

    private File file() { return new File(folder, "power.yml"); }

    /** @return how many machines were taken over from the file of the trains, or -1 when that was not needed */
    int load() throws IOException, InvalidConfigurationException {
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
        machines.forEach((id, m) -> m.write(c.createSection("machines." + id)));
        gone.keySet().forEach(m -> m.write(c.createSection("machines-gone." + m.id)));
        // First next to the old file, so a crash in the middle never leaves half a file.
        folder.mkdirs();
        File next = new File(folder, "power.new");
        c.save(next);
        Files.move(next.toPath(), file().toPath(), StandardCopyOption.REPLACE_EXISTING);
    }
    void save() { try { write(); } catch (IOException e) { plugin.getLogger().warning("Could not save the power stations: " + e); } }

    void close() {
        gone.values().removeIf(done -> done);
        looks.clear();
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

    /** The owner, their friends and admins. */
    /** Everyone may use everything, but only owners, friends and admins take things away. A setting. */
    boolean everyone;
    boolean mayUse(UUID owner, Player p) { return everyone || allowed(owner, p); }
    boolean allowed(UUID owner, Player p) { return owner.equals(p.getUniqueId()) || friends(owner, p.getUniqueId()) || p.hasPermission("defender.power"); }
    /** The lists of friends are in the plugins of the nets. */
    private boolean friends(UUID owner, UUID who) { for (PowerNet n : nets) if (n.friends(owner).contains(who)) return true; return false; }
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
            double least = Plant.NEAR;
            for (Plant p : plants) if (p.desk.world.equals(m.world) && friendly(p.desk.owner, m.owner)) { double d = p.desk.middle().distance(m.middle()); if (d <= least) { least = d; m.plant = p; } }
            if (m.plant != null) m.plant.all.add(m); else m.on = false;
        }
        houses.rebuild();
        List<Look> cables = new ArrayList<>();
        List<Thing> rails = houses.rails();
        for (Thing r : rails) r.wire = null;
        fed = new HashSet<>();
        oldCable.clear();
        waits.clear();
        for (PowerNet net : nets) {
            List<PowerNet.Join> all = new ArrayList<>();
            knows |= net.knowsLines();
            Map<Plant, Set<String>> now = new LinkedHashMap<>();
            for (Thing r : rails) {
                PowerNet.Hook hook = r.wire != null ? null : houses.wire(net, r);
                if (hook == null) continue;
                r.wire = hook.at();
                Set<String> line = net.knowsLines() ? net.line(hook) : Set.of();
                if (!line.isEmpty() && !line.equals(r.tracks)) { r.tracks.clear(); r.tracks.addAll(line); houses.changed(); }
                Plant p = houses.plant(r.id);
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

    /** Does this power station already give power to that line by an old cable? */
    private boolean has(PowerNet net, Plant p, Set<String> line) {
        for (Machine t : p.of(Machine.Kind.TRANSFORMER)) { PowerNet.Hook h = old.hook(net, t.id, t.point(0.875, 3.2, 1.5), Plant.CABLE, p.desk.owner); if (h != null && OldCables.meet(net.line(h), line)) return true; }
        return false;
    }
    /** The tracks that are joined to a power station. Compare it before and after something is taken away. */
    Set<String> fed() { return Set.copyOf(fed); }
    /** Says it clearly when a railway lost its power because the player took something away. */
    void lost(Player p, Set<String> before) { if (!fed.containsAll(before)) Builder.say(p, "The train line has no power now. It needs a small power house beside the track, with power poles to a power station", false); }

    // ---- building

    /** The land has to be loaded and checked. */
    void add(Machine m) {
        machines.put(m.id, m);
        rebuild();
        save();
        m.build();
        looks.put("m" + m.id, List.of(m.look()));
        if (m.kind == Machine.Kind.TRANSFORMER) houses.joinMachine(m);
    }

    /** The land has to be loaded. Gives back what was in it, if that was fuel. */
    List<ItemStack> remove(Machine m) {
        List<ItemStack> in = new ArrayList<>();
        if (m.kind == Machine.Kind.BUNKER && m.block(m.barrel()).getState(false) instanceof Container c) { for (ItemStack i : c.getInventory().getContents()) if (i != null) in.add(i.clone()); c.getInventory().clear(); }
        if (m.store != null) for (int n = (int) (m.store.fuel / Numbers.COAL); n > 0; n -= 64) in.add(new ItemStack(Material.COAL, Math.min(64, n)));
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
            m.clear(b -> at(b) == null && nets.stream().noneMatch(n -> n.owns(b)));
            e.setValue(true);
        }
        for (Plant p : plants) {
            int was = p.store.lit + p.store.turning;
            p.second();
            boolean near = false;
            for (Player k : p.desk.world.getPlayers()) if (k.getLocation().distanceSquared(p.desk.middle()) < 72 * 72) { near = true; break; }
            if (was == 0 && p.store.lit + p.store.turning > 0 && near) sound(p.desk, "p_start", 0.5f);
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
        if (!waits.isEmpty() && waits.stream().anyMatch(Plant::live)) rebuild();
        // Everything that was joined before the update has been seen by now.
        if (knows && !old.settled && seconds > 60 && old.old != null) { old.settled = true; old.changed = true; }
        houses.second();
        // So a crash costs at most five minutes of power.
        if (seconds % 300 == 0 && !plants.isEmpty()) save();
    }
    private static void sound(Machine m, String name, float loud) { m.world.playSound(m.middle(), "stalin:train." + name, SoundCategory.BLOCKS, loud, 1); }
}
