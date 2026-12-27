package smp.defender.power;

import java.util.*;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.block.data.Openable;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.plugin.*;
import org.bukkit.plugin.java.JavaPlugin;
import smp.defender.common.OldData;
import smp.defender.power.api.*;

/** Power stations that players craft and build: coal, water and a control desk. Other plugins use the power through the package api. */
public final class DefenderPower extends JavaPlugin implements Listener {
    private Grid grid;
    private Builder builder;
    private PowerScreen desks;

    @Override public void onEnable() {
        // Up to 0.7 the old trains had the machines themselves.
        if (!OldData.start(this, "StalinTrain")) return;
        Grid g = new Grid(this, getDataFolder());
        try {
            int n = g.load();
            if (n >= 0) getLogger().info(n + " machines were taken over from the trains. A copy of its old file is in track-before-split.yml");
        } catch (Exception e) {
            // Going on would save nothing over everyone's machines.
            getLogger().log(Level.SEVERE, "The machines could not be read, so the power stations stay off. Nothing was changed", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        grid = g;
        try { g.houses.load(); } catch (Exception e) {
            g.houses.broken = g.houses.off = true;
            getLogger().log(Level.SEVERE, "The houses could not be read, so they stay off. The power stations work, and nothing was changed", e);
        }
        saveDefaultConfig();
        g.everyone = getConfig().getBoolean("everyone-may-use", true);
        g.rebuild();
        builder = new Builder(this, grid);
        desks = new PowerScreen(this, grid);
        // Before the old recipes go, because the server can only take a recipe out of the book that it knows.
        for (Player p : getServer().getOnlinePlayers()) learn(p);
        Items.recipes(this);
        getServer().getServicesManager().register(PowerGrid.class, grid, this, ServicePriority.Normal);
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, () -> { grid.second(); desks.tick(); }, 20, 20);
        getServer().getScheduler().runTaskTimer(this, builder::tick, 10, 10);
        getServer().getScheduler().runTaskTimer(this, grid::half, 10, 10);
        for (Player p : getServer().getOnlinePlayers()) learn(p);
    }

    @Override public void onDisable() { if (desks != null) desks.close(); if (grid != null) grid.close(); }

    @Override public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        switch (a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT)) {
            case "kit" -> {
                String which = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "plant";
                if (!List.of("plant", "house", "towers", "cables", "depot").contains(which)) return false;
                if (!(s instanceof Player p)) { say(s, "Only a player can get the items"); return true; }
                if (which.equals("plant") && grid.broken) { say(s, "plant.yml could not be read, see the log"); return true; }
                Items.POLE.give(p, 12); Items.STREET.give(p, 1); Items.HOOK.give(p, 16); Items.TIE.give(p, 1); Items.BOX.give(p, 2); Items.LAMP.give(p, 8); Items.SWITCH.give(p, 3);
                if (which.equals("towers")) { Items.TOWER.give(p, 8); Items.STATION.give(p, 2); say(p, "You got power towers, substations and everything for two houses"); return true; }
                if (which.equals("cables")) {
                    Items.STREET.give(p, 2); Items.JUNCTION.give(p, 4); Items.HOOK.give(p, 32);
                    say(p, "You got street boxes, junction boxes, hooks, the cable connector and everything for two houses");
                    return true;
                }
                if (which.equals("depot")) {
                    Items.DEPOT.give(p, 1); Items.RACK.give(p, 2); Items.PANEL.give(p, 1); Items.BEACON.give(p, 2); Items.HOOK.give(p, 16); Items.JUNCTION.give(p, 2); Items.TOWER.give(p, 4);
                    say(p, "You got everything for a train depot: a transformer, 2 batteries, the control room, 2 red lamps, hooks, junction boxes and power towers");
                    return true;
                }
                if (which.equals("house")) { Items.RING.give(p, 2); Items.LINE.give(p, 2); Items.PENDANT.give(p, 2); Items.PANEL_LAMP.give(p, 4); say(p, "You got poles, a street box, hooks, a cable connector, house boxes, switches, ceiling lamps and 4 kinds of modern lamps"); return true; }
                for (Machine.Kind k : Machine.Kind.values()) if (k.big) k.item.give(p, k == Machine.Kind.BIG_BOILER || k == Machine.Kind.BIG_CHIMNEY ? 2 : 1);
                Items.DESK.give(p, 1);
                for (ItemStack left : p.getInventory().addItem(new ItemStack(Material.COAL, 64)).values()) p.getWorld().dropItem(p.getLocation(), left);
                say(p, "You got a realistic power house: 2 Big Boilers with chimneys, a turbine, a tower, a coal yard, a pump, the wall, a desk, a big transformer, coal, and power for two houses");
            }
            case "stats" -> {
                say(s, grid.plants.size() + " power stations, " + grid.machines.size() + " machines, " + grid.pictures() + " still pictures" + (grid.resting.isEmpty() ? "" : ". The big machines are turned off, " + grid.leaving() + " still have to leave the world"));
                Houses h = grid.houses;
                say(s, "Houses " + (h.off ? "off" : "on") + ": " + h.count(Thing.Kind.POLE) + " poles, " + h.count(Thing.Kind.BOX) + " boxes, " + h.count(Thing.Kind.LAMP) + " lamps, " + h.count(Thing.Kind.SWITCH) + " switches, " + (h.count(Thing.Kind.RAIL) == 0 ? "" : h.count(Thing.Kind.RAIL) + " old small power houses, ") + h.depots.size() + " train depots, " + h.count(Thing.Kind.TOWER) + " towers, " + h.count(Thing.Kind.STATION) + " substations, " + h.count(Thing.Kind.HOOK) + " hooks, " + h.count(Thing.Kind.JUNCTION) + " junction boxes, " + h.count(Thing.Kind.STREET) + " street boxes, " + h.pictures() + " pictures now, " + h.cordCount() + " of them for the cables of the houses, " + h.switched + " lamp changes since the start" + (h.guests() > 0 ? ", " + h.guests() + " lifts and other things on house power" : ""));
                if (h.resting) say(s, "Street boxes, hooks, junction boxes and train depots are turned off, " + h.leaving() + " still have to leave the world");
                for (Depot d : h.depots.values()) say(s, "Train depot at " + d.thing.x + " " + d.thing.y + " " + d.thing.z + ": " + (d.why() != null ? d.why() : d.battery() ? "on battery" : "power from the station") + ", battery " + d.percent() + " %, " + Math.round(d.use() * 60) + " m a minute");
                for (Plant p : grid.plants) {
                    say(s, Builder.name(p.desk.owner) + " at " + p.desk.x + " " + p.desk.y + " " + p.desk.z + ": " + (p.store.on ? "on" : "off") + ", " + Math.round(p.store.stored) + " m stored, +" + Math.round(p.store.made * 60) + " m a minute, " + Math.round((p.store.fuel + p.waiting) / Numbers.COAL) + " coal");
                    if (p.works != null) say(s, "  Big machines: " + p.works.pipes.boilers.size() + " boilers, " + p.works.turbines() + " turbines, " + grid.bigPictures() + " pictures on the server now" + (p.works.steam.blown ? ", the fuse is out" : ""));
                    p.used.forEach((who, much) -> say(s, "  " + who.name() + " uses " + Math.round(much * 60) + " m a minute"));
                }
            }
            case "everyone" -> {
                String want = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "";
                if (!want.equals("on") && !want.equals("off")) return false;
                grid.everyone = want.equals("on");
                getConfig().set("everyone-may-use", grid.everyone);
                saveConfig();
                say(s, grid.everyone ? "Everyone may use the power stations, switches and lamps now. Only owners, friends and admins take things away" : "Only owners, friends and admins may use the power stations now");
            }
            case "plant" -> {
                String want = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "";
                if (!want.equals("on") && !want.equals("off")) return false;
                if (grid.broken) { say(s, "plant.yml could not be read, see the log"); return true; }
                int n = grid.turnBig(want.equals("on"));
                say(s, want.equals("on") ? n + " big machines are back" : n + " big machines go out of the world now, but they are not forgotten. Look at /power stats until none is left before you go back to an older version");
            }
            case "cables" -> {
                String want = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "";
                if (!want.equals("on") && !want.equals("off")) return false;
                int n = grid.houses.turnCables(want.equals("on"));
                say(s, n < 0 ? "That did not work. The houses have to be on, and cables.yml has to be readable. See the log" : want.equals("on") ? n + " hooks and boxes are back, with their cables" : n + " hooks and boxes go out of the world now, but they are not forgotten. Look at /power stats until none is left before you go back to an older version");
            }
            case "houses" -> {
                String want = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "";
                if (grid.houses.broken) { say(s, "houses.yml could not be read, see the log"); return true; }
                if (want.equals("off")) { grid.houses.turn(false); say(s, "The power for houses is off. Everything of it is out of the world, but not forgotten. Railways keep their power"); }
                else if (want.equals("on")) { grid.houses.turn(true); say(s, "The power for houses is on"); }
                else return false;
            }
            default -> { return false; }
        }
        return true;
    }
    private static void say(CommandSender s, String text) { s.sendMessage(Component.text(text, NamedTextColor.GOLD)); }

    // ---- what players do

    @EventHandler(priority = EventPriority.LOW) public void onClick(PlayerInteractEvent e) {
        if (!e.getAction().isRightClick()) return;
        Player p = e.getPlayer();
        Block b = e.getClickedBlock();
        boolean hand = e.getHand() == EquipmentSlot.HAND;
        Items item = Items.of(e.getItem());
        Machine machine = b == null ? null : grid.at(b);
        Thing thing = b == null || p.getGameMode() == GameMode.SPECTATOR ? null : grid.houses.hit(p, b, e.getBlockFace());
        // With a hook in the hand a click on another one starts the cable there. With everything else a pole, box, lamp or switch is used.
        if (item != null && item.cable() && (thing != null || machine != null && machine.kind.gives())) {
            e.setCancelled(true);
            if (hand && !builder.twice(p)) builder.houses.cable(p, item, thing, machine);
            return;
        }
        if (thing != null && !(item != null && item.old())) {
            e.setCancelled(true);
            if (hand && !builder.twice(p)) if ((item == Items.HOOK || item == Items.JUNCTION) && thing.kind.low()) builder.houses.start(p, thing); else builder.houses.use(p, thing);
            return;
        }
        if (item != null) {
            if (machine == null && b != null) {
                // A door of a train or a sign of a station.
                for (PowerNet n : grid.nets) if (n.owns(b)) return;
                // Chests and doors still open with a part in the hand.
                if (!p.isSneaking() && (b.getState(false) instanceof InventoryHolder || b.getBlockData() instanceof Openable)) return;
            }
            e.setCancelled(true);
            if (hand) builder.machine(p, item, e.getItem());
            return;
        }
        if (machine == null) return;
        e.setCancelled(true);
        if (hand) use(p, machine);
    }

    private void use(Player p, Machine m) {
        if (p.getGameMode() == GameMode.SPECTATOR) return;
        if (p.isSneaking() ? !grid.allowed(m.owner, p) : !grid.mayUse(m.owner, p)) { p.sendActionBar(Component.text("This belongs to " + Builder.name(m.owner), NamedTextColor.RED)); return; }
        if (p.isSneaking()) { builder.pickUp(p, m); return; }
        if (m.kind.fuel()) { PowerScreen.bunker(p, m); return; }
        if (m.kind == Machine.Kind.DESK) { if (m.plant != null && m.plant.works != null && m.plant.works.steam.blown) builder.fuse(p, m, () -> desks.open(p, m)); else desks.open(p, m); return; }
        if (m.kind == Machine.Kind.BIG_TRANSFORMER) { if (!builder.twice(p)) builder.houses.yard(p, m); return; }
        if (m.kind.big && m.plant != null) {
            if (m.kind != Machine.Kind.WALL) { p.sendActionBar(Component.text(m.plant.works.state(m, m.on), m.on ? NamedTextColor.GREEN : NamedTextColor.GOLD)); return; }
            if (builder.twice(p)) return;
            if (Works.button(m, p.getEyeLocation()) == 6) builder.houses.station(p, m); else if (m.plant.works.press(grid, p, m)) grid.save();
            return;
        }
        p.sendActionBar(Component.text(m.kind.item.name + (m.plant == null ? ": no control desk within " + (int) m.kind.near + " blocks" : m.on ? ": working" : m.kind == Machine.Kind.WHEEL && m.plant.store.on && m.plant.isWet(m) && m.plant.store.stored >= Store.MOST ? ": the store is full, it only turns slowly" : ": not working now. The control desk knows why"), m.on ? NamedTextColor.GREEN : NamedTextColor.GOLD));
    }

    @EventHandler public void onCraft(PrepareItemCraftEvent e) { for (ItemStack i : e.getInventory().getMatrix()) if (Items.of(i) != null) { e.getInventory().setResult(null); return; } }
    @EventHandler public void onCrafter(CrafterCraftEvent e) {
        if (e.getBlock().getState(false) instanceof Container c) for (ItemStack i : c.getInventory().getContents()) if (Items.of(i) != null) { e.setCancelled(true); return; }
    }

    private void learn(Player p) { for (Items i : Items.values()) if (i.old()) p.undiscoverRecipe(i.key); else p.discoverRecipe(i.key); }
    @EventHandler public void onJoin(PlayerJoinEvent e) { learn(e.getPlayer()); }
    @EventHandler public void onQuit(PlayerQuitEvent e) { builder.forget(e.getPlayer()); }

    // ---- nothing breaks the machines

    @EventHandler(ignoreCancelled = true) public void onBreak(BlockBreakEvent e) {
        if (grid.houses.holds(e.getBlock())) { e.setCancelled(true); e.getPlayer().sendActionBar(Component.text("Something hangs on this block. Pick that up first", NamedTextColor.RED)); return; }
        Thing pole = grid.houses.at(e.getBlock());
        if (pole != null) { e.setCancelled(true); e.getPlayer().sendActionBar(Component.text("Right-click it to pick it up", NamedTextColor.RED)); return; }
        if (grid.at(e.getBlock()) == null) return;
        e.setCancelled(true);
        e.getPlayer().sendActionBar(Component.text("Pick it up with an empty hand: Shift + right-click", NamedTextColor.RED));
    }
    @EventHandler(ignoreCancelled = true) public void onExplode(EntityExplodeEvent e) { e.blockList().removeIf(this::ours); }
    @EventHandler(ignoreCancelled = true) public void onExplode(BlockExplodeEvent e) { e.blockList().removeIf(this::ours); }
    @EventHandler(ignoreCancelled = true) public void onBurn(BlockBurnEvent e) { if (ours(e.getBlock())) e.setCancelled(true); }
    private boolean ours(Block b) { return grid.machine(b) || grid.houses.holds(b); }
    // Machines, poles and lamps do not move, but the wall behind a box could.
    @EventHandler(ignoreCancelled = true) public void onPush(BlockPistonExtendEvent e) { for (Block b : e.getBlocks()) if (grid.houses.holds(b) || grid.houses.cabled(b.getRelative(e.getDirection()))) { e.setCancelled(true); return; } }
    @EventHandler(ignoreCancelled = true) public void onPull(BlockPistonRetractEvent e) { for (Block b : e.getBlocks()) if (grid.houses.holds(b) || grid.houses.cabled(b.getRelative(e.getDirection()))) { e.setCancelled(true); return; } }
    /** Boxes, lamps and switches stand in a block that looks empty. */
    @EventHandler(ignoreCancelled = true) public void onPlace(BlockPlaceEvent e) {
        List<Block> all = e instanceof BlockMultiPlaceEvent m ? m.getReplacedBlockStates().stream().map(org.bukkit.block.BlockState::getBlock).toList() : List.of(e.getBlock());
        if (all.stream().anyMatch(b -> !Houses.bars(b.getType()) && grid.houses.cabled(b))) { e.setCancelled(true); e.getPlayer().sendActionBar(Component.text(HouseBuilder.CABLE, NamedTextColor.RED)); return; }
        if (!(e instanceof BlockMultiPlaceEvent m ? m.getReplacedBlockStates().stream().anyMatch(k -> grid.houses.at(k.getBlock()) != null) : grid.houses.at(e.getBlock()) != null)) return;
        e.setCancelled(true);
        e.getPlayer().sendActionBar(Component.text("There is something here already", NamedTextColor.RED));
    }
}
