package smp.defender.power;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.logging.Level;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;
import org.joml.Vector3f;
import smp.defender.common.Look;
import smp.defender.power.api.PowerNet;

/**
 * The power to the houses: poles with cables from the big transformer, and house boxes with lamps and switches. It has its own file, so an older version of this plugin leaves it alone.
 * What belongs together is only worked out when something is built or taken away. Pictures are only there, and houses only use power, when a player is near.
 */
final class Houses {
    /** A place where cables hang: a pole or a big transformer. plant is only known for a transformer, and that has no kind. Thick cables hang at high. */
    record Node(String id, Location at, Location high, UUID owner, Plant plant, Thing.Kind kind) {
        Node(Thing t) { this(t.id, t.hook(), t.kind.big() ? t.high() : t.hook(), t.owner, null, t.kind); }
        Location end(boolean thick) { return thick ? high : at; }
        String name() { return kind == null ? "The big transformer" : switch (kind) { case RAIL -> "The small power house"; case TOWER -> "The next tower"; case STATION -> "The substation"; default -> "The next pole"; }; }
    }
    static boolean thick(Node a, Node b) { return a.kind == Thing.Kind.TOWER || b.kind == Thing.Kind.TOWER; }
    /** How far a cable between these two reaches. 0 when they never join. */
    static double reach(Node a, Node b) {
        if (!thick(a, b)) return a.kind == Thing.Kind.STATION && b.kind == Thing.Kind.STATION ? 0 : Numbers.POLES;
        Thing.Kind k = a.kind == Thing.Kind.TOWER ? b.kind : a.kind;
        return k == null ? Numbers.START : switch (k) { case TOWER -> Numbers.TOWERS; case STATION -> Numbers.STATION; default -> 0; };
    }
    /** Where the cables of a new pole go. When wrong is not null it cannot stand there. alone means that nothing is near. */
    record Plan(List<Node> to, String wrong, boolean alone, Plant plant) {}
    /** So many chunks around a player there are poles and cables, and houses. */
    static final int FAR = 7, CLOSE = 4;
    /** So many lamps change in one tick at most. */
    static final int LAMPS = 6;
    /** A picture that is needed, and how to make it. */
    private record Sight(String id, String spec, java.util.function.Supplier<List<Look>> make) {}
    private static final class Area { final List<Sight> far = new ArrayList<>(), close = new ArrayList<>(); final List<Thing> things = new ArrayList<>(); }

    private final Plugin plugin;
    private final File folder;
    private final Grid grid;
    final Map<String, Thing> all = new LinkedHashMap<>();
    final Set<Lines.Cable> cables = new LinkedHashSet<>();
    /** Things of worlds that are missing now. They are written back as they were. */
    private final Map<String, ConfigurationSection> lost = new LinkedHashMap<>();
    /** Picked up since the last normal stop. After a crash the world can be older and still have their blocks. */
    private final Map<String, Thing> gone = new LinkedHashMap<>();
    private final Set<Thing> unseen = new HashSet<>(), unclean = new HashSet<>();
    private boolean dirty;
    private java.util.concurrent.CompletableFuture<Void> writing = java.util.concurrent.CompletableFuture.completedFuture(null);
    /** Turned off by an admin: nothing of it is in the world, but the list stays. */
    boolean off;
    /** The file could not be read. Nothing is written over it. */
    boolean broken;
    /** The same for towers.yml. The normal poles and the houses still work then. */
    boolean noTowers;

    private final Map<World, Map<Machine.Pos, Thing>> cells = new HashMap<>();
    private final Map<World, Map<Machine.Pos, Integer>> holders = new HashMap<>();
    private final Map<String, Node> nodes = new LinkedHashMap<>();
    /** The big transformers, by the names of their nodes. */
    private final Map<String, Machine> machines = new HashMap<>();
    private Map<String, String> groups = Map.of();
    private final Map<String, Plant> plants = new HashMap<>();

    private final Look.Group looks = new Look.Group();
    private final Map<World, Map<Long, Area>> areas = new HashMap<>();
    private final Map<String, String> specs = new HashMap<>();
    private final Map<String, Integer> leaving = new HashMap<>();
    /** What is near a player, and where the players were when that was worked out. */
    private Map<String, Sight> wanted = Map.of();
    private List<Thing> near = List.of();
    private Map<World, Set<Long>> stood = Map.of();
    private boolean changed = true;
    private final Set<Thing> todo = new LinkedHashSet<>();
    private boolean working;
    private int seconds;
    /** How many lamps changed since the start, for the tests and /power stats. */
    long switched;

    Houses(Plugin plugin, File folder, Grid grid) { this.plugin = plugin; this.folder = folder; this.grid = grid; }

    // ---- file

