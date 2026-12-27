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
import smp.defender.power.api.*;

/**
 * The power to the houses: poles with cables from the big transformer, street boxes beside them, hooks, and house boxes with lamps and switches. A house only has power when a cable that everybody can see goes the whole way to it. It has its own file, so an older version of this plugin leaves it alone.
 * What belongs together is only worked out when something is built or taken away. Pictures are only there, and houses only use power, when a player is near.
 */
final class Houses {
    /** A place where cables hang: a pole or a big transformer. plant is only known for a transformer, and that has no kind. Thick cables hang at high. both: it has places for 4 thick and for 4 thin ones. */
    record Node(String id, Location at, Location high, UUID owner, Plant plant, Thing.Kind kind, boolean both) {
        Node(Thing t) { this(t.id, t.hook(), t.kind.big() ? t.high() : t.hook(), t.owner, null, t.kind, t.kind == Thing.Kind.STATION || t.kind == Thing.Kind.DEPOT); }
        Node(Machine m) { this("m" + m.id, m.thin(), m.thick(), m.owner, m.plant, null, m.kind == Machine.Kind.BIG_TRANSFORMER); }
        Location end(boolean thick) { return thick ? high : at; }
        String name() { return kind == null ? "The big transformer" : switch (kind) { case RAIL -> "The small power house"; case TOWER -> "The next tower"; case STATION -> "The substation"; case HOOK -> "The next hook"; case JUNCTION -> "The junction box"; case STREET -> "The Street Box"; case DEPOT -> "The Depot Transformer"; default -> "The next pole"; }; }
        boolean soft() { return kind != null && kind.soft(); }
        boolean feeds() { return kind == Thing.Kind.RAIL || kind == Thing.Kind.DEPOT; }
    }
    static boolean thick(Node a, Node b) { return a.kind == Thing.Kind.TOWER || b.kind == Thing.Kind.TOWER; }
    /** How far a cable between these two reaches. 0 when they never join. */
    static double reach(Node a, Node b) {
        // What belongs to the houses is joined by low(), and a street box and its pole by beside().
        if (a.soft() || b.soft() || a.feeds() && b.feeds() && (a.kind == Thing.Kind.DEPOT || b.kind == Thing.Kind.DEPOT)) return 0;
        if (!thick(a, b)) return a.kind == Thing.Kind.STATION && b.kind == Thing.Kind.STATION ? 0 : Numbers.POLES;
        Thing.Kind k = a.kind == Thing.Kind.TOWER ? b.kind : a.kind;
        return k == null ? Numbers.START : switch (k) { case TOWER -> Numbers.TOWERS; case STATION, DEPOT -> Numbers.STATION; default -> 0; };
    }
    /** So many cables hang there at most. */
    static int most(Node n) { return n.kind == Thing.Kind.HOOK || n.kind == Thing.Kind.RACK || n.kind == Thing.Kind.PANEL ? Numbers.HOOK_CABLES : n.kind == Thing.Kind.JUNCTION ? Numbers.JUNCTION_CABLES : n.kind == Thing.Kind.STREET ? Numbers.HOUSES + 1 : Numbers.CABLES; }
    /** How a cable of a house goes: bend 0 is straight, 1 to 6 along the walls, see bend(). When it starts at a street box, which of its 4 places it has and where it comes out, or else 0 and null. */
    record Place(int bend, int n, Thing.Out out) {
        static Place read(String[] p) { return p.length > 3 ? new Place(Integer.parseInt(p[2]), Integer.parseInt(p[3]), Thing.Out.valueOf(p[4])) : new Place(Integer.parseInt(p[2]), 0, null); }
        @Override public String toString() { return n == 0 ? "" + bend : bend + " " + n + " " + out; }
    }
    /** The whole way of a cable of a house, and what stops it, for people, or null. place is null when there is no free one. */
    record Way(List<Location> points, Place place, String wrong) {}
    /** Where the power of a hook comes from. */
    record Root(Thing street, int place) {}
    /** A cable that nothing may be built into. */
    private record Run(World world, List<Location> points) {}
    /** Where the cables of a new pole go. When wrong is not null it cannot stand there. alone means that nothing is near. */
    record Plan(List<Node> to, String wrong, boolean alone, Plant plant) {}
    /** So many chunks around a player there are poles and cables, and houses. */
    static final int FAR = 7, CLOSE = 4;
    /** So many lamps change in one tick at most. */
    static final int LAMPS = 6;
    /** A picture that is needed, and how to make it. */
    private record Sight(String id, String spec, java.util.function.Supplier<List<Look>> make, java.util.function.Supplier<List<Cords.Piece>> cords) {}
    private static final class Area { final List<Sight> far = new ArrayList<>(), close = new ArrayList<>(); final List<Thing> things = new ArrayList<>(); final List<Guest> guests = new ArrayList<>(); }
    /** Something of another plugin that uses the power of a house. */
    private static final class Guest {
        final PowerPlace who;
        final UUID owner;
        final World world;
        final int x, y, z;
        Thing box;
        /** What it was told last. Null: there is power. */
        String why;
        Guest(PowerPlace who) { this.who = who; owner = who.owner(); Location l = who.at(); world = l.getWorld(); x = l.getBlockX(); y = l.getBlockY(); z = l.getBlockZ(); }
    }

