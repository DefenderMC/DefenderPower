package smp.defender.power;

import java.util.*;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.*;
import org.bukkit.block.Container;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.Inventory;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import smp.defender.common.*;
import smp.defender.power.api.PowerNet;

/** The screen of the control desk. */
final class PowerScreen extends Canvas implements Listener {
    private static final TextColor WHITE = TextColor.color(0xFFFFFF), GOLD = TextColor.color(0xF8C43C), GREEN = TextColor.color(0x78DC82), RED = TextColor.color(0xFF968C), GREY = TextColor.color(0x968C8C), AMBER = TextColor.color(0xB07014);
    /** One text with its colour. */
    private record T(String text, TextColor color) {}
    private record State(int bar, String stored, List<String> names, List<T> rows, boolean backup, boolean on) {}
    private static final class Desk implements ScreenHolder {
        final Machine machine;
        final State state;
        Inventory inv;
        Desk(Machine machine, State state) { this.machine = machine; this.state = state; }
        @Override public Inventory getInventory() { return inv; }
    }

    private final Plugin plugin;
    private final Grid grid;
    private final Screens screens;

    PowerScreen(JavaPlugin plugin, Grid grid) {
        super("/train.properties", Key.key("stalin", "train_ui"));
        this.plugin = plugin;
        this.grid = grid;
        screens = new Screens(plugin);
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }
    void close() { screens.close(); }

    private State state(Plant p) {
        Store s = p.store;
        int boilers = p.count(Machine.Kind.BOILER), bigs = p.works == null ? 0 : p.works.pipes.boilers.size();
        List<String> names = boilers > 2 || boilers == 0 || p.works != null ? List.of("BOILERS", "TURBINES") : List.of("BOILER 1", "BOILER 2");
        List<T> rows = new ArrayList<>();
        if (p.works != null) { int fire = s.lit + (int) p.works.pipes.boilers.stream().filter(b -> b.on).count(); rows.add(new T(fire + " OF " + (boilers + bigs) + " BURNING", fire > 0 ? GOLD : GREY)); rows.add(new T("" + (p.count(Machine.Kind.TURBINE) + p.works.turbines()), GOLD)); }
        else if (boilers > 2) { rows.add(new T(s.lit + " OF " + boilers + " BURNING", s.lit > 0 ? GOLD : GREY)); rows.add(new T("" + p.count(Machine.Kind.TURBINE), GOLD)); }
        else for (int i = 0; i < 2; i++) rows.add(i >= boilers ? new T("NOT BUILT", GREY) : i < s.lit ? new T("BURNING", GOLD) : !s.on ? new T("OFF", GREY) : i >= p.boilers() ? new T("NO CHIMNEY", RED)
            : p.count(Machine.Kind.TURBINE) * Store.EACH <= Math.min(p.count(Machine.Kind.WHEEL), Store.WHEELS) + i ? new T("NO TURBINE", RED) : s.fuel <= 0 ? new T("NO FUEL", RED) : new T("READY", GREY));
        rows.add(new T(Math.round((s.fuel + p.waiting) / Numbers.COAL) + " COAL", s.fuel + p.waiting >= 1000 ? GOLD : RED));
        int wheels = p.count(Machine.Kind.WHEEL);
        rows.add(wheels == 0 ? new T("NONE", GREY) : new T(s.turning + " TURNING", s.turning > 0 ? GREEN : GREY));
        rows.add(new T("+" + Math.round(s.made * 60) + "m a minute", s.made > 0 ? GREEN : GREY));
        double use = 60 * p.used.values().stream().mapToDouble(d -> d).sum();
        PowerNet.Reach r = p.reach();
        rows.add(new T(Math.round(use / 60) * 60 + "m a minute", use > 0 ? RED : GREY));
        rows.add(p.works != null && p.works.steam.blown ? new T("FUSE IS OUT", RED) : !p.gate() ? new T("NO TRANSFORMER", RED) : p.nets.isEmpty() && p.houses > 0 ? new T(p.houses + (p.houses == 1 ? " HOUSE" : " HOUSES"), GREEN) : p.nets.isEmpty() ? new T("NOT CONNECTED", RED)
            : r.whole() - r.powered() > 0.5 ? new T(Math.round(r.powered()) + " of " + Math.round(r.whole()) + "m", GOLD) : new T(Math.round(r.powered()) + "m, ALL GOOD", GREEN));
        // In steps, so the screen is not sent again every second for nothing.
        long shown = Math.round(s.stored / 100) * 100;
        return new State((int) Math.round(112.0 * Math.round(s.stored / 100) * 100 / Store.MOST), shown + " / " + (int) Store.MOST + "m", names, rows, s.backup, s.on);
    }