    private File file() { return new File(folder, "houses.yml"); }
    private File towers() { return new File(folder, "towers.yml"); }
    void load() throws IOException, InvalidConfigurationException {
        // First, so nothing that is saved below forgets them.
        try { loadTowers(); } catch (Exception e) {
            noTowers = true;
            all.clear(); cables.clear(); lost.clear(); gone.clear(); unseen.clear(); unclean.clear();
            plugin.getLogger().log(Level.SEVERE, "The power towers could not be read, so they stay away. Nothing was changed", e);
        }
        loadHouses();
    }
    private void loadTowers() throws IOException, InvalidConfigurationException {
        if (!towers().exists()) return;
        YamlConfiguration c = new YamlConfiguration();
        c.load(towers());
        read(c);
    }
    private void read(YamlConfiguration c) {
        for (String id : keys(c, "things")) {
            ConfigurationSection s = c.getConfigurationSection("things." + id);
            Thing t = Thing.read(id, s);
            if (t == null) lost.put(id, s); else { all.put(id, t); unseen.add(t); }
        }
        for (String id : keys(c, "gone")) { Thing t = Thing.read(id, c.getConfigurationSection("gone." + id)); if (t != null) { gone.put(id, t); unclean.add(t); } }
        for (String s : c.getStringList("cables")) { String[] p = s.split(" "); if (p.length == 2) cables.add(new Lines.Cable(p[0], p[1])); }
    }
    private void loadHouses() throws IOException, InvalidConfigurationException {
        if (!file().exists()) { firstTime(); return; }
        YamlConfiguration c = new YamlConfiguration();
        c.load(file());
        off = c.getBoolean("off");
        if (c.contains("old-cables")) {
            OldCables o = grid.old;
            o.old = new LinkedHashSet<>(c.getStringList("old-cables.transformers"));
            o.settled = c.getBoolean("old-cables.settled");
            for (String id : keys(c, "old-cables.lines")) o.lines.put(id, new LinkedHashSet<>(c.getStringList("old-cables.lines." + id)));
        }
        read(c);
        if (grid.old.old == null) firstTime();
    }
    /** Written down at once, so a transformer that is built later never counts as an old one. */
    private void firstTime() {
        grid.old.old = new LinkedHashSet<>();
        for (Machine m : grid.machines.values()) if (m.kind == Machine.Kind.TRANSFORMER) grid.old.old.add(m.id);
        save();
    }
    private static Set<String> keys(ConfigurationSection c, String name) { return c.isConfigurationSection(name) ? c.getConfigurationSection(name).getKeys(false) : Set.of(); }