    private final Plugin plugin;
    private final File folder;
    private final Grid grid;
    final Map<String, Thing> all = new LinkedHashMap<>();
    final Set<Lines.Cable> cables = new LinkedHashSet<>();
    /** How all cables of the houses go, also those to a house box, which are not in cables. */
    final Map<Lines.Cable, Place> places = new LinkedHashMap<>();
    /** For hooks and junction boxes. */
    private final Map<String, Root> roots = new HashMap<>();
    /** Cables from before 3.0 that nobody has looked at yet. When one goes through a block it is taken off. */
    private final Set<Lines.Cable> unsure = new LinkedHashSet<>();
    /** What players get back for the hidden cables of 2.1: copper, iron and smooth stone. They get it when they are here. */
    final Map<UUID, int[]> owed = new LinkedHashMap<>();
    private boolean noDebts;
    /** Cables of a big transformer that is not there now, because the big machines are turned off or could not be read. They come back with it. */
    private final Set<Lines.Cable> waits = new LinkedHashSet<>();
    private boolean noYard;
    /** The train depots, by the names of their transformers. */
    final Map<String, Depot> depots = new LinkedHashMap<>();
    /** What hangs together with the cables of the houses or of a depot only, not over poles. */
    private Map<String, String> soft = Map.of();
    /** Cables of a depot whose other end is turned off or could not be read. They come back with it. */
    private final Set<Lines.Cable> away = new LinkedHashSet<>();
    /** depots.yml could not be read. Nothing is written over it. */
    boolean noDepots;
    private List<Run> runs = List.of();
    private final Cords cords = new Cords();
    /** House boxes with something else than lamps on their meter. */
    private final Set<Thing> metered = new HashSet<>();
    private String day = java.time.LocalDate.now().toString();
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
    /** The same for cables.yml. */
    boolean noCables;
    /** Everything in cables.yml is turned off by an admin: it is not in the world, and the file stays as it is. */
    boolean resting;
    /** Blocks of those that still have to go. */
    private final Set<Thing> leavingBlocks = new LinkedHashSet<>();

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
    private final Map<PowerPlace, Guest> guests = new IdentityHashMap<>();
    private List<Guest> nearGuests = List.of();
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
    /** What players still get back. A file of its own, so going back to an older version for a while never forgets it. */
    private File debtsFile() { return new File(folder, "give-back.yml"); }
    /** The cables of the big transformers. Also a file of its own: an older version does not know those, and would forget their cables. */
    private File yardFile() { return new File(folder, "transformer-cables.yml"); }
    /** Everything of the train depots and their cables. An older version does not touch it. */
    private File depotsFile() { return new File(folder, "depots.yml"); }
    private File cablesFile() { return new File(folder, "cables.yml"); }
    void load() throws IOException, InvalidConfigurationException {
        // First, so nothing that is saved below forgets them.
        try { loadTowers(); } catch (Exception e) {
            noTowers = true;
            all.clear(); cables.clear(); lost.clear(); gone.clear(); unseen.clear(); unclean.clear();
            plugin.getLogger().log(Level.SEVERE, "The power towers could not be read, so they stay away. Nothing was changed", e);
        }
        try { loadCables(false); } catch (Exception e) {
            noCables = true;
            Set<String> names = new HashSet<>();
            all.values().forEach(t -> { if (t.kind.fresh()) names.add(t.id); }); lost.forEach((id, s) -> { if (fresh(s)) names.add(id); });
            all.values().removeIf(t -> t.kind.fresh()); gone.values().removeIf(t -> t.kind.fresh()); unseen.removeIf(t -> t.kind.fresh()); unclean.removeIf(t -> t.kind.fresh());
            lost.values().removeIf(s -> fresh(s)); cables.removeIf(c -> names.contains(c.a()) || names.contains(c.b())); extra = null;
            plugin.getLogger().log(Level.SEVERE, "cables.yml could not be read, so street boxes, hooks and junction boxes stay away and houses have no power. Everything else works, and nothing was changed", e);
        }
        try {
            if (yardFile().exists()) { YamlConfiguration c = new YamlConfiguration(); c.load(yardFile()); for (String s : c.getStringList("cables")) { String[] p = s.split(" "); waits.add(new Lines.Cable(p[0], p[1])); } }
        } catch (Exception e) { noYard = true; waits.clear(); plugin.getLogger().log(Level.SEVERE, "transformer-cables.yml could not be read, so nothing hangs on the big transformers now. The file stays as it is", e); }
        tryDepots(false);
        loadHouses();
        finish();
    }
    private void tryDepots(boolean on) {
        try { loadDepots(on); } catch (Exception e) {
            noDepots = true;
            cables.removeIf(this::dock);
            Set<Thing> bad = new HashSet<>(all.values()); bad.addAll(gone.values());
            bad.removeIf(t -> !t.kind.depot());
            all.values().removeAll(bad); gone.values().removeAll(bad); unseen.removeAll(bad); unclean.removeAll(bad);
            lost.values().removeIf(Houses::depot);
            plugin.getLogger().log(Level.SEVERE, "depots.yml could not be read, so the train depots stay away. Everything else works, and nothing was changed", e);
        }
    }
    private void loadDepots(boolean on) throws IOException, InvalidConfigurationException {
        if (!depotsFile().exists()) return;
        YamlConfiguration c = new YamlConfiguration();
        c.load(depotsFile());
        if (resting && !on) { for (String id : keys(c, "things")) { Thing t = Thing.read(id, c.getConfigurationSection("things." + id)); if (t != null) leavingBlocks.add(t); } return; }
        Map<Lines.Cable, Place> ways = new LinkedHashMap<>();
        for (String l : c.getStringList("ways")) { String[] p = l.split(" "); ways.put(new Lines.Cable(p[0], p[1]), Place.read(p)); }
        read(c);
        places.putAll(ways);
    }
    private static boolean depot(ConfigurationSection s) { try { return Thing.Kind.valueOf(s.getString("kind", "")).depot(); } catch (IllegalArgumentException e) { return false; } }
    /** Does this cable end at something of a depot? */
    private boolean dock(Lines.Cable c) { return dock(c.a()) || dock(c.b()); }
    private boolean dock(String id) { Thing t = all.get(id); return t != null ? t.kind.depot() : lost.containsKey(id) && depot(lost.get(id)); }
    /** The cables of a depot wait while their other end is turned off. */
    private void docks() {
        java.util.function.Predicate<String> waiting = id -> !nodes.containsKey(id) && !lost.containsKey(id) && (id.startsWith("m") ? grid.away(id.substring(1)) : noCables || noTowers);
        for (Lines.Cable c : List.copyOf(cables)) if (dock(c) && (waiting.test(c.a()) || waiting.test(c.b()))) { cables.remove(c); away.add(c); }
        for (Lines.Cable c : List.copyOf(away)) {
            Node a = nodes.get(c.a()), b = nodes.get(c.b());
            if (a != null && b != null) { away.remove(c); if (a.soft() || b.soft() || room(a, thick(a, b)) > 0 && room(b, thick(a, b)) > 0) cables.add(c); }
            else if (!waiting.test(c.a()) && !waiting.test(c.b())) away.remove(c);
        }
    }
    /** New things in cables.yml get names that begin like this. Things that were written into the file by hand can have others. */
    static final String NEW = "w";
    private static boolean fresh(ConfigurationSection s) { try { return Thing.Kind.valueOf(s.getString("kind", "")).fresh(); } catch (IllegalArgumentException e) { return true; } }
    /** What cables.yml says about poles and house boxes, until those are read. */
    private YamlConfiguration extra;
    private void loadCables(boolean on) throws IOException, InvalidConfigurationException {
        if (!cablesFile().exists()) return;
        YamlConfiguration c = new YamlConfiguration();
        c.load(cablesFile());
        resting = !on && c.getBoolean("off");
        if (resting) {
            // Perhaps some of their blocks are still in the world.
            for (String id : keys(c, "things")) { Thing t = Thing.read(id, c.getConfigurationSection("things." + id)); if (t != null) leavingBlocks.add(t); }
            return;
        }
        read(c);
        // Everything that can fail comes before finish(), so a broken file changes nothing.
        for (String l : c.getStringList("ways")) Place.read(l.split(" "));
        for (Map<?, ?> m : c.getMapList("under")) { UUID.fromString(String.valueOf(m.get("owner"))); ((Number) m.get("copper")).intValue(); }
        extra = c;
    }
    /** After houses.yml. An older version may have taken things away in the meantime. */
    private void finish() {
        YamlConfiguration c = extra;
        extra = null;
        if (c != null) {
            // From 2.1, with cables that nobody could see. The new rules count at once, and what was paid comes back.
            boolean before = c.getInt("rules") < RULES;
            for (String id : keys(c, "boxes")) {
                String to = c.getString("boxes." + id), kind = kindOf(to);
                Thing t = all.get(id);
                // Only the ones from a hook were seen.
                if (kind == null || before && !kind.equals("HOOK")) continue;
                if (t != null) t.link = to; else if (lost.containsKey(id)) { awayBoxes.put(id, to); continue; } else continue;
                if (before) unsure.add(new Lines.Cable(id, to));
            }
            for (String l : c.getStringList("ways")) { String[] p = l.split(" "); places.put(new Lines.Cable(p[0], p[1]), Place.read(p)); }
            for (String l : c.getStringList("unsure")) { String[] p = l.split(" "); unsure.add(new Lines.Cable(p[0], p[1])); }
            for (String id : keys(c, "meters")) { Thing t = all.get(id); ConfigurationSection m = c.getConfigurationSection("meters." + id); if (t != null) { t.day = m.getString("day", ""); t.today = m.getDouble("today"); t.total = m.getDouble("total"); } else if (lost.containsKey(id)) awayMeters.put(id, m); }
            if (debtsFile().exists()) try {
                YamlConfiguration d = new YamlConfiguration();
                d.load(debtsFile());
                for (String id : keys(d, "owed")) { List<Integer> n = d.getIntegerList("owed." + id); owe(UUID.fromString(id), n.get(0), n.get(1), n.get(2)); }
            } catch (Exception e) { noDebts = true; plugin.getLogger().log(Level.WARNING, "give-back.yml could not be read, so nobody gets copper back now. The file stays as it is", e); }
            if (before) {
                int hidden = 0, feet = 0;
                for (Map<?, ?> m : c.getMapList("under")) { hidden++; owe(UUID.fromString(String.valueOf(m.get("owner"))), ((Number) m.get("copper")).intValue(), 0, 0); }
                // What a Pole to Ground piece was made of.
                for (String id : keys(c, "poles")) { feet++; if (!c.getBoolean("poles." + id + ".free")) owe(UUID.fromString(c.getString("poles." + id + ".owner")), 3, 1, 1); }
                for (Lines.Cable k : List.copyOf(cables)) {
                    // Those of a depot come from its own file, which 2.1 never touched.
                    if (dock(k)) continue;
                    String a = kindOf(k.a()), b = kindOf(k.b());
                    boolean x = LOW.contains(String.valueOf(a)), y = LOW.contains(String.valueOf(b));
                    if (x && y) unsure.add(k); else if (x || y || "STREET".equals(a) || "STREET".equals(b)) cables.remove(k);
                }
                if (hidden + feet > 0) plugin.getLogger().info(hidden + " hidden cables and " + feet + " Pole to Ground pieces of the old version are gone. Their owners get the copper back when they are here");
                dirty = true;
            }
        }
        // A pole gives no power to a house any more.
        for (Thing t : all.values()) if (t.kind == Thing.Kind.BOX && t.link != null) { String k = kindOf(t.link); if (k == null || !k.equals("STREET") && !LOW.contains(k)) t.link = null; }
    }
    /** Which rules for the cables the file was written with. 3: all cables can be seen, and houses only hang on street boxes. */
    static final int RULES = 3;
    private static final Set<String> LOW = Set.of("HOOK", "JUNCTION");
    private String kindOf(String id) { Thing t = all.get(id); return t != null ? t.kind.name() : lost.containsKey(id) ? lost.get(id).getString("kind") : null; }
    private void owe(UUID who, int copper, int iron, int stone) { if (copper + iron + stone == 0 || who.equals(Grid.SERVER)) return; int[] n = owed.computeIfAbsent(who, k -> new int[3]); n[0] += copper; n[1] += iron; n[2] += stone; }
    /** Boxes of worlds that are missing now. */
    private final Map<String, String> awayBoxes = new LinkedHashMap<>();
    private final Map<String, ConfigurationSection> awayMeters = new LinkedHashMap<>();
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
        if (!file().exists()) { finish(); firstTime(); return; }
        YamlConfiguration c = new YamlConfiguration();
        c.load(file());
        before = true;
        off = c.getBoolean("off");
        if (c.contains("old-cables")) {
            OldCables o = grid.old;
            o.old = new LinkedHashSet<>(c.getStringList("old-cables.transformers"));
            o.settled = c.getBoolean("old-cables.settled");
            for (String id : keys(c, "old-cables.lines")) o.lines.put(id, new LinkedHashSet<>(c.getStringList("old-cables.lines." + id)));
        }
        read(c);
        // Before the first saving, or that would forget what cables.yml says about the poles.
        finish();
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
        Map<String, Map<String, Object>> fresh = new LinkedHashMap<>(), oldFresh = new LinkedHashMap<>(), meters = new LinkedHashMap<>();
        Map<String, String> boxes = new LinkedHashMap<>(awayBoxes);
        Map<String, Map<String, Object>> dock = new LinkedHashMap<>(), oldDock = new LinkedHashMap<>();
        awayMeters.forEach((id, s) -> meters.put(id, s.getValues(false)));
        all.forEach((id, t) -> {
            Map<String, Object> v = t.values();
            (t.kind.depot() ? dock : t.kind.fresh() ? fresh : t.kind.big() ? big : things).put(id, v);
            if (t.total > 0) meters.put(id, Map.of("day", t.day, "today", Math.round(t.today * 100) / 100.0, "total", Math.round(t.total * 100) / 100.0));
            // An older version finds no name that it does not know.
            Thing to = t.link == null || t.kind != Thing.Kind.BOX ? null : all.get(t.link);
            if (to != null && to.kind.fresh()) { v.remove("link"); boxes.put(id, t.link); }
        });
        lost.forEach((id, s) -> (depot(s) ? dock : fresh(s) ? fresh : Thing.Kind.valueOf(s.getString("kind")).big() ? big : things).put(id, s.getValues(false)));
        gone.forEach((id, t) -> (t.kind.depot() ? oldDock : t.kind.fresh() ? oldFresh : t.kind.big() ? oldBig : old).put(id, t.values()));
        List<String> at = new ArrayList<>(), docked = new ArrayList<>(), old3 = unsure.stream().map(k -> k.a() + " " + k.b()).toList();
        places.forEach((k, p) -> (dock(k) ? docked : at).add(k.a() + " " + k.b() + " " + p));
        Map<String, List<Integer>> debts = new LinkedHashMap<>();
        owed.forEach((who, n) -> debts.put(who.toString(), List.of(n[0], n[1], n[2])));
        List<String> hooks = new ArrayList<>();
        boolean cabled = !noCables && !resting && (cablesFile().exists() || !fresh.isEmpty() || !oldFresh.isEmpty() || !meters.isEmpty() || !boxes.isEmpty() || !debts.isEmpty() || !dock.isEmpty());
        boolean depots = !noDepots && !resting && (depotsFile().exists() || !dock.isEmpty() || !oldDock.isEmpty());
        List<String> leads = new ArrayList<>(away.stream().map(k -> k.a() + " " + k.b()).toList());
        List<String> lines = new ArrayList<>(), thick = new ArrayList<>();
        List<String> yard = new ArrayList<>(waits.stream().map(k -> k.a() + " " + k.b()).toList());
        boolean yards = !noYard;
        for (Lines.Cable k : cables) (dock(k) ? leads : big(k) ? yard : fresh.containsKey(k.a()) || fresh.containsKey(k.b()) ? hooks : big.containsKey(k.a()) || big.containsKey(k.b()) ? thick : lines).add(k.a() + " " + k.b());
        boolean towers = !noTowers && (towers().exists() || !big.isEmpty() || !oldBig.isEmpty());
        boolean nobody = noDebts;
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
            if (cabled) {
                YamlConfiguration n = new YamlConfiguration();
                n.set("version", 1);
                n.set("rules", RULES);
                fresh.forEach((id, v) -> n.createSection("things." + id, v));
                oldFresh.forEach((id, v) -> n.createSection("gone." + id, v));
                n.set("cables", hooks);
                n.set("ways", at);
                if (!old3.isEmpty()) n.set("unsure", old3);
                boxes.forEach((id, to) -> n.set("boxes." + id, to));
                meters.forEach((id, v) -> n.createSection("meters." + id, v));
                // Before the other file, so a crash in between never loses anything.
                if (!nobody) {
                    YamlConfiguration d = new YamlConfiguration();
                    d.set("version", 1);
                    debts.forEach((id, v) -> d.set("owed." + id, v));
                    if (!debts.isEmpty() || debtsFile().exists()) write(d, debtsFile(), "give-back.new");
                }
                write(n, cablesFile(), "cables.new");
            }
            if (yards && (!yard.isEmpty() || yardFile().exists())) { YamlConfiguration y = new YamlConfiguration(); y.set("version", 1); y.set("cables", yard); write(y, yardFile(), "transformer-cables.new"); }
            if (depots) {
                YamlConfiguration d = new YamlConfiguration();
                d.set("version", 1);
                dock.forEach((id, v) -> d.createSection("things." + id, v));
                oldDock.forEach((id, v) -> d.createSection("gone." + id, v));
                d.set("cables", leads);
                d.set("ways", docked);
                write(d, depotsFile(), "depots.new");
            }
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
        cords.clear(); hugs.clear(); ends.clear();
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
            if (t != null && !t.kind.stands() && t.hit(from, way)) return t;
        }
        // A chest beside a wide lamp still opens.
        t = at(clicked.getRelative(side));
        return t != null && !t.main(clicked.getRelative(side)) ? null : t;
    }
    int pictures() { return looks.count() + cords.count(); }
    int cordCount() { return cords.count(); }
    long count(Thing.Kind k) { return all.values().stream().filter(t -> t.kind == k).count(); }
    Plant plant(String node) { return plants.get(groups.get(node)); }
    Plant plantOf(Thing box) { return box.link == null ? null : plant(box.link); }
    /** The houses of a street box, over all its cables. */
    List<Thing> housesOf(Thing street) { return all.values().stream().filter(t -> t.kind == Thing.Kind.BOX && t.link != null && root(t.link) == street).toList(); }
    /** The street box behind this name, or null. */
    Thing root(String id) { Thing t = all.get(id); if (t != null && t.kind == Thing.Kind.STREET) return t; Root r = roots.get(id); return r == null ? null : r.street; }
    /** The number of the cable of its street box that ends here, or 0. */
    int placeOf(Thing t) {
        if (t.kind != Thing.Kind.BOX) { Root r = roots.get(t.id); return r == null ? 0 : r.place; }
        if (t.link == null) return 0;
        Place p = places.get(new Lines.Cable(t.id, t.link));
        Root r = roots.get(t.link);
        return p != null && p.n > 0 ? p.n : r == null ? 0 : r.place;
    }
    /** All street boxes that hang on this power station, by their numbers. */
    List<Thing> streets(Plant p) { return all.values().stream().filter(t -> t.kind == Thing.Kind.STREET && plant(t.id) == p).sorted(Comparator.comparingInt(t -> t.number)).toList(); }
    /** What a house uses now, in watts. */
    static double watts(Thing box) { return 1000 * ((box.power ? burning(box) * Numbers.LAMP : 0) + box.guests); }
    /** All street boxes of a power station with their houses. */
    Map<Thing, List<Thing>> list(Plant p) {
        Map<Thing, List<Thing>> l = new LinkedHashMap<>();
        for (Thing s : streets(p)) l.put(s, new ArrayList<>());
        if (!l.isEmpty()) for (Thing b : all.values()) if (b.kind == Thing.Kind.BOX && b.link != null) { List<Thing> in = l.get(root(b.link)); if (in != null) in.add(b); }
        return l;
    }
    double wattsOf(Thing street) { double n = 0; for (Thing b : housesOf(street)) n += watts(b); return n; }
    static String watts(double w) { return w < 999.5 ? Math.round(w) + " W" : String.format(Locale.ROOT, "%.1f kW", w / 1000); }
    static String kwh(double units) { double k = units / Numbers.KWH; return String.format(Locale.ROOT, k < 1 ? "%.2f kWh" : "%.1f kWh", k); }

    // ---- what belongs together

    /** After every change. What stands on a line can give power to a railway, so then the nets are joined again too. */
    private void rebuild(Thing t) { if (t.kind.node() && !feeders().isEmpty() || t.kind == Thing.Kind.RAIL || t.kind == Thing.Kind.DEPOT) grid.rebuild(); else { rebuild(); sights(); } }
    /** What gives power to a railway: the depots, and then the small power houses. */
    List<Thing> feeders() { return all.values().stream().filter(t -> t.kind == Thing.Kind.RAIL || t.kind == Thing.Kind.DEPOT).sorted(Comparator.comparing(t -> t.kind == Thing.Kind.RAIL)).toList(); }
    /** The depot that this hangs on with visible cables, or null. */
    Depot depotOf(Thing t) { return t.kind == Thing.Kind.BEACON ? t.dock : byGroup.get(soft.get(t.id)); }
    private final Map<String, Depot> byGroup = new HashMap<>();
    private void depots() {
        List<Lines.Cable> l = new ArrayList<>(cables.stream().filter(c -> low(c.a(), c.b())).toList());
        List<String> names = new ArrayList<>();
        for (Thing t : all.values()) if (t.kind.low() || t.kind == Thing.Kind.BOX) { names.add(t.id); if (t.kind == Thing.Kind.BOX && t.link != null) l.add(new Lines.Cable(t.id, t.link)); }
        soft = Lines.groups(names, l);
        byGroup.clear();
        depots.keySet().removeIf(id -> !all.containsKey(id));
        for (Thing t : all.values()) if (t.kind == Thing.Kind.DEPOT) {
            Depot d = depots.get(t.id);
            if (d == null || d.thing != t) depots.put(t.id, d = new Depot(t));
            d.racks.clear(); d.panels.clear();
            d.plant = plant(t.id);
            if (d.plant != null) d.plant.depots.add(d);
            byGroup.put(soft.get(t.id), d);
        }
        for (Thing t : all.values()) {
            if (t.kind == Thing.Kind.BEACON) t.dock = near(t);
            Depot d = t.kind == Thing.Kind.RACK || t.kind == Thing.Kind.PANEL ? depotOf(t) : null;
            if (d != null) (t.kind == Thing.Kind.RACK ? d.racks : d.panels).add(t);
        }
    }
    /** The depot that this red lamp shows. */
    Depot near(Thing lamp) {
        Depot best = null;
        double least = Numbers.BEACON;
        for (Depot d : depots.values()) if (d.thing.world.equals(lamp.world) && grid.friendly(d.thing.owner, lamp.owner)) { double far = far(d.thing, lamp); if (far <= least) { least = far; best = d; } }
        return best;
    }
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
        if (!t.kind.node() || plant(t.id) == null) return new Cut(0, false);
        List<Lines.Cable> left = new ArrayList<>(cables.stream().filter(c -> !c.at(t.id)).toList());
        left.addAll(bridge(t));
        Map<String, String> without = Lines.groups(nodes.keySet(), left);
        Set<String> live = new HashSet<>();
        for (Node n : nodes.values()) if (n.plant != null) live.add(without.get(n.id));
        int houses = 0;
        boolean train = false;
        if (t.kind == Thing.Kind.DEPOT) train = t.wire != null;
        for (Thing k : all.values()) {
            if (k.kind == Thing.Kind.BOX && root(k.link) != null && plantOf(k) != null && (k.link.equals(t.id) || !live.contains(without.get(k.link)))) houses++;
            if ((k.kind == Thing.Kind.RAIL || k.kind == Thing.Kind.DEPOT) && k.wire != null && plant(k.id) != null && !live.contains(without.get(k.id))) train = true;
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
        List<Thing> boxes = new ArrayList<>(), streets = new ArrayList<>();
        for (Machine m : grid.machines.values()) if (m.kind.gives()) { nodes.put("m" + m.id, new Node(m)); machines.put("m" + m.id, m); }
        for (Thing t : all.values()) {
            Map<Machine.Pos, Thing> c = cells.computeIfAbsent(t.world, w -> new HashMap<>());
            for (Machine.Pos p : t.cells) c.put(p, t);
            if (t.holder() != null) holders.computeIfAbsent(t.world, w -> new HashMap<>()).merge(t.holder(), 1, Integer::sum);
            t.lamps.clear(); t.switches.clear(); t.box = t.listens = null; t.supplied = false;
            if (t.kind.node()) nodes.put(t.id, new Node(t));
            if (t.kind == Thing.Kind.BOX) boxes.add(t);
            if (t.kind == Thing.Kind.STREET) streets.add(t);
        }
        yard();
        docks();
        // Things of a missing world keep their cables too.
        cables.removeIf(c -> !nodes.containsKey(c.a()) && !lost.containsKey(c.a()) || !nodes.containsKey(c.b()) && !lost.containsKey(c.b()));
        for (Thing b : boxes) if (b.link != null && !all.containsKey(b.link) && !lost.containsKey(b.link)) b.link = null;
        for (Thing t : streets) if (t.number == 0) { int n = 1; while (number(streets, n)) n++; t.number = n; dirty = true; }
        places(boxes);
        groups = Lines.groups(nodes.keySet(), cables);
        roots();
        for (Node n : nodes.values()) if (n.plant != null) plants.putIfAbsent(groups.get(n.id), n.plant);
        for (Plant p : grid.plants) { p.houses = 0; p.depots.clear(); }
        depots();

        for (Thing b : boxes) { Plant p = plantOf(b); if (p != null && root(b.link) != null) p.houses++; }

        Map<World, List<Thing>> byWorld = new HashMap<>();
        for (Thing b : boxes) byWorld.computeIfAbsent(b.world, w -> new ArrayList<>()).add(b);
        for (Thing t : all.values()) if (t.kind == Thing.Kind.LAMP || t.kind == Thing.Kind.SWITCH) {
            t.box = box(byWorld.getOrDefault(t.world, List.of()), t);
            if (t.box != null) (t.kind == Thing.Kind.LAMP ? t.box.lamps : t.box.switches).add(t);
        }
        for (Guest g : guests.values()) g.box = box(byWorld.getOrDefault(g.world, List.of()), g.world, g.x, g.y, g.z, g.owner);
        for (Thing b : boxes) {
            b.lamps.sort(Comparator.comparingDouble(l -> far(l, b)));
            for (int i = 0; i < b.lamps.size(); i++) {
                b.lamps.get(i).supplied = i < Numbers.LAMPS;
            }
        }
        for (Thing l : all.values()) if (l.kind == Thing.Kind.LAMP) wire(l);
        before = false;
        Map<String, List<double[]>> ways = new HashMap<>();
        for (Lines.Cable c : cables) {
            Node a = nodes.get(c.a()), b = nodes.get(c.b());
            if (a == null || b == null || a.soft() || b.soft()) continue;
            double[] w = {b.at.getX() - a.at.getX(), b.at.getZ() - a.at.getZ()};
            ways.computeIfAbsent(a.id, k -> new ArrayList<>()).add(w); ways.computeIfAbsent(b.id, k -> new ArrayList<>()).add(w);
        }
        for (Thing t : all.values()) if (t.kind == Thing.Kind.POLE || t.kind == Thing.Kind.TOWER) t.turn = Lines.turn(ways.getOrDefault(t.id, List.of()));
    }
    /** Until the first look at the files is over. Lamps from before 3.2.6 keep the switch that they had. */
    private boolean before;
    /** Finds the switch of a lamp. It may hang on another box. Power and meter are always those of the lamp's own box. */
    private void wire(Thing l) {
        Thing s = l.link == null ? null : all.get(l.link);
        if (s != null && (s.kind != Thing.Kind.SWITCH || !s.world.equals(l.world))) s = null;
        if (s == null && !Thing.NONE.equals(l.link) && (l.link == null || !lost.containsKey(l.link))) {
            // As the older versions did it: the nearest one of its box, and one floor up is further than the next room.
            if (before && l.box != null) s = l.box.switches.stream().min(Comparator.comparingDouble(k -> Math.hypot(Math.hypot(l.x - k.x, l.z - k.z), 3 * (l.y - k.y)))).orElse(null);
            l.link = s == null ? Thing.NONE : s.id;
            dirty = true;
        }
        l.listens = s;
        if (s != null) s.lamps.add(l);
    }
    /** Why this switch cannot get a wire to this lamp, or null. */
    String wire(Thing s, Thing l) {
        if (!s.world.equals(l.world)) return "They are in two different worlds";
        if (far(s, l) > Numbers.SWITCH) return "Too far away. A lamp may be " + (int) Numbers.SWITCH + " blocks from its switch";
        return grid.friendly(s.owner, l.owner) ? null : "They belong to two players who are not friends";
    }
    /** The lamp gets a wire to this switch and loses the one it had. Without a switch it is always on. */
    void wired(Thing l, Thing s) {
        if (l.listens != null) l.listens.lamps.remove(l);
        l.listens = s;
        l.link = s == null ? Thing.NONE : s.id;
        if (s != null) s.lamps.add(l);
        want(l);
        changed();
    }
    private static String machine(Lines.Cable c) { return c.b().startsWith("m") ? c.b().substring(1) : c.a().startsWith("m") ? c.a().substring(1) : null; }
    private boolean big(Lines.Cable c) { String id = machine(c); Node n = id == null ? null : nodes.get("m" + id); return n != null && n.both; }
    /** The cables of a big transformer wait while it is turned off, and hang on it again afterwards. */
    private void yard() {
        for (Lines.Cable c : List.copyOf(cables)) { String id = machine(c); if (id != null && !dock(c) && !nodes.containsKey("m" + id) && grid.away(id)) { cables.remove(c); waits.add(c); } }
        for (Lines.Cable c : List.copyOf(waits)) {
            Node a = nodes.get(c.a()), b = nodes.get(c.b());
            if (a != null && b != null) {
                waits.remove(c);
                // An older version may have hung something else there in the meantime.
                if (reach(a, b) > 0 && room(a, thick(a, b)) > 0 && room(b, thick(a, b)) > 0) cables.add(c);
            } else {
                String m = "m" + machine(c), t = c.a().equals(m) ? c.b() : c.a();
                if (!nodes.containsKey(m) && !grid.away(m.substring(1)) || !nodes.containsKey(t) && !lost.containsKey(t) && !noTowers) waits.remove(c);
            }
        }
    }
    private static double far(Thing a, Thing b) { return far(a, b.x, b.y, b.z); }
    private static double far(Thing a, int x, int y, int z) { return Math.sqrt(Math.pow(a.x - x, 2) + Math.pow(a.y - y, 2) + Math.pow(a.z - z, 2)); }
    private static boolean number(List<Thing> streets, int n) { for (Thing t : streets) if (t.number == n) return true; return false; }
    /** Every cable of the houses has its way, also after an older version forgot them. It stays the same, whatever is built later. */
    private void places(List<Thing> boxes) {
        Set<Lines.Cable> have = new LinkedHashSet<>();
        for (Lines.Cable c : cables) if (low(c.a(), c.b())) have.add(c);
        for (Thing b : boxes) if (b.link != null && all.containsKey(b.link)) have.add(new Lines.Cable(b.id, b.link));
        places.keySet().removeIf(c -> !have.contains(c) && !away.contains(c) && !lost.containsKey(c.a()) && !lost.containsKey(c.b()));
        for (Lines.Cable c : have) {
            if (places.containsKey(c)) continue;
            Thing a = all.get(c.a()), b = all.get(c.b());
            Way w = way(a, b);
            if (w.place != null) places.put(c, w.place); else if (a.kind == Thing.Kind.BOX) a.link = null; else if (b.kind == Thing.Kind.BOX) b.link = null; else cables.remove(c);
            dirty = true;
        }
    }
    private boolean low(String x, String y) { Thing a = all.get(x), b = all.get(y); return a != null && b != null && a.kind.low() && b.kind.low(); }
    /** From every street box along the hooks, so a hook knows which cable it is. */
    private void roots() {
        roots.clear();
        if (places.isEmpty()) return;
        Map<String, List<String>> next = new HashMap<>();
        for (Lines.Cable c : cables) if (low(c.a(), c.b())) { next.computeIfAbsent(c.a(), k -> new ArrayList<>()).add(c.b()); next.computeIfAbsent(c.b(), k -> new ArrayList<>()).add(c.a()); }
        Deque<String> todo = new ArrayDeque<>();
        places.forEach((c, p) -> { Thing a = all.get(c.a()), b = all.get(c.b()); if (p.n == 0 || a == null || b == null || a.kind == Thing.Kind.BOX || b.kind == Thing.Kind.BOX) return; Thing s = a.kind == Thing.Kind.STREET ? a : b, to = s == a ? b : a; if (roots.putIfAbsent(to.id, new Root(s, p.n)) == null) todo.add(to.id); });
        while (!todo.isEmpty()) { String at = todo.poll(); for (String n : next.getOrDefault(at, List.of())) { Thing t = all.get(n); if (t != null && t.kind != Thing.Kind.STREET && roots.putIfAbsent(n, roots.get(at)) == null) todo.add(n); } }
    }
    /** The nearest house box that supplies this place, or null. */
    private Thing box(Collection<Thing> boxes, Thing t) { return box(boxes, t.world, t.x, t.y, t.z, t.owner); }
    private Thing box(Collection<Thing> boxes, World world, int x, int y, int z, UUID owner) {
        Thing best = null;
        double least = Double.MAX_VALUE;
        for (Thing b : boxes) if (b.kind == Thing.Kind.BOX && b.world.equals(world) && Math.max(Math.abs(b.x - x), Math.max(Math.abs(b.y - y), Math.abs(b.z - z))) <= Numbers.AREA && grid.friendly(b.owner, owner)) { double d = far(b, x, y, z); if (d < least) { least = d; best = b; } }
        return best;
    }
    Thing box(Thing t) { return box(all.values(), t); }

    // ---- cables

    /** So many more cables can hang here. A substation has its own places for thick and for thin ones. */
    private int room(Node n, boolean thick) {
        int used = 0;
        for (Lines.Cable c : cables) if (c.at(n.id)) { Node o = nodes.get(c.a().equals(n.id) ? c.b() : c.a()); if (n.kind == Thing.Kind.DEPOT && o != null && o.soft()) continue; if (!n.both || o == null || thick(n, o) == thick) used++; }
        if (n.soft()) for (Thing b : all.values()) if (b.kind == Thing.Kind.BOX && n.id.equals(b.link)) used++;
        return most(n) - used;
    }
    /** So many cables with hooks leave this Depot Transformer. */
    int leads(Thing depot) { int n = 0; for (Lines.Cable c : cables) if (c.at(depot.id) && low(c.a(), c.b())) n++; return n; }
    int cablesOf(Thing t, boolean thick) { return most(nodes.get(t.id)) - room(nodes.get(t.id), thick); }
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
            // A pole far from a cave is still a first pole.
            if (d <= most + 22 && grid.friendly(n.owner, me.owner)) close.add(new Close(n, d, most));
        }
        if (close.isEmpty()) return new Plan(List.of(), null, true, null);
        // A tower that reaches a substation goes there, and not past it to the next tower.
        close.sort(Comparator.<Close>comparingInt(c -> me.kind == Thing.Kind.TOWER && c.node.both && c.far <= c.most ? 0 : 1).thenComparingDouble(Close::far));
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
            if (there ? room(me, thick) - (me.both ? thick ? thicks : thins : to.size()) <= 0 : (me.both ? thick ? thicks : thins : to.size()) >= most(me)) continue;
            Plant q = plants.get(group);
            // Two power stations never hang on one line.
            if (q != null && plant != null) { if (why == null && q != plant) why = "That line belongs to another power station"; continue; }
            if (room(n, thick) <= 0) { if (why == null) why = n.name() + " has " + most(n) + " cables already"; continue; }
            if (++looked > (thick ? 5 : 8)) break;
            String wall = between(n.end(thick), me.end(thick), true, thick);
            if (wall != null) { if (why == null) why = wall; continue; }
            to.add(n);
            if (thick) thicks++; else thins++;
            joined.add(group);
            if (q != null) plant = q;
        }
        return new Plan(to, to.isEmpty() ? why : null, to.isEmpty() && why == null, plant);
    }
    /** Iron bars and copper bars: a cable goes between them and is still seen. */
    static boolean bars(Material m) { return m.name().endsWith("_BARS"); }
    /** What stops a cable, for people, or null. Leaves and bars do not. */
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
            if (!k.isPassable() && !Tag.LEAVES.isTagged(k.getType()) && !bars(k.getType()) && !grid.machine(k) && (train || grid.nets.stream().noneMatch(net -> net.owns(k)))) return "The cable hits " + k.getType().getKey().getKey().replace('_', ' ') + " at " + k.getX() + " " + k.getY() + " " + k.getZ();
        }
        return null;
    }
    int cablesOf(Machine m, boolean thick) { Node n = nodes.get("m" + m.id); return n == null ? 0 : most(n) - room(n, thick); }
    /** The cables of one transformer go over to another one of the same station, those that reach it. @return how many */
    int move(Machine from, Machine to) {
        Node a = nodes.get("m" + from.id), b = nodes.get("m" + to.id);
        int n = 0;
        if (off || a == null || b == null) return 0;
        for (Lines.Cable c : List.copyOf(cables)) if (c.at(a.id)) {
            Node o = nodes.get(c.a().equals(a.id) ? c.b() : c.a());
            if (o == null || cables.contains(new Lines.Cable(o.id, b.id))) continue;
            boolean thick = thick(o, b);
            if (o.end(thick).distance(b.end(thick)) > reach(o, b) || room(b, thick) <= 0 || between(o.end(thick), b.end(thick), true, thick) != null) continue;
            cables.remove(c); cables.add(new Lines.Cable(o.id, b.id)); n++;
        }
        if (n > 0) changed();
        return n;
    }
    /** A transformer was placed: the poles beside it join. A big one also takes over the cables of the small one, and that one can go then. */
    int joinMachine(Machine m) {
        Node n = nodes.get("m" + m.id);
        if (off || n == null) return 0;
        int moved = 0;
        if (n.both && m.plant != null) for (Machine t : m.plant.of(Machine.Kind.TRANSFORMER)) moved += move(t, m);
        if (moved > 0) rebuild();
        for (Node k : plan(n, true).to) cables.add(new Lines.Cable(n.id, k.id));
        grid.rebuild();
        changed();
        return moved;
    }

    // ---- the cables of the houses

    private static Location end(Thing t) { return t.kind == Thing.Kind.BOX ? t.inlet() : t.kind == Thing.Kind.DEPOT ? t.outlet() : t.hook(); }
    /** The way of a cable between two things of the houses. A street box has 4 places, and the cable leaves it under it or at a side, where the way is free. */
    Way way(Thing a, Thing b) {
        // Always from the same end, or it would go around the corners in another way than was checked.
        if (b.kind == Thing.Kind.STREET || a.kind != Thing.Kind.STREET && a.id.compareTo(b.id) > 0) { Thing c = a; a = b; b = c; }
        Place have = places.get(new Lines.Cable(a.id, b.id));
        Location to = end(b);
        if (have != null) return new Way(bend(have.n == 0 ? end(a) : a.out(have.n, have.out), to, have.bend), have, null);
        if (a.kind != Thing.Kind.STREET) return best(a, b, end(a), to, 0, null);
        int n = 1;
        while (n <= Numbers.HOUSES && taken(a, n)) n++;
        if (n > Numbers.HOUSES) return new Way(List.of(), null, "This Street Box has " + Numbers.HOUSES + " cables already");
        int place = n;
        Thing box = a;
        List<Thing.Out> all = new ArrayList<>(List.of(Thing.Out.LEFT, Thing.Out.RIGHT, Thing.Out.BACK));
        all.sort(Comparator.comparingDouble(o -> box.out(place, o).distanceSquared(to)));
        boolean deep = to.getY() < a.y;
        all.add(deep ? 0 : 3, Thing.Out.UNDER);
        Way first = null;
        for (Thing.Out o : all) { Way w = best(a, b, a.out(n, o), to, n, o); if (w.wrong == null) return w; if (first == null) first = w; }
        return new Way(first.points, first.place, first.wrong + (deep ? ". Dig a shaft under the Street Box for it" : ""));
    }
    /** Straight when that is free, or else along the walls and around their corners. */
    private Way best(Thing a, Thing b, Location from, Location to, int n, Thing.Out out) {
        String wrong = null;
        // Under a street box it goes down first.
        for (int k : out == Thing.Out.UNDER ? DOWN : BENDS) { List<Location> l = bend(from, to, k); String no = blocked(l, a, b); if (no == null) return new Way(l, new Place(k, n, out), null); if (wrong == null) wrong = no; }
        return new Way(bend(from, to, 0), new Place(0, n, out), wrong);
    }
    private static final int[] BENDS = {0, 1, 2, 3, 4, 5, 6, 7, 8}, DOWN = {7, 3, 4, 0, 1, 2, 5, 6, 8};
    private static final int[][] ORDER = {{0, 1, 2}, {0, 2, 1}, {1, 0, 2}, {1, 2, 0}, {2, 0, 1}, {2, 1, 0}};
    /** 0: straight. 1 to 6: along x, y and z one after the other, in one of the six orders. 7: first up or down and then across, 8: the other way round. */
    static List<Location> bend(Location from, Location to, int how) {
        List<Location> l = new ArrayList<>(List.of(from));
        double[] at = {from.getX(), from.getY(), from.getZ()}, end = {to.getX(), to.getY(), to.getZ()};
        int[][] steps = how == 0 ? new int[0][] : how == 7 ? new int[][]{{1}} : how == 8 ? new int[][]{{0, 2}} : new int[][]{{ORDER[how - 1][0]}, {ORDER[how - 1][1]}};
        for (int[] s : steps) {
            for (int i : s) at[i] = end[i];
            Location p = new Location(from.getWorld(), at[0], at[1], at[2]);
            if (p.distanceSquared(l.getLast()) > 0.001) l.add(p);
        }
        if (l.size() > 1 && l.getLast().distanceSquared(to) < 0.001) l.removeLast();
        l.add(to);
        return l;
    }
    boolean used(Thing street, int n) { return taken(street, n); }
    private boolean taken(Thing street, int n) { for (Map.Entry<Lines.Cable, Place> e : places.entrySet()) if (e.getKey().at(street.id) && e.getValue().n == n) return true; return false; }
    /** What a cable of a house would go through, for people, or null. Nothing at all may be in its way, so all of it can be seen. */
    String blocked(List<Location> way, Thing a, Thing b) {
        for (int i = 1; i < way.size(); i++) {
            Location from = way.get(i - 1), to = way.get(i);
            World w = from.getWorld();
            String no = null;
            double first = 2;
            // Every block that the line touches, however little, and the first of them that is not free
            for (int x = low(from.getX(), to.getX()); x <= Math.max(from.getX(), to.getX()); x++)
                for (int y = low(from.getY(), to.getY()); y <= Math.max(from.getY(), to.getY()); y++)
                    for (int z = low(from.getZ(), to.getZ()); z <= Math.max(from.getZ(), to.getZ()); z++) {
                        double at = through(from, to, x, y, z, 0);
                        if (at < 0 || at >= first || !w.isChunkLoaded(x >> 4, z >> 4)) continue;
                        String wrong = blocks(w.getBlockAt(x, y, z), a, b);
                        if (wrong != null) { no = wrong; first = at; }
                    }
            if (no != null) return no;
        }
        return null;
    }
    private static int low(double p, double q) { return (int) Math.floor(Math.min(p, q)); }
    /** What people see of a cable between two things: it lies on the walls where that can be, and the checked way is only for what is left. */
    Hug look(Thing a, Thing b, Way w) {
        return Hug.find(a.world, a, b, near(a, b, w), k -> blocks(k, a, b), k -> { Thing t = at(k); return t != null ? t != a && t != b : !k.isEmpty(); });
    }
    /** The checked way, but up to the wall at a hook. */
    private List<Location> near(Thing a, Thing b, Way w) {
        if (b.kind == Thing.Kind.STREET || a.kind != Thing.Kind.STREET && a.id.compareTo(b.id) > 0) { Thing c = a; a = b; b = c; }
        if (w.points.isEmpty() || a.kind != Thing.Kind.HOOK && b.kind != Thing.Kind.HOOK) return w.points;
        List<Location> l = bend(a.kind == Thing.Kind.HOOK ? a.clip() : w.points.getFirst(), b.kind == Thing.Kind.HOOK ? b.clip() : w.points.getLast(), w.place == null ? 0 : w.place.bend);
        if (blocked(l, a, b) == null) return l;
        l = new ArrayList<>(w.points);
        if (a.kind == Thing.Kind.HOOK) l.addFirst(a.clip());
        if (b.kind == Thing.Kind.HOOK) l.addLast(b.clip());
        return l;
    }
    /** How the cables that somebody can see look now. */
    final Map<String, Hug> hugs = new HashMap<>();
    /** Walls come and go. A few seconds later the cable lies on what is there. */
    private void hug(long now) {
        if (hugs.isEmpty()) return;
        int left = 2;                                   // new searches in one second, so it is never a jerk
        for (String id : List.copyOf(hugs.keySet())) {
            if ((now + id.hashCode() & 7) != 0) continue;
            Sight s = wanted.get(id);
            Lines.Cable c = ends.get(id);
            Thing a = c == null ? null : all.get(c.a()), b = c == null ? null : all.get(c.b());
            if (s != null && s.cords != null && a != null && b != null && !hugs.get(id).good(k -> blocks(k, a, b))) { Hug was = hugs.get(id); List<Cords.Piece> l = s.cords.get(); if (!was.points.equals(hugs.get(id).points)) cords.put(id, l); if (--left == 0) return; }
        }
    }
    private final Map<String, Lines.Cable> ends = new HashMap<>();
    /** All ways that were found, also of cables that nobody sees now. */
    private final Map<String, Hug> known = new HashMap<>();
    private String blocks(Block k, Thing a, Thing b) {
        Thing t = at(k);
        if (t != null && (t == a || t == b || !t.kind.stands())) return null;
        for (PowerNet net : grid.nets) if (net.inTheWay(k) != null) return "The cable would hang in the way of the train";
        if (t != null || grid.at(k) != null) return "The cable hits a power machine at " + k.getX() + " " + k.getY() + " " + k.getZ();
        return k.isPassable() || bars(k.getType()) ? null : "The cable hits " + k.getType().getKey().getKey().replace('_', ' ') + " at " + k.getX() + " " + k.getY() + " " + k.getZ();
    }
    /** Does a cable of a house go through this block? Then nothing but bars is built there, or it could not be seen any more. */
    boolean cabled(Block b) {
        if (off) return false;
        for (Run r : runs) if (r.world.equals(b.getWorld()) && through(r.points, b)) return true;
        for (Hug h : hugs.values()) if (h.points.getFirst().getWorld().equals(b.getWorld()) && through(h.points, b)) return true;
        return false;
    }
    private static boolean through(List<Location> l, Block b) { for (int i = 1; i < l.size(); i++) if (through(l.get(i - 1), l.get(i), b.getX(), b.getY(), b.getZ(), Cords.WIDE / 2) >= 0) return true; return false; }
    /** Where the line from a to b comes into this block, 0 to 1, or -1 when it does not. w is half of how thick the line is. */
    static double through(Location a, Location b, int x, int y, int z, double w) {
        double in = 0, out = 1;
        double[] o = {a.getX(), a.getY(), a.getZ()}, d = {b.getX() - o[0], b.getY() - o[1], b.getZ() - o[2]}, low = {x - w, y - w, z - w};
        for (int i = 0; i < 3; i++) {
            if (Math.abs(d[i]) < 1e-9) { if (o[i] <= low[i] || o[i] >= low[i] + 1 + 2 * w) return -1; continue; }
            double p = (low[i] - o[i]) / d[i], q = (low[i] + 1 + 2 * w - o[i]) / d[i];
            in = Math.max(in, Math.min(p, q)); out = Math.min(out, Math.max(p, q));
        }
        return in < out ? in : -1;
    }
    /** The pole that gives power to a street box, or null. */
    Thing poleOf(Thing street) { for (Lines.Cable c : cables) if (c.at(street.id)) { Thing t = all.get(c.a().equals(street.id) ? c.b() : c.a()); if (t != null && t.kind == Thing.Kind.POLE) return t; } return null; }
    /** Why this pole and this street box do not join, for people, or null. One of them can be new. */
    String besides(Thing pole, Thing street) {
        if (!grid.friendly(pole.owner, street.owner)) return "They belong to two players who are not friends";
        if (!street.beside(pole)) return "The Street Box has to stand right beside the pole, with at most 1 block between them";
        if (poleOf(street) != null) return "This Street Box has a pole already";
        if (nodes.containsKey(pole.id) && room(nodes.get(pole.id), false) <= 0) return "The pole has " + Numbers.CABLES + " cables already";
        List<Location[]> l = street.down(pole);
        return blocked(List.of(l.get(2)[0], l.get(2)[1], l.get(3)[1]), pole, street);
    }
    /** The pole beside a new street box, or why there is none. */
    record Beside(Thing pole, String wrong) {}
    Beside beside(Thing street) {
        Thing best = null;
        String why = null;
        double least = Double.MAX_VALUE;
        for (Thing t : all.values()) if (t.kind == Thing.Kind.POLE && street.beside(t)) {
            String no = besides(t, street);
            double d = far(t, street) + (plant(t.id) == null ? 100 : 0);
            if (no != null) why = no; else if (d < least) { least = d; best = t; }
        }
        return new Beside(best, best != null ? null : why != null ? why : "Place it right beside a power pole, with at most 1 block between them");
    }
    /** Street boxes beside a new pole that have no pole yet. */
    List<Node> without(Thing pole) { List<Node> l = new ArrayList<>(); for (Thing t : all.values()) if (t.kind == Thing.Kind.STREET && l.size() < 2 && t.beside(pole) && besides(pole, t) == null) l.add(new Node(t)); return l; }

    /** So many house boxes hang together with this, also when no street box is there yet. */
    private int together(Thing t) {
        Thing s = root(t.id);
        if (s != null) return housesOf(s).size();
        String g = groups.get(t.id);
        if (t.kind == Thing.Kind.BOX || g == null) return t.kind == Thing.Kind.BOX ? 1 : 0;
        int n = 0;
        for (Thing b : all.values()) if (b.kind == Thing.Kind.BOX && b.link != null && g.equals(groups.get(b.link))) n++;
        return n;
    }
    private List<Thing> together(Thing t, boolean soft) { String g = this.soft.get(t.id); return g == null ? List.of(t) : all.values().stream().filter(k -> g.equals(this.soft.get(k.id))).toList(); }
    /** Why these two of the houses do not join, for people, or null. One of them can be new. */
    String low(Thing a, Thing b) {
        if (b.kind == Thing.Kind.BOX) { Thing c = a; a = b; b = c; }
        if (!a.world.equals(b.world)) return "They are in two worlds";
        if (b.kind == Thing.Kind.BOX) return "Two house boxes cannot be joined. Take a hook or a junction box";
        if (!grid.friendly(a.owner, b.owner)) return "They belong to two players who are not friends";
        if (a.kind == Thing.Kind.STREET && b.kind == Thing.Kind.STREET) return "Two Street Boxes cannot be joined. Each one needs a pole beside it";
        double far = (a.kind == Thing.Kind.STREET ? a.out(1, Thing.Out.UNDER) : end(a)).distance(b.kind == Thing.Kind.STREET ? b.out(1, Thing.Out.UNDER) : end(b));
        if (far > Numbers.HOOKS) return "It is " + (int) Math.ceil(far) + " blocks away. This cable reaches " + (int) Numbers.HOOKS;
        for (Thing t : List.of(a, b)) if (t.kind == Thing.Kind.DEPOT && leads(t) >= Numbers.DEPOT_CABLES) return "The Depot Transformer has " + Numbers.DEPOT_CABLES + " cables for the hall already. Take a junction box";
        for (Thing t : List.of(a, b)) if ((t.kind == Thing.Kind.RACK || t.kind == Thing.Kind.PANEL) && nodes.containsKey(t.id) && room(nodes.get(t.id), false) <= 0) return "The " + t.kind.item.name + " has 2 cables already";
        for (Thing t : List.of(a, b)) if (t.kind != Thing.Kind.BOX && t.kind != Thing.Kind.STREET && t.kind != Thing.Kind.DEPOT && nodes.containsKey(t.id) && room(nodes.get(t.id), false) <= 0) return t.kind == Thing.Kind.HOOK ? "This hook has 2 cables already. Take a junction box here" : "The junction box has " + Numbers.JUNCTION_CABLES + " cables already";
        // A depot has its own cables, and no house hangs on them.
        Set<Thing> both = new HashSet<>(together(a, true));
        boolean known = both.contains(b);
        both.addAll(together(b, true));
        if (both.stream().anyMatch(t -> t.kind.depot())) {
            if (known) return "They hang together already";
            if (both.stream().anyMatch(t -> t.kind == Thing.Kind.BOX || t.kind == Thing.Kind.STREET)) return "This cable is for the train depot. A house needs one from a Street Box";
            if (both.stream().filter(t -> t.kind == Thing.Kind.DEPOT).count() > 1) return "They belong to two depots";
            if (both.stream().filter(t -> t.kind == Thing.Kind.RACK).count() > Numbers.RACKS) return "One depot takes " + Numbers.RACKS + " batteries, that is the most";
            return way(a, b).wrong;
        }
        Thing p = root(a.id), q = root(b.id);
        if (a.kind != Thing.Kind.BOX) {
            if (p != null && q != null) return p == q ? "They hang on the same Street Box already" : "They belong to two Street Boxes";
            if (p == null && q == null && groups.get(a.id) != null && groups.get(a.id).equals(groups.get(b.id))) return "They hang together already";
        }
        // A house that hangs there already only gets another way.
        int more = a.kind == Thing.Kind.BOX && a.link != null && (q != null ? root(a.link) == q : Objects.equals(groups.get(a.link), groups.get(b.id))) ? 0 : together(a);
        if (more + together(b) > Numbers.HOUSES) return "One Street Box is only for " + Numbers.HOUSES + " houses. Place another one";
        return way(a, b).wrong;
    }
    /** Two things that a player clicked. off: they are joined already, so this takes the cable away. */
    record Tie(String a, String b, boolean off, String wrong, double far) {}
    /** Can a cable end at this? */
    static boolean ends(Thing t) { return t.kind.node() || t.kind == Thing.Kind.BOX; }
    UUID ownerOf(String id) { Thing t = all.get(id); return t != null ? t.owner : nodes.containsKey(id) ? nodes.get(id).owner : null; }
    Tie tie(String a, String b) {
        Thing x = all.get(a), y = all.get(b);
        boolean boxA = x != null && x.kind == Thing.Kind.BOX, boxB = y != null && y.kind == Thing.Kind.BOX;
        if (cables.contains(new Lines.Cable(a, b)) || boxA && b.equals(x.link) || boxB && a.equals(y.link)) return new Tie(a, b, true, null, 0);
        // The Depot Transformer has other places for the cables of poles than for those with hooks.
        boolean softA = boxA || x != null && x.kind.soft(), softB = boxB || y != null && y.kind.soft(), lowA = softA || x != null && x.kind.low() && softB, lowB = softB || y != null && y.kind.low() && softA;
        Location p = x == null || !lowA ? nodes.get(a).at : end(x), q = y == null || !lowB ? nodes.get(b).at : end(y);
        boolean near = p.getWorld().equals(q.getWorld());
        String wrong;
        if (!near) wrong = "They are in two worlds";
        else if (lowA && lowB) wrong = low(x, y);
        else if (lowA || lowB) {
            Thing low = lowA ? x : y, high = lowA ? y : x;
            wrong = high == null || high.kind != Thing.Kind.POLE ? "No cable goes between these two" : low.kind == Thing.Kind.RACK || low.kind == Thing.Kind.PANEL ? "It gets its power from the Depot Transformer, with Cable Hooks" : low.kind != Thing.Kind.STREET ? "A pole gives no power to a house. Place a Street Box beside it and start there" : besides(high, low);
        } else wrong = !grid.friendly(ownerOf(a), ownerOf(b)) ? "They belong to two players who are not friends" : line(nodes.get(a), nodes.get(b));
        return new Tie(a, b, false, wrong, near ? p.distance(q) : 0);
    }
    private String line(Node a, Node b) {
        boolean thick = thick(a, b);
        double most = reach(a, b), far = a.end(thick).distance(b.end(thick));
        if (most == 0) return "No cable goes between these two";
        if (far > most) return "It is " + (int) Math.ceil(far) + " blocks away. This cable reaches " + (int) most;
        Plant p = plant(a.id), q = plant(b.id);
        if (p != null && q != null && p != q) return "They belong to two power stations";
        for (Node n : List.of(a, b)) if (room(n, thick) <= 0) return n.name() + " has " + most(n) + " cables already";
        return between(a.end(thick), b.end(thick), true, thick);
    }
    /** Has to be checked. */
    void join(Tie t) {
        Thing x = all.get(t.a), y = all.get(t.b), box = x != null && x.kind == Thing.Kind.BOX ? x : y != null && y.kind == Thing.Kind.BOX ? y : null;
        if (box != null) box.link = box == x ? t.b : t.a; else cables.add(new Lines.Cable(t.a, t.b));
        joined();
    }
    void part(Tie t) {
        cables.remove(new Lines.Cable(t.a, t.b));
        for (String id : List.of(t.a, t.b)) { Thing b = all.get(id); if (b != null && b.kind == Thing.Kind.BOX) b.link = null; }
        joined();
    }
    private void joined() { if (feeders().isEmpty()) { rebuild(); sights(); } else grid.rebuild(); changed(); second(false); }

    // ---- building. The land has to be loaded and checked.

    void add(Thing t, List<Node> to) {
        all.put(t.id, t);
        for (Node n : to) cables.add(new Lines.Cable(t.id, n.id));
        if (t.kind.stands() && t.kind != Thing.Kind.POLE && t.kind != Thing.Kind.RAIL) t.mow();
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
    /** The small transformer of an older version comes off. */
    void unhang(Thing pole) { pole.small = null; pole.smallFree = false; sights(); changed(); second(false); }
    /** Its wall is gone. */
    private void fall(Thing t) {
        remove(t);
        if (!t.free) t.world.dropItemNaturally(t.foot().add(0, 0.3, 0), t.item().make(1));
    }

    // ---- once a second

    private static long key(int x, int z) { return (long) x << 32 | z & 0xffffffffL; }
    /** Sorts everything by chunks, so finding what is near a player costs the same with ten houses and with a thousand. */
    void sights() {
        areas.clear();
        drawn.clear();
        List<Run> all = new ArrayList<>();
        changed = true;
        for (Thing t : this.all.values()) {
            Area a = areas.computeIfAbsent(t.world, w -> new HashMap<>()).computeIfAbsent(key(t.x >> 4, t.z >> 4), k -> new Area());
            a.things.add(t);
            drawn.add(t.id);
            (t.kind.stands() ? a.far : a.close).add(new Sight(t.id, t.kind == Thing.Kind.POLE || t.kind == Thing.Kind.TOWER ? t.model() + Math.round(t.turn * 1000) : "", t::looks, null));
            if (t.kind == Thing.Kind.BOX && t.link != null && this.all.containsKey(t.link)) seen("h" + t.id, t, this.all.get(t.link), all);
            if ((t.kind == Thing.Kind.RAIL || t.kind == Thing.Kind.DEPOT) && t.wire != null) cable("h" + t.id, "power_lead", t.out(), t.wire);
        }
        for (Guest g : guests.values()) areas.computeIfAbsent(g.world, w -> new HashMap<>()).computeIfAbsent(key(g.x >> 4, g.z >> 4), k -> new Area()).guests.add(g);
        for (Lines.Cable c : cables) {
            Node a = nodes.get(c.a()), b = nodes.get(c.b());
            if (a == null || b == null) continue;
            if (a.soft() || b.soft()) { seen(c.a() + " " + c.b(), this.all.get(a.id), this.all.get(b.id), all); continue; }
            if (thick(a, b)) { wires(c.a() + " " + c.b(), a, b); continue; }
            boolean pa = pole(a.id), pb = pole(b.id);
            // The narrow end of the model is at the far end of the way.
            if (pa) cable(c.a() + " " + c.b(), pb ? "power_cable" : "power_join", a.at, b.at); else cable(c.a() + " " + c.b(), "power_join", b.at, a.at);
        }
        runs = all;
        known.keySet().retainAll(drawn);
    }
    /** A cable that everybody sees: from a pole to its street box, or between two things of the houses. */
    private void seen(String id, Thing a, Thing b, List<Run> all) {
        if (a == null || b == null) return;
        Location at;
        String spec;
        java.util.function.Supplier<List<Cords.Piece>> make;
        if (a.kind == Thing.Kind.POLE || b.kind == Thing.Kind.POLE) {
            Thing pole = a.kind == Thing.Kind.POLE ? a : b, street = pole == a ? b : a;
            List<Location[]> d = street.down(pole);
            at = d.get(3)[0];
            List<Location> down = List.of(d.get(2)[0], d.get(2)[1], d.get(3)[1]);
            all.add(new Run(pole.world, down));
            spec = d.get(0)[0].toVector() + " " + points(down);
            make = () -> { List<Cords.Piece> l = Cords.along(down); for (Location[] p : d.subList(0, 2)) l.add(Cords.Piece.line(p[0], p[1])); return l; };
        } else {
            Way w = way(a, b);
            if (w.points.isEmpty()) return;
            at = w.points.getFirst();
            all.add(new Run(a.world, w.points));
            Thing street = a.kind == Thing.Kind.STREET ? a : b;
            spec = points(w.points) + w.place + street.face;
            make = () -> {
                // Whoever comes back finds the same way again, without a new search.
                List<Location> plain = near(a, b, w);
                Hug hug = known.get(id);
                if (hug == null || !hug.old.equals(plain) || !hug.good(k -> blocks(k, a, b))) known.put(id, hug = look(a, b, w));
                hugs.put(id, hug);
                ends.put(id, new Lines.Cable(a.id, b.id));
                List<Cords.Piece> l = Cords.along(hug);
                if (w.place == null || w.place.n == 0) return l;
                // The number stands beside the start of the cable.
                Vector go = w.points.get(1).toVector().subtract(at.toVector());
                Location n = at.clone().add(go.multiply(Math.min(0.5, 0.35 / Math.max(0.01, go.length()))));
                l.add(Cords.Piece.label(w.place.out == Thing.Out.UNDER ? n.add(street.face.getDirection().multiply(0.14)) : n.add(0, 0.08, 0), "" + w.place.n, 0.4f));
                return l;
            };
        }
        drawn.add(id);
        areas.computeIfAbsent(at.getWorld(), w -> new HashMap<>()).computeIfAbsent(key(at.getBlockX() >> 4, at.getBlockZ() >> 4), k -> new Area()).close.add(new Sight(id, spec, List::of, make));
    }
    private static String points(List<Location> l) { StringBuilder s = new StringBuilder(); for (Location p : l) s.append(p.toVector()).append(' '); return s.toString(); }
    private boolean pole(String id) { Thing t = all.get(id); return t != null && t.kind == Thing.Kind.POLE; }
    /** The four thick cables between two towers, or from a tower to a substation or the big transformer. */
    private void wires(String id, Node a, Node b) {
        List<Location> p = ends(a), q = ends(b);
        // Side by side, so they never cross.
        if (p.get(3).toVector().subtract(p.get(0).toVector()).dot(q.get(3).toVector().subtract(q.get(0).toVector())) < 0) q = q.reversed();
        List<Location> to = q;
        drawn.add(id);
        Location mid = a.high.clone().add(b.high).multiply(0.5);
        areas.computeIfAbsent(mid.getWorld(), w -> new HashMap<>()).computeIfAbsent(key(mid.getBlockX() >> 4, mid.getBlockZ() >> 4), k -> new Area()).far.add(new Sight(id, p + "" + to, () -> {
            List<Look> l = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                Vector way = to.get(i).toVector().subtract(p.get(i).toVector());
                double long_ = way.length(), sag = Lines.heavy(long_);
                l.add(Look.hanging(p.get(i).clone().add(way.clone().multiply(0.5)), way, sag, sag < 1.6 ? "power_wire" : sag < 3.6 ? "power_wire_b" : "power_wire_c", Look.turn(way), new Vector3f(3, (float) (3 * sag), (float) (3 * long_ / 8)), 1.75f));
            }
            return l;
        }, null));
    }
    private List<Location> ends(Node n) {
        if (n.kind != null) return all.get(n.id).ends();
        return machines.get(n.id).ends();
    }
    private void cable(String id, String model, Location from, Location to) {
        Vector way = to.toVector().subtract(from.toVector());
        double l = way.length();
        if (l < 0.3) return;
        drawn.add(id);
        Location mid = from.clone().add(way.clone().multiply(0.5));
        areas.computeIfAbsent(from.getWorld(), w -> new HashMap<>()).computeIfAbsent(key(mid.getBlockX() >> 4, mid.getBlockZ() >> 4), k -> new Area()).far
            .add(new Sight(id, model + from.toVector() + to.toVector(), () -> List.of(Look.hanging(mid, way, Lines.sag(l), model, Look.turn(way), new Vector3f(3, (float) (3 * Lines.sag(l)), (float) (3 * l / 8)), 1.75f)), null));
    }

    void second() { second(true); }
    /** pay is false when it only has to look right at once. */
    private void second(boolean pay) {
        if (pay) seconds++;
        if (pay && seconds % 30 == 0) day = java.time.LocalDate.now().toString();
        if (pay && !metered.isEmpty()) metered.removeIf(b -> { b.guests = b.taking; b.taking = 0; return b.guests == 0; });
        if (pay && !noDebts && !owed.isEmpty() && seconds % 3 == 0) repay();
        if (grid.old.changed) { grid.old.changed = false; dirty = true; }
        if (pay && dirty && seconds % 5 == 0 || pay && seconds % 300 == 0 && !all.isEmpty()) saveSoon();
        if (off || areas.isEmpty() && specs.isEmpty() && unclean.isEmpty() && leavingBlocks.isEmpty()) return;
        look();
        for (Thing t : near) {
            if (!t.loaded()) continue;
            if (!unseen.isEmpty() && unseen.remove(t)) t.build();
            if (t.kind == Thing.Kind.BOX) house(t, pay);
            // A quiet hum, only while there is power and somebody is near.
            if (pay && t.kind == Thing.Kind.STATION && seconds % 4 == 0) { Plant p = plant(t.id); if (p != null && p.live()) t.world.playSound(t.high(), Sound.BLOCK_BEACON_AMBIENT, SoundCategory.BLOCKS, 0.5f, 0.6f); }
            if (t.kind == Thing.Kind.RAIL) { Plant p = plant(t.id); t.power = p != null && p.live() && t.wire != null; }
            if (t.kind.depot()) {
                Depot d = depotOf(t);
                t.power = d != null && (d.mains() || d.battery());
                if (t.kind == Thing.Kind.BEACON) t.lit = d != null && d.battery();
                if (pay && t.kind == Thing.Kind.DEPOT && seconds % 4 == 0 && d.mains()) t.world.playSound(t.high(), Sound.BLOCK_BEACON_AMBIENT, SoundCategory.BLOCKS, 0.5f, 0.6f);
            }
            if (t.kind == Thing.Kind.JUNCTION || t.kind == Thing.Kind.STREET) { Plant p = plant(t.id); t.power = p != null && p.live(); }
        }
        if (pay && seconds % 10 == 0) for (Thing t : near) {
            Machine.Pos h = t.holder();
            if (h != null && t.world.isChunkLoaded(h.x() >> 4, h.z() >> 4) && t.world.getBlockAt(h.x(), h.y(), h.z()).isEmpty()) { fall(t); break; }
        }
        if (pay && !unsure.isEmpty() && seconds % 5 == 0) look2();
        for (Guest g : nearGuests) tell(g, check(g));
        for (Thing t : near) if (t.kind == Thing.Kind.LAMP) want(t);
        pictures(pay);
        if (pay && !leavingBlocks.isEmpty()) sweep();
        if (pay && !unclean.isEmpty()) unclean.removeIf(t -> { if (!t.loaded()) return false; t.clear(b -> !grid.machine(b) && grid.nets.stream().noneMatch(n -> n.owns(b))); return true; });
    }
    /** Old cables were not checked as strictly, so a wall could hide a part of them. */
    private void look2() {
        for (Lines.Cable c : List.copyOf(unsure)) {
            Thing a = all.get(c.a()), b = all.get(c.b());
            if (a != null && b != null && !(a.loaded() && b.loaded())) continue;
            if (a == null || b == null) { if (!lost.containsKey(c.a()) && !lost.containsKey(c.b())) unsure.remove(c); continue; }
            unsure.remove(c);
            dirty = true;
            // Its way was worked out when nobody could look at the blocks.
            Place was = places.remove(c);
            Way w = way(a, b);
            if (w.wrong == null) { places.put(c, w.place); if (!w.place.equals(was)) sights(); continue; }
            String no = w.wrong;
            part(new Tie(a.id, b.id, true, null, 0));
            plugin.getLogger().info("An old cable was not to be seen the whole way, so it was taken off. " + no);
            Player p = Bukkit.getPlayer(a.owner);
            if (p != null) Builder.say(p, "An old cable went through a block, so it was taken off. " + no, false);
        }
    }
    /** What the hidden cables had cost. Written down at once, so nobody gets it twice. */
    private void repay() {
        for (UUID who : List.copyOf(owed.keySet())) {
            Player p = Bukkit.getPlayer(who);
            if (p == null) continue;
            int[] n = owed.remove(who);
            save();
            give(p, Material.COPPER_INGOT, n[0]); give(p, Material.IRON_INGOT, n[1]); give(p, Material.SMOOTH_STONE, n[2]);
            Builder.say(p, "Hidden cables are gone now. You got back " + n[0] + " copper" + (n[1] > 0 ? ", " + n[1] + " iron and " + n[2] + " smooth stone" : "") + ". A house needs a Street Box beside a pole now, and a cable that you can see", true);
        }
    }
    private static void give(Player p, Material m, int n) { for (; n > 0; n -= 64) for (ItemStack left : p.getInventory().addItem(new ItemStack(m, Math.min(64, n))).values()) p.getWorld().dropItem(p.getLocation(), left); }
    private void look() {
        Map<World, Set<Long>> now = new HashMap<>();
        for (World w : areas.keySet()) for (Player p : w.getPlayers()) { Location l = p.getLocation(); now.computeIfAbsent(w, k -> new HashSet<>()).add(key(l.getBlockX() >> 4, l.getBlockZ() >> 4)); }
        if (!changed && now.equals(stood)) return;
        changed = false;
        stood = now;
        Map<String, Sight> want = new LinkedHashMap<>();
        Set<Thing> close = new LinkedHashSet<>();
        Set<Guest> visited = new LinkedHashSet<>();
        now.forEach((w, at) -> {
            Map<Long, Area> in = areas.get(w);
            for (long k : at) for (int dx = -FAR; dx <= FAR; dx++) for (int dz = -FAR; dz <= FAR; dz++) {
                Area a = in.get(key((int) (k >> 32) + dx, (int) k + dz));
                if (a == null) continue;
                for (Sight s : a.far) want.put(s.id, s);
                if (Math.max(Math.abs(dx), Math.abs(dz)) <= CLOSE) { for (Sight s : a.close) want.put(s.id, s); close.addAll(a.things); visited.addAll(a.guests); }
            }
        });
        wanted = want;
        near = List.copyOf(close);
        nearGuests = List.copyOf(visited);
    }
    private void pictures(boolean pay) {
        for (Sight s : wanted.values()) if (!s.spec.equals(specs.get(s.id))) { specs.put(s.id, s.spec); looks.put(s.id, s.make.get()); if (s.cords != null) cords.put(s.id, s.cords.get()); }
        // Somebody who walks to and fro at the edge does not make them come and go.
        for (String id : List.copyOf(specs.keySet())) {
            if (wanted.containsKey(id)) { leaving.remove(id); continue; }
            if (drawn.contains(id) && (!pay ? leaving.getOrDefault(id, 0) : leaving.merge(id, 1, Integer::sum)) < 10) continue;
            leaving.remove(id); specs.remove(id); looks.remove(id); cords.remove(id); hugs.remove(id); ends.remove(id);
        }
        if (pay) { hug(seconds); looks.check(); cords.check(); }
        for (Thing t : near) if (t.kind != Thing.Kind.POLE) show(t);
    }
    /** All pictures of what is built. When something is not in here its picture goes at once. */
    private final Set<String> drawn = new HashSet<>();
    private void show(Thing t) { List<Look> l = looks.get(t.id); if (l.isEmpty()) return; l.getFirst().show(t.model()); if (l.size() > 1 && t.kind == Thing.Kind.BOX) l.get(1).text(net.kyori.adventure.text.Component.text(t.power ? watts(watts(t)) : t.on ? "no power" : "off", t.power ? GREEN : RED)); else if (l.size() > 1 && t.kind == Thing.Kind.STREET) l.get(1).text(sign(t)); else if (l.size() > 1 && t.kind == Thing.Kind.PANEL) l.get(1).text(screen(t)); }
    private static final net.kyori.adventure.text.format.TextColor GREEN = net.kyori.adventure.text.format.TextColor.color(0x78F08C), RED = net.kyori.adventure.text.format.TextColor.color(0xFF6E60), GREY = net.kyori.adventure.text.format.TextColor.color(0x9AA0AA);
    /** The big screen of the control room. */
    private net.kyori.adventure.text.Component screen(Thing panel) {
        Depot d = depotOf(panel);
        if (d == null) return net.kyori.adventure.text.Component.text("TRAIN DEPOT\nNo cable from a\nDepot Transformer", GREY);
        boolean battery = d.battery(), mains = d.mains();
        var c = net.kyori.adventure.text.Component.text("TRAIN DEPOT\n", WHITE).append(net.kyori.adventure.text.Component.text(battery ? "ON BATTERY\n" : mains ? "Power station: on\n" : "NO POWER\n", mains && !battery ? GREEN : RED));
        c = c.append(net.kyori.adventure.text.Component.text(d.racks.isEmpty() ? "No battery\n" : "Battery " + d.percent() + " %, " + (d.minutes() < 1 ? "under 1" : Math.round(d.minutes())) + " min\n", d.racks.isEmpty() || d.percent() < 25 ? RED : GREEN));
        return c.append(net.kyori.adventure.text.Component.text(d.thing.wire == null ? "No wire pole" : d.thing.on ? "Wire on, " + watts(1000 * d.use()) : "Wire off", d.thing.wire != null && d.thing.on ? GREEN : RED));
    }
    private static final net.kyori.adventure.text.format.TextColor WHITE = net.kyori.adventure.text.format.TextColor.color(0xF2F4F8);
    /** The number of a street box and its 4 places. Green ones have a cable. */
    private net.kyori.adventure.text.Component sign(Thing street) {
        var c = net.kyori.adventure.text.Component.text("Street Box " + street.number + "\n");
        for (int n = 1; n <= Numbers.HOUSES; n++) c = c.append(net.kyori.adventure.text.Component.text(n + (n < Numbers.HOUSES ? "  " : ""), taken(street, n) ? GREEN : GREY));
        return c;
    }

    // ---- power

    /** How many lamps would burn when there is power. */
    static int burning(Thing box) { int n = 0; for (int i = 0; i < Math.min(Numbers.LAMPS, box.lamps.size()); i++) if (switchedOn(box.lamps.get(i))) n++; return n; }
    static boolean switchedOn(Thing lamp) { return lamp.listens == null || lamp.listens.on; }
    /** Why this house has no power, for people, or null. */
    private String missing(Thing b) {
        if (!b.on) return "The main switch is off";
        if (b.link == null) {
            return "No cable comes here. Take a Cable Connector, click a hook or a Street Box, then this box";
        }
        if (root(b.link) == null) return "Its cable does not come from a Street Box";
        Plant p = plantOf(b);
        if (p == null) return "The line to the power station is broken or not finished";
        if (p.dark() != null) return p.dark();
        if (Lines.enough(b.power, p.store.stored, !p.nets.isEmpty())) return null;
        return p.nets.isEmpty() ? "The power station is empty. It needs fuel" : "The store is at " + (int) (100 * p.store.stored / Store.MOST) + " %. The train goes first, houses come back at " + (int) (100 * Numbers.HOUSE_BACK) + " %";
    }
    private void house(Thing b, boolean pay) {
        String why = missing(b);
        double need = burning(b) * Numbers.LAMP;
        if (why == null && pay && need > 0) { double got = plantOf(b).take(b, need); count(b, got); if (got < need * 0.99) why = "The power station is empty. It needs fuel"; }
        b.why = why;
        b.power = why == null;
        Plant from = plantOf(b);
        b.dim = from != null && from.works != null && from.works.steam.flicker;
    }
    /** Its meter. */
    private void count(Thing b, double much) { if (!day.equals(b.day)) { b.day = day; b.today = 0; } b.today += much; b.total += much; }
    double today(Thing b) { return day.equals(b.day) ? b.today : 0; }
    private void want(Thing l) { if (burns(l) != l.lit && todo.add(l)) work(false); }
    private static boolean burns(Thing l) { return l.box != null && l.box.power && !l.box.dim && switchedOn(l) && l.supplied; }
    /** Changes a few lamps in every tick, so a whole house never makes one big wave of light. It only runs while there is something to do. */
    private void work(boolean again) {
        if (working) return;
        working = true;
        // From inside of step() it has to wait for the next tick. A task without a wait still runs in this one.
        if (again) Bukkit.getScheduler().runTaskLater(plugin, this::step, 1); else Bukkit.getScheduler().runTask(plugin, this::step);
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
        if (!todo.isEmpty()) work(true);
    }

    /** Somebody pressed a light switch or a main switch. */
    boolean flip(Thing t) {
        if (Bukkit.getCurrentTick() - t.flipped < 8) return false;
        t.flipped = Bukkit.getCurrentTick();
        t.on = !t.on;
        show(t);
        Set<Thing> boxes = new LinkedHashSet<>();
        if (t.kind == Thing.Kind.BOX) boxes.add(t); else for (Thing l : t.lamps) if (l.box != null) boxes.add(l.box);
        for (Thing box : boxes) { house(box, false); show(box); }
        t.lamps.forEach(this::want);
        if (t.kind == Thing.Kind.BOX) for (Guest g : List.copyOf(guests.values())) if (g.box == t) tell(g, check(g));
        changed();
        return true;
    }

    // ---- things of other plugins. They are never saved here, so an older version finds nothing that it does not know.

    void join(PowerPlace who) {
        Guest g = new Guest(who);
        guests.put(who, g);
        g.box = box(all.values(), g.world, g.x, g.y, g.z, g.owner);
        sights();
        g.why = check(g);
        call(g);
    }
    void leave(PowerPlace who) { if (guests.remove(who) != null) sights(); }
    String missing(PowerPlace who) { Guest g = guests.get(who); return g == null ? "It is not joined" : check(g); }
    double take(PowerPlace who, double much) {
        Guest g = guests.get(who);
        if (g == null) return 0;
        String why = check(g);
        double got = why == null ? plantOf(g.box).take(who, much) : 0;
        if (got > 0) { g.box.taking += got; metered.add(g.box); count(g.box, got); }
        if (why == null && got < much * 0.99) why = "The power station is empty. It needs fuel";
        tell(g, why);
        return got;
    }
    /** The box may be far from every player. Then nobody has looked at it for a while, so it is always worked out again. */
    private String check(Guest g) {
        if (broken) return "The power for houses does not work now. An admin has to look at the log";
        if (off) return "The power for houses is turned off";
        if (g.box == null) return "There is no house box within " + (int) Numbers.AREA + " blocks";
        house(g.box, false);
        return g.box.why;
    }
    private void tell(Guest g, String why) {
        if (Objects.equals(why, g.why)) return;
        g.why = why;
        call(g);
    }
    /** A fault over there must not stop the lamps here. */
    private void call(Guest g) { try { g.who.power(g.why == null, g.why); } catch (RuntimeException | LinkageError e) { plugin.getLogger().log(Level.WARNING, g.who.name() + " had a fault with its power", e); } }
    int guests() { return guests.size(); }

    // ---- for admins

    /** Takes everything of cables.yml out of the world and lets the file rest, for going back to 2.0. That version would leave the solid blocks of street boxes there. Or brings it back. @return how many things, or -1 */
    int turnCables(boolean on) {
        if (broken || noCables || off) return -1;
        if (resting != on) return 0;
        if (on) {
            try { loadCables(true); } catch (Exception e) { noCables = true; plugin.getLogger().log(Level.SEVERE, "cables.yml could not be read", e); grid.rebuild(); return -1; }
            if (!noDepots) tryDepots(true);
            leavingBlocks.clear();
            finish();
            grid.rebuild();
            save();
            return (int) all.values().stream().filter(t -> t.kind.fresh() || t.kind.depot()).count();
        }
        save();
        if (cablesFile().exists()) try {
            YamlConfiguration c = new YamlConfiguration();
            c.load(cablesFile());
            c.set("off", true);
            File next = new File(folder, "cables.new");
            c.save(next);
            Files.move(next.toPath(), cablesFile().toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | InvalidConfigurationException e) { plugin.getLogger().log(Level.WARNING, "Could not turn off the cables", e); return -1; }
        resting = true;
        int n = 0;
        for (Thing t : List.copyOf(all.values())) {
            if (t.kind == Thing.Kind.BOX) t.link = null;
            if (!t.kind.fresh() && !t.kind.depot()) continue;
            all.remove(t.id); unseen.remove(t); leavingBlocks.add(t); n++;
            // The land is loaded for a moment, then the blocks go.
            for (long c : t.chunks()) if (!t.world.isChunkLoaded((int) (c >> 32), (int) c)) t.world.getChunkAtAsync((int) (c >> 32), (int) c);
        }
        gone.values().removeIf(t -> { if (!t.kind.fresh() && !t.kind.depot()) return false; if (unclean.remove(t)) leavingBlocks.add(t); return true; });
        lost.values().removeIf(s -> fresh(s) || depot(s));
        away.clear();
        awayBoxes.clear(); awayMeters.clear(); places.clear(); unsure.clear(); owed.clear();
        grid.rebuild();
        // After that, so their places are free.
        sweep();
        save();
        return n;
    }
    private void sweep() { leavingBlocks.removeIf(t -> { if (!t.loaded()) return false; t.clear(b -> !grid.machine(b) && grid.nets.stream().noneMatch(n -> n.owns(b))); return true; }); }
    int leaving() { return leavingBlocks.size(); }

    /** Takes everything out of the world and keeps the list, for example before going back to an older version. Or puts it back. */
    void turn(boolean on) {
        if (off != on || broken) return;
        off = !on;
        if (on) { unseen.addAll(all.values()); grid.rebuild(); for (Guest g : List.copyOf(guests.values())) tell(g, check(g)); save(); return; }
        looks.clear(); cords.clear(); hugs.clear(); ends.clear(); known.clear(); specs.clear(); leaving.clear(); todo.clear();
        for (Guest g : List.copyOf(guests.values())) tell(g, check(g));
        Map<World, Map<Long, List<Thing>>> by = new HashMap<>();
        for (Thing t : all.values()) { t.lit = false; by.computeIfAbsent(t.world, w -> new HashMap<>()).computeIfAbsent(key(t.x >> 4, t.z >> 4), k -> new ArrayList<>()).add(t); }
        by.forEach((w, m) -> m.forEach((k, l) -> { if (w.isChunkLoaded((int) (k >> 32), (int) (long) k)) l.forEach(Thing::clear); else w.getChunkAtAsync((int) (k >> 32), (int) (long) k).thenAccept(c -> { if (off) l.forEach(Thing::clear); }); }));
        save();
    }
}