    private Component draw(State s) {
        begin();
        art("ui_bg", 0, WHITE);
        if (s.bar > 0) bar("ui_bar", 56, s.bar, AMBER);
        text(s.stored, 112 - width(s.stored, 1) / 2, font(1), 1, WHITE);
        for (int i = 0; i < 2; i++) text(s.names.get(i), 8, font(i + 2), 1, TextColor.color(0xAAA096));
        for (int i = 0; i < s.rows.size(); i++) { T t = s.rows.get(i); text(t.text, 168 - width(t.text, 1), font(i + 2), 1, t.color); }
        art(s.backup ? "ui_backup" : "ui_always", 97, WHITE);
        art(s.on ? "ui_off" : "ui_on", 7, WHITE);
        return end();
    }
    private static Key font(int row) { return Key.key("stalin", "train_l" + row); }

    void open(Player p, Machine desk) {
        if (desk.plant == null) return;
        Desk d = new Desk(desk, state(desk.plant));
        d.inv = plugin.getServer().createInventory(d, 54, draw(d.state));
        screens.show(p, d.inv);
    }

    /** Once a second: draws it again when something changed. */
    void tick() { for (Player p : Bukkit.getOnlinePlayers()) if (p.getOpenInventory().getTopInventory().getHolder(false) instanceof Desk d) { if (!near(p, d.machine)) p.closeInventory(); else if (!d.state.equals(state(d.machine.plant))) open(p, d.machine); } }

    private boolean near(Player p, Machine m) { return grid.machines.get(m.id) == m && p.getWorld() == m.world && p.getLocation().distanceSquared(m.middle()) < 12 * 12 && grid.mayUse(m.owner, p); }

    @EventHandler public void onKey(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Desk d)) return;
        e.setCancelled(true);
        int slot = e.getRawSlot() - 54, col = slot % 9;
        if (slot < 0 || slot >= 18 || col == 4 || e.getClick() == ClickType.DOUBLE_CLICK || !e.getClick().isMouseClick() || !(e.getWhoClicked() instanceof Player p)) return;
        Bukkit.getScheduler().runTask(plugin, () -> press(p, d, slot / 9 * 2 + (col > 4 ? 1 : 0)));
    }

    private void press(Player p, Desk d, int button) {
        // Only the screen that is open now counts, so one click never works twice.
        if (!p.isOnline() || p.getOpenInventory().getTopInventory().getHolder(false) != d) return;
        if (!near(p, d.machine)) { p.closeInventory(); return; }
        Screens.click(p);
        Plant plant = d.machine.plant;
        switch (button) {
            case 0 -> {
                Machine bunker = plant.all.stream().filter(m -> m.kind.fuel()).filter(Machine::loaded).findFirst().orElse(null);
                if (bunker != null) { bunker(p, bunker); return; }
                p.closeInventory();
                Builder.say(p, "There is no Coal Yard near this desk", false);
            }
            case 1 -> { plant.store.backup = !plant.store.backup; grid.save(); open(p, d.machine); }
            case 2 -> { plant.store.on = !plant.store.on; grid.save(); open(p, d.machine); }
            default -> {
                p.closeInventory();
                List<String> all = plant.problems(grid.nets);
                if (all.isEmpty()) Builder.say(p, "Everything works", true);
                for (String t : all.subList(0, Math.min(8, all.size()))) Builder.say(p, t, false);
                HouseBuilder.lines(grid, plant).forEach(t -> Builder.say(p, t, true));
            }
        }
    }

    /** Everyone may put fuel into a bunker, but only the owner, friends and admins take something out. */
    @EventHandler(ignoreCancelled = true) public void onBunker(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p) || !stranger(p, e.getView().getTopInventory())) return;
        boolean top = e.getRawSlot() >= 0 && e.getRawSlot() < e.getView().getTopInventory().getSize();
        boolean fine = switch (e.getAction()) {
            case NOTHING, PLACE_ALL, PLACE_SOME, PLACE_ONE -> true;
            // This one also collects out of the bunker when the click was in the own inventory.
            case COLLECT_TO_CURSOR -> false;
            default -> !top;
        };
        if (fine) return;
        e.setCancelled(true);
        Builder.tell(p, "You can put fuel in, but only the owner and friends take it out", false);
    }
    private boolean stranger(Player p, Inventory top) {
        Location l = top.getType() == InventoryType.BARREL ? top.getLocation() : null;
        Machine m = l == null ? null : grid.at(l.getBlock());
        return m != null && m.kind.fuel() && !grid.allowed(m.owner, p);
    }

    static void bunker(Player p, Machine m) { if (m.block(m.barrel()).getState(false) instanceof Container c) p.openInventory(c.getInventory()); }
}