    /** Written soon, and not for every click. */
    void changed() { dirty = true; }
    /** Everything, as it is now. The slow part, making the text and writing it, needs no game and can be done beside it. */
    private Runnable snapshot() {
        Map<String, Map<String, Object>> things = new LinkedHashMap<>(), old = new LinkedHashMap<>(), big = new LinkedHashMap<>(), oldBig = new LinkedHashMap<>();
        all.forEach((id, t) -> (t.kind.big() ? big : things).put(id, t.values()));
        lost.forEach((id, s) -> (Thing.Kind.valueOf(s.getString("kind")).big() ? big : things).put(id, s.getValues(false)));
        gone.forEach((id, t) -> (t.kind.big() ? oldBig : old).put(id, t.values()));
        List<String> lines = new ArrayList<>(), thick = new ArrayList<>();
        for (Lines.Cable k : cables) (big.containsKey(k.a()) || big.containsKey(k.b()) ? thick : lines).add(k.a() + " " + k.b());
        boolean towers = !noTowers && (towers().exists() || !big.isEmpty() || !oldBig.isEmpty());
        boolean o = off, settled = grid.old.settled;
        List<String> transformers = grid.old.old == null ? null : List.copyOf(grid.old.old);
        Map<String, List<String>> tracks = new LinkedHashMap<>();
        grid.old.lines.forEach((id, l) -> tracks.put(id, List.copyOf(l)));
        return () -> {
            YamlConfiguration c = new YamlConfiguration();
            c.set("version", 1);
            if (o) c.set("off", true);
            things.forEach((id, v) -> c.createSection("things." + id, v));
            old.forEach((id, v) -> c.createSection("gone." + id, v));
            c.set("cables", lines);
            if (transformers != null) { c.set("old-cables.transformers", transformers); c.set("old-cables.settled", settled); tracks.forEach((id, l) -> c.set("old-cables.lines." + id, l)); }
            write(c, file(), "houses.new");
            if (!towers) return;
            YamlConfiguration t = new YamlConfiguration();
            t.set("version", 1);
            big.forEach((id, v) -> t.createSection("things." + id, v));
            oldBig.forEach((id, v) -> t.createSection("gone." + id, v));
            t.set("cables", thick);
            write(t, towers(), "towers.new");
        };
    }
    private void write(YamlConfiguration c, File to, String name) {
        try {
            // First next to the old file, so a crash in the middle never leaves half a file.
            folder.mkdirs();
            File next = new File(folder, name);
            c.save(next);
            Files.move(next.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) { plugin.getLogger().log(Level.WARNING, "Could not save the houses", e); }
    }
    /** Without waiting for the disk. One after the other, so an older one never lands on a newer one. */
    void saveSoon() { if (broken) return; dirty = false; writing = writing.thenRunAsync(snapshot()); }
    /** Done when it returns. */
    void save() {
        writing.join();
        if (broken) return;
        dirty = false;
        snapshot().run();
    }
    void close() {
        gone.values().removeIf(t -> !unclean.contains(t));
        looks.clear();
        save();
    }

    // ---- finding things

    private static Machine.Pos pos(Block b) { return new Machine.Pos(b.getX(), b.getY(), b.getZ()); }
    Thing at(Block b) { if (off) return null; Map<Machine.Pos, Thing> m = cells.get(b.getWorld()); return m == null ? null : m.get(pos(b)); }
    /** Does something hang on this block? */
    boolean holds(Block b) { if (off) return false; Map<Machine.Pos, Integer> m = holders.get(b.getWorld()); return m != null && m.containsKey(pos(b)); }
    /** What the player looks at when they click this side of this block. */
    Thing hit(Player p, Block clicked, BlockFace side) {
        Map<Machine.Pos, Thing> m = off ? null : cells.get(p.getWorld());
        if (m == null) return null;
        Thing t = at(clicked);
        if (t != null) return t;
        Location eye = p.getEyeLocation();
        Vector from = eye.toVector(), way = eye.getDirection();
        Machine.Pos last = null;
        for (double d = 0; d < 6; d += 0.1) {
            Machine.Pos c = new Machine.Pos((int) Math.floor(from.getX() + way.getX() * d), (int) Math.floor(from.getY() + way.getY() * d), (int) Math.floor(from.getZ() + way.getZ() * d));
            if (c.equals(last)) continue;
            last = c;
            if (c.equals(pos(clicked))) break;
            t = m.get(c);
            if (t != null && !t.kind.stands() && t.shape().rayTrace(from, way, 6) != null) return t;
        }
        return at(clicked.getRelative(side));
    }
    int pictures() { return looks.count(); }
    long count(Thing.Kind k) { return all.values().stream().filter(t -> t.kind == k).count(); }
    Plant plant(String node) { return plants.get(groups.get(node)); }
    Plant plantOf(Thing box) { return box.link == null ? null : plant(box.link); }
    List<Thing> housesOf(Thing pole) { return all.values().stream().filter(t -> t.kind == Thing.Kind.BOX && pole.id.equals(t.link)).toList(); }

    // ---- what belongs together

    /** After every change. What stands on a line can give power to a railway, so then the nets are joined again too. */
    private void rebuild(Thing t) { if (t.kind.stands() && rails().iterator().hasNext() || t.kind == Thing.Kind.RAIL) grid.rebuild(); else { rebuild(); sights(); } }
    List<Thing> rails() { return all.values().stream().filter(t -> t.kind == Thing.Kind.RAIL).toList(); }
    /** The wire pole that this small power house takes, or null: the line that it had, or the nearest one. */
    PowerNet.Hook wire(PowerNet net, Thing r) {
        Location from = r.out();
        PowerNet.Hook any = net.nearest(from, Numbers.WIRE, r.owner);
        if (any == null || r.tracks.isEmpty() || !net.knowsLines() || OldCables.meet(net.line(any), r.tracks)) return any;
        Map<Object, Boolean> known = new IdentityHashMap<>();
        PowerNet.Hook mine = net.nearest(from, Numbers.WIRE, r.owner, h -> known.computeIfAbsent(h.part(), k -> OldCables.meet(net.line(h), r.tracks)));
        return mine != null ? mine : any;
    }
    /** Who loses the power without this: so many houses, and a railway. */
    record Cut(int houses, boolean train) { boolean any() { return houses > 0 || train; } }
    Cut cut(Thing t) {
        if (t.kind == Thing.Kind.RAIL) return new Cut(0, t.wire != null && plant(t.id) != null);
        if (!t.kind.stands() || plant(t.id) == null) return new Cut(0, false);
        List<Lines.Cable> left = new ArrayList<>(cables.stream().filter(c -> !c.at(t.id)).toList());
        left.addAll(bridge(t));
        Map<String, String> without = Lines.groups(nodes.keySet(), left);
        Set<String> live = new HashSet<>();
        for (Node n : nodes.values()) if (n.plant != null) live.add(without.get(n.id));
        int houses = 0;
        boolean train = false;
        for (Thing k : all.values()) {
            if (k.kind == Thing.Kind.BOX && plantOf(k) != null && (k.link.equals(t.id) || !live.contains(without.get(k.link)))) houses++;
            if (k.kind == Thing.Kind.RAIL && k.wire != null && plant(k.id) != null && !live.contains(without.get(k.id))) train = true;
        }
        return new Cut(houses, train);
    }
    /** The cables that close the gap when this tower goes, where the towers beside it are near enough to each other. */
    private List<Lines.Cable> bridge(Thing t) {
        if (t.kind != Thing.Kind.TOWER) return List.of();
        List<Lines.Cable> left = new ArrayList<>(cables.stream().filter(c -> !c.at(t.id)).toList()), made = new ArrayList<>();
        List<Node> beside = new ArrayList<>();
        for (Lines.Cable c : cables) if (c.at(t.id)) { Node n = nodes.get(c.a().equals(t.id) ? c.b() : c.a()); if (n != null) beside.add(n); }
        // Each of them gets back the place of the cable that goes.
        Map<String, Integer> free = new HashMap<>();
        for (Node n : beside) free.put(n.id, room(n, true) + 1);
        for (Node a : beside) for (Node b : beside) {
            if (a.id.compareTo(b.id) >= 0 || free.get(a.id) <= 0 || free.get(b.id) <= 0 || !thick(a, b) || a.high.distance(b.high) > reach(a, b) || !grid.friendly(a.owner, b.owner)) continue;
            Map<String, String> g = Lines.groups(nodes.keySet(), left);
            if (g.get(a.id).equals(g.get(b.id)) || between(a.high, b.high, true, true) != null) continue;
            Lines.Cable c = new Lines.Cable(a.id, b.id);
            left.add(c); made.add(c);
            free.merge(a.id, -1, Integer::sum); free.merge(b.id, -1, Integer::sum);
        }
        return made;
    }

    /** What belongs together. sights() has to come after it, when the nets are joined. */
    void rebuild() {
        cells.clear(); holders.clear(); nodes.clear(); plants.clear(); machines.clear();
        List<Thing> boxes = new ArrayList<>();
        for (Machine m : grid.machines.values()) if (m.kind == Machine.Kind.TRANSFORMER) { Location top = m.point(2.125, 3.2, 1.5); nodes.put("m" + m.id, new Node("m" + m.id, top, top, m.owner, m.plant, null)); machines.put("m" + m.id, m); }
        for (Thing t : all.values()) {
            Map<Machine.Pos, Thing> c = cells.computeIfAbsent(t.world, w -> new HashMap<>());
            for (Machine.Pos p : t.cells) c.put(p, t);
            if (t.holder() != null) holders.computeIfAbsent(t.world, w -> new HashMap<>()).merge(t.holder(), 1, Integer::sum);
            t.lamps.clear(); t.switches.clear(); t.box = t.listens = null; t.supplied = false;
            if (t.kind.stands()) nodes.put(t.id, new Node(t));
            if (t.kind == Thing.Kind.BOX) boxes.add(t);
        }
        // Things of a missing world keep their cables too.
        cables.removeIf(c -> !nodes.containsKey(c.a()) && !lost.containsKey(c.a()) || !nodes.containsKey(c.b()) && !lost.containsKey(c.b()));
        groups = Lines.groups(nodes.keySet(), cables);
        for (Node n : nodes.values()) if (n.plant != null) plants.putIfAbsent(groups.get(n.id), n.plant);
        for (Plant p : grid.plants) p.houses = 0;

        Map<String, Integer> used = new HashMap<>();
        for (Thing b : boxes) if (b.link != null && (!reaches(all.get(b.link), b) || used.merge(b.link, 1, Integer::sum) > Numbers.HOUSES)) b.link = null;
        for (Thing b : boxes) if (b.link == null) { Thing p = transformer(b, used); if (p != null) { b.link = p.id; used.merge(p.id, 1, Integer::sum); } }
        for (Thing b : boxes) { Plant p = plantOf(b); if (p != null) p.houses++; }

        Map<World, List<Thing>> byWorld = new HashMap<>();
        for (Thing b : boxes) byWorld.computeIfAbsent(b.world, w -> new ArrayList<>()).add(b);
        for (Thing t : all.values()) if (t.kind == Thing.Kind.LAMP || t.kind == Thing.Kind.SWITCH) {
            t.box = box(byWorld.getOrDefault(t.world, List.of()), t);
            if (t.box != null) (t.kind == Thing.Kind.LAMP ? t.box.lamps : t.box.switches).add(t);
        }
        for (Thing b : boxes) {
            b.lamps.sort(Comparator.comparingDouble(l -> far(l, b)));
            for (int i = 0; i < b.lamps.size(); i++) {
                Thing l = b.lamps.get(i);
                l.supplied = i < Numbers.LAMPS;
                l.listens = b.switches.stream().filter(s -> s.id.equals(l.link)).findFirst().orElse(null);
                // One floor up is further than the next room.
                if (l.listens == null) l.listens = b.switches.stream().min(Comparator.comparingDouble(s -> Math.hypot(Math.hypot(l.x - s.x, l.z - s.z), 3 * (l.y - s.y)))).orElse(null);
            }
        }
        Map<String, List<double[]>> ways = new HashMap<>();
        for (Lines.Cable c : cables) {
            Node a = nodes.get(c.a()), b = nodes.get(c.b());
            if (a == null || b == null) continue;
            double[] w = {b.at.getX() - a.at.getX(), b.at.getZ() - a.at.getZ()};
            ways.computeIfAbsent(a.id, k -> new ArrayList<>()).add(w); ways.computeIfAbsent(b.id, k -> new ArrayList<>()).add(w);
        }
        for (Thing t : all.values()) if (t.kind == Thing.Kind.POLE || t.kind == Thing.Kind.TOWER) t.turn = Lines.turn(ways.getOrDefault(t.id, List.of()));
    }
    private static double far(Thing a, Thing b) { return Math.sqrt(Math.pow(a.x - b.x, 2) + Math.pow(a.y - b.y, 2) + Math.pow(a.z - b.z, 2)); }
    private boolean reaches(Thing pole, Thing box) { return pole != null && pole.small != null && pole.world.equals(box.world) && pole.lead().distance(box.inlet()) <= Numbers.HOUSE + 1 && grid.friendly(pole.small, box.owner); }
    /** The nearest small transformer with a free place, or null. */
    Thing transformer(Thing box, Map<String, Integer> used) {
        Thing best = null;
        double least = Double.MAX_VALUE;
        for (Thing p : all.values()) if (p.kind == Thing.Kind.POLE && p.small != null && (used == null ? housesOf(p).size() : used.getOrDefault(p.id, 0)) < Numbers.HOUSES && reaches(p, box)) { double d = far(p, box); if (d < least) { least = d; best = p; } }
        return best;
    }
    /** The nearest house box that supplies this place, or null. */
    private Thing box(Collection<Thing> boxes, Thing t) {
        Thing best = null;
        double least = Double.MAX_VALUE;
        for (Thing b : boxes) if (b.kind == Thing.Kind.BOX && b.world.equals(t.world) && Math.max(Math.abs(b.x - t.x), Math.max(Math.abs(b.y - t.y), Math.abs(b.z - t.z))) <= Numbers.AREA && grid.friendly(b.owner, t.owner)) { double d = far(b, t); if (d < least) { least = d; best = b; } }
        return best;
    }
    Thing box(Thing t) { return box(all.values(), t); }

    // ---- cables

    /** So many more cables can hang here. A substation has its own places for thick and for thin ones. */
    private int room(Node n, boolean thick) {
        int used = 0;
        for (Lines.Cable c : cables) if (c.at(n.id)) { Node o = nodes.get(c.a().equals(n.id) ? c.b() : c.a()); if (n.kind != Thing.Kind.STATION || o == null || thick(n, o) == thick) used++; }
        return Numbers.CABLES - used;
    }
    int cablesOf(Thing t, boolean thick) { return Numbers.CABLES - room(nodes.get(t.id), thick); }
    /** Works out the cables of something new, or with there of something that stands already. */
    Plan plan(Node me, boolean there) {
        record Close(Node node, double far, double most) {}
        World world = me.at.getWorld();
        List<Close> close = new ArrayList<>();
        for (Node n : nodes.values()) {
            double most = reach(me, n);
            if (n.id.equals(me.id) || most == 0 || !world.equals(n.at.getWorld())) continue;
            boolean thick = thick(me, n);
            double d = n.end(thick).distance(me.end(thick));
            if (d <= most + 22 && grid.friendly(n.owner, me.owner)) close.add(new Close(n, d, most));
        }
        if (close.isEmpty()) return new Plan(List.of(), null, true, null);
        // A tower that reaches a substation goes there, and not past it to the next tower.
        close.sort(Comparator.<Close>comparingInt(c -> me.kind == Thing.Kind.TOWER && c.node.kind == Thing.Kind.STATION && c.far <= c.most ? 0 : 1).thenComparingDouble(Close::far));
        List<Node> to = new ArrayList<>();
        Set<String> joined = new HashSet<>();
        Plant plant = there ? plant(me.id) : null;
        if (there) joined.add(groups.get(me.id));
        String why = null;
        int looked = 0, thicks = 0, thins = 0;
        for (Close c : close) {
            Node n = c.node;
            String group = groups.get(n.id);
            if (joined.contains(group)) continue;
            boolean thick = thick(me, n);
            if (c.far > c.most) { if (why == null) why = n.name() + " is " + (int) Math.ceil(c.far) + " blocks away. " + (thick ? "This cable" : "A cable") + " reaches " + (int) c.most; continue; }
            if (there ? room(me, thick) - (me.kind == Thing.Kind.STATION ? thick ? thicks : thins : to.size()) <= 0 : (me.kind == Thing.Kind.STATION ? thick ? thicks : thins : to.size()) >= Numbers.CABLES) continue;
            Plant q = plants.get(group);
            // Two power stations never hang on one line.
            if (q != null && plant != null) { if (why == null && q != plant) why = "That line belongs to another power station"; continue; }
            if (room(n, thick) <= 0) { if (why == null) why = n.name() + " has " + Numbers.CABLES + " cables already"; continue; }
            if (++looked > (thick ? 5 : 8)) break;
            String wall = between(n.end(thick), me.end(thick), true, thick);
            if (wall != null) { if (why == null) why = wall; continue; }
            to.add(n);
            if (thick) thicks++; else thins++;
            joined.add(group);
            if (q != null) plant = q;
        }
        return new Plan(to, to.isEmpty() ? why : null, false, plant);
    }
    /** What stops a cable, for people, or null. Leaves do not. */
    String between(Location a, Location b, boolean train, boolean thick) {
        Vector way = b.toVector().subtract(a.toVector());
        double length = way.length();
        int n = (int) Math.ceil(length * 2);
        Block last = null;
        for (int i = 2; i < n - 1; i++) {
            double t = (double) i / n;
            Location l = a.clone().add(way.clone().multiply(t)).add(0, thick ? -4 * Lines.heavy(length) * t * (1 - t) : Lines.hang(length, t), 0);
            if (!l.getWorld().isChunkLoaded(l.getBlockX() >> 4, l.getBlockZ() >> 4)) continue;
            Block k = l.getBlock();
            if (k.equals(last)) continue;
            last = k;
            if (train) for (PowerNet net : grid.nets) if (net.inTheWay(k) != null) return "The cable would hang in the way of the train";
            if (!k.isPassable() && !Tag.LEAVES.isTagged(k.getType()) && !grid.machine(k) && (train || grid.nets.stream().noneMatch(net -> net.owns(k)))) return "The cable hits " + k.getType().getKey().getKey().replace('_', ' ') + " at " + k.getX() + " " + k.getY() + " " + k.getZ();
        }
        return null;
    }
    /** A big transformer was placed: the poles beside it join. */
    void joinMachine(Machine m) {
        Node n = nodes.get("m" + m.id);
        if (off || n == null) return;
        for (Node k : plan(n, true).to) cables.add(new Lines.Cable(n.id, k.id));
        grid.rebuild();
        changed();
    }

    // ---- building. The land has to be loaded and checked.

    void add(Thing t, List<Node> to) {
        all.put(t.id, t);
        for (Node n : to) cables.add(new Lines.Cable(t.id, n.id));
        if (t.kind.big()) t.mow();
        t.build();
        rebuild(t);
        changed();
        second(false);
    }
    void remove(Thing t) {
        cables.addAll(bridge(t));
        all.remove(t.id);
        unseen.remove(t);
        todo.remove(t);
        t.clear();
        gone.put(t.id, t);
        rebuild(t);
        changed();
        second(false);
    }
    void hang(Thing pole, UUID owner, boolean free) { pole.small = owner; pole.smallFree = free; rebuild(); sights(); changed(); second(false); }
    /** Its wall is gone. */
    private void fall(Thing t) {
        remove(t);
        if (!t.free) t.world.dropItemNaturally(t.foot().add(0, 0.3, 0), t.kind.item.make(1));
    }

    // ---- once a second

    private static long key(int x, int z) { return (long) x << 32 | z & 0xffffffffL; }
    /** Sorts everything by chunks, so finding what is near a player costs the same with ten houses and with a thousand. */
    void sights() {
        areas.clear();
        changed = true;
        for (Thing t : all.values()) {
            Area a = areas.computeIfAbsent(t.world, w -> new HashMap<>()).computeIfAbsent(key(t.x >> 4, t.z >> 4), k -> new Area());
            a.things.add(t);
            (t.kind.stands() ? a.far : a.close).add(new Sight(t.id, t.kind == Thing.Kind.POLE || t.kind == Thing.Kind.TOWER ? t.model() + Math.round(t.turn * 1000) : "", t::looks));
            if (t.kind == Thing.Kind.BOX && t.link != null) { Thing p = all.get(t.link); cable("h" + t.id, "power_lead", p.lead(), t.inlet()); }
            if (t.kind == Thing.Kind.RAIL && t.wire != null) cable("h" + t.id, "power_lead", t.out(), t.wire);
        }
        for (Lines.Cable c : cables) {
            Node a = nodes.get(c.a()), b = nodes.get(c.b());
            if (a == null || b == null) continue;
            if (thick(a, b)) { wires(c.a() + " " + c.b(), a, b); continue; }
            boolean pa = pole(a.id), pb = pole(b.id);
            // The narrow end of the model is at the far end of the way.
            if (pa) cable(c.a() + " " + c.b(), pb ? "power_cable" : "power_join", a.at, b.at); else cable(c.a() + " " + c.b(), "power_join", b.at, a.at);
        }
    }
    private boolean pole(String id) { Thing t = all.get(id); return t != null && t.kind == Thing.Kind.POLE; }
    /** The four thick cables between two towers, or from a tower to a substation or the big transformer. */
    private void wires(String id, Node a, Node b) {
        List<Location> p = ends(a), q = ends(b);
        // Side by side, so they never cross.
        if (p.get(3).toVector().subtract(p.get(0).toVector()).dot(q.get(3).toVector().subtract(q.get(0).toVector())) < 0) q = q.reversed();
        List<Location> to = q;
        Location mid = a.high.clone().add(b.high).multiply(0.5);
        areas.computeIfAbsent(mid.getWorld(), w -> new HashMap<>()).computeIfAbsent(key(mid.getBlockX() >> 4, mid.getBlockZ() >> 4), k -> new Area()).far.add(new Sight(id, p + "" + to, () -> {
            List<Look> l = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                Vector way = to.get(i).toVector().subtract(p.get(i).toVector());
                double long_ = way.length(), sag = Lines.heavy(long_);
                l.add(Look.picture(p.get(i).clone().add(way.clone().multiply(0.5)), sag < 1.6 ? "power_wire" : sag < 3.6 ? "power_wire_b" : "power_wire_c", Look.turn(way), new Vector3f(3, (float) (3 * sag), (float) (3 * long_ / 8)), 0, 0, 1.75f));
            }
            return l;
        }));
    }
    private List<Location> ends(Node n) {
        if (n.kind != null) return all.get(n.id).ends();
        Machine m = machines.get(n.id);
        Location l = m.point(0.875, 3.2, 1.5), r = m.point(2.125, 3.2, 1.5);
        return List.of(l, l, r, r);
    }
    private void cable(String id, String model, Location from, Location to) {
        Vector way = to.toVector().subtract(from.toVector());
        double l = way.length();
        if (l < 0.3) return;
        Location mid = from.clone().add(way.clone().multiply(0.5));
        areas.computeIfAbsent(from.getWorld(), w -> new HashMap<>()).computeIfAbsent(key(mid.getBlockX() >> 4, mid.getBlockZ() >> 4), k -> new Area()).far
            .add(new Sight(id, model + from.toVector() + to.toVector(), () -> List.of(Look.picture(mid, model, Look.turn(way), new Vector3f(3, (float) (3 * Lines.sag(l)), (float) (3 * l / 8)), 0, 0, 1.75f))));
    }

    void second() { second(true); }
    /** pay is false when it only has to look right at once. */
    private void second(boolean pay) {
        if (pay) seconds++;
        if (grid.old.changed) { grid.old.changed = false; dirty = true; }
        if (pay && dirty && seconds % 5 == 0 || pay && seconds % 300 == 0 && !all.isEmpty()) saveSoon();
        if (off || areas.isEmpty() && specs.isEmpty() && unclean.isEmpty()) return;
        look();
        for (Thing t : near) {
            if (!t.loaded()) continue;
            if (!unseen.isEmpty() && unseen.remove(t)) t.build();
            if (t.kind == Thing.Kind.BOX) house(t, pay);
            // A quiet hum, only while there is power and somebody is near.
            if (pay && t.kind == Thing.Kind.STATION && seconds % 4 == 0) { Plant p = plant(t.id); if (p != null && p.live()) t.world.playSound(t.high(), Sound.BLOCK_BEACON_AMBIENT, SoundCategory.BLOCKS, 0.5f, 0.6f); }
            if (t.kind == Thing.Kind.RAIL) { Plant p = plant(t.id); t.power = p != null && p.live() && t.wire != null; }
        }
        if (pay && seconds % 10 == 0) for (Thing t : near) {
            Machine.Pos h = t.holder();
            if (h != null && t.world.isChunkLoaded(h.x() >> 4, h.z() >> 4) && t.world.getBlockAt(h.x(), h.y(), h.z()).isEmpty()) { fall(t); break; }
        }
        for (Thing t : near) if (t.kind == Thing.Kind.LAMP) want(t);
        pictures(pay);
        if (pay && !unclean.isEmpty()) unclean.removeIf(t -> { if (!t.loaded()) return false; t.clear(b -> !grid.machine(b) && grid.nets.stream().noneMatch(n -> n.owns(b))); return true; });
    }
    private void look() {
        Map<World, Set<Long>> now = new HashMap<>();
        for (World w : areas.keySet()) for (Player p : w.getPlayers()) { Location l = p.getLocation(); now.computeIfAbsent(w, k -> new HashSet<>()).add(key(l.getBlockX() >> 4, l.getBlockZ() >> 4)); }
        if (!changed && now.equals(stood)) return;
        changed = false;
        stood = now;
        Map<String, Sight> want = new LinkedHashMap<>();
        Set<Thing> close = new LinkedHashSet<>();
        now.forEach((w, at) -> {
            Map<Long, Area> in = areas.get(w);
            for (long k : at) for (int dx = -FAR; dx <= FAR; dx++) for (int dz = -FAR; dz <= FAR; dz++) {
                Area a = in.get(key((int) (k >> 32) + dx, (int) k + dz));
                if (a == null) continue;
                for (Sight s : a.far) want.put(s.id, s);
                if (Math.max(Math.abs(dx), Math.abs(dz)) <= CLOSE) { for (Sight s : a.close) want.put(s.id, s); close.addAll(a.things); }
            }
        });
        wanted = want;
        near = List.copyOf(close);
    }
    private void pictures(boolean pay) {
        for (Sight s : wanted.values()) if (!s.spec.equals(specs.get(s.id))) { specs.put(s.id, s.spec); looks.put(s.id, s.make.get()); }
        // Somebody who walks to and fro at the edge does not make them come and go.
        for (String id : List.copyOf(specs.keySet())) {
            if (wanted.containsKey(id)) { leaving.remove(id); continue; }
            if (known(id) && (!pay ? leaving.getOrDefault(id, 0) : leaving.merge(id, 1, Integer::sum)) < 10) continue;
            leaving.remove(id); specs.remove(id); looks.remove(id);
        }
        if (pay) looks.check();
        for (Thing t : near) if (t.kind != Thing.Kind.POLE) show(t);
    }
    /** Is it still built? Otherwise its picture goes at once. */
    private boolean known(String id) {
        int gap = id.indexOf(' ');
        if (gap > 0) return cables.contains(new Lines.Cable(id.substring(0, gap), id.substring(gap + 1)));
        if (all.containsKey(id)) return true;
        Thing b = id.startsWith("h") ? all.get(id.substring(1)) : null;
        return b != null && (b.link != null || b.wire != null);
    }
    private void show(Thing t) { List<Look> l = looks.get(t.id); if (!l.isEmpty()) l.getFirst().show(t.model()); }

    // ---- power

    /** How many lamps would burn when there is power. */
    int burning(Thing box) { int n = 0; for (int i = 0; i < Math.min(Numbers.LAMPS, box.lamps.size()); i++) if (switchedOn(box.lamps.get(i))) n++; return n; }
    static boolean switchedOn(Thing lamp) { return lamp.listens == null || lamp.listens.on; }
    /** Why this house has no power, for people, or null. */
    private String missing(Thing b) {
        if (!b.on) return "The main switch is off";
        if (b.link == null) {
            for (Thing p : all.values()) if (p.kind == Thing.Kind.POLE && reaches(p, b)) return "The small transformer has " + Numbers.HOUSES + " houses already";
            return "There is no small transformer within " + (int) Numbers.HOUSE + " blocks";
        }
        Plant p = plantOf(b);
        if (p == null) return "The line to the power station is broken or not finished";
        if (!p.store.on) return "The power station is turned off";
        if (Lines.enough(b.power, p.store.stored, !p.nets.isEmpty())) return null;
        return p.nets.isEmpty() ? "The power station is empty. It needs fuel" : "The store is at " + (int) (100 * p.store.stored / Store.MOST) + " %. The train goes first, houses come back at " + (int) (100 * Numbers.HOUSE_BACK) + " %";
    }
    private void house(Thing b, boolean pay) {
        String why = missing(b);
        double need = burning(b) * Numbers.LAMP;
        if (why == null && pay && need > 0 && plantOf(b).take(b, need) < need * 0.99) why = "The power station is empty. It needs fuel";
        b.why = why;
        b.power = why == null;
    }
    private void want(Thing l) { if (burns(l) != l.lit && todo.add(l)) work(); }
    private static boolean burns(Thing l) { return l.box != null && l.box.power && switchedOn(l) && l.supplied; }
    /** Changes a few lamps in every tick, so a whole house never makes one big wave of light. It only runs while there is something to do. */
    private void work() {
        if (working) return;
        working = true;
        Bukkit.getScheduler().runTask(plugin, this::step);
    }
    void step() {
        working = false;
        int n = 0;
        for (Iterator<Thing> i = todo.iterator(); i.hasNext() && n < LAMPS; ) {
            Thing l = i.next();
            i.remove();
            if (off || all.get(l.id) != l || !l.loaded() || burns(l) == l.lit) continue;
            l.lit = !l.lit;
            l.build();
            show(l);
            n++;
            switched++;
        }
        if (!todo.isEmpty()) work();
    }

    /** Somebody pressed a light switch or a main switch. */
    boolean flip(Thing t) {
        if (Bukkit.getCurrentTick() - t.flipped < 8) return false;
        t.flipped = Bukkit.getCurrentTick();
        t.on = !t.on;
        Thing box = t.kind == Thing.Kind.BOX ? t : t.box;
        show(t);
        if (box != null) { house(box, false); show(box); box.lamps.forEach(this::want); }
        changed();
        return true;
    }
    /** The lamp listens to the next switch of its house. */
    boolean next(Thing lamp) {
        if (lamp.box == null || lamp.box.switches.size() < 2) return false;
        List<Thing> s = new ArrayList<>(lamp.box.switches);
        s.sort(Comparator.comparingDouble(k -> far(k, lamp)));
        lamp.listens = s.get((s.indexOf(lamp.listens) + 1) % s.size());
        lamp.link = lamp.listens.id;
        want(lamp);
        changed();
        return true;
    }

    // ---- for admins

    /** Takes everything out of the world and keeps the list, for example before going back to an older version. Or puts it back. */
    void turn(boolean on) {
        if (off != on || broken) return;
        off = !on;
        if (on) { unseen.addAll(all.values()); grid.rebuild(); save(); return; }
        looks.clear(); specs.clear(); leaving.clear(); todo.clear();
        Map<World, Map<Long, List<Thing>>> by = new HashMap<>();
        for (Thing t : all.values()) { t.lit = false; by.computeIfAbsent(t.world, w -> new HashMap<>()).computeIfAbsent(key(t.x >> 4, t.z >> 4), k -> new ArrayList<>()).add(t); }
        by.forEach((w, m) -> m.forEach((k, l) -> { if (w.isChunkLoaded((int) (k >> 32), (int) (long) k)) l.forEach(Thing::clear); else w.getChunkAtAsync((int) (k >> 32), (int) (long) k).thenAccept(c -> { if (off) l.forEach(Thing::clear); }); }));
        save();
    }
}
