package smp.defender.power;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.*;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import smp.defender.power.api.PowerNet;

/** Placing machines and picking them up. */
final class Builder {
    private final Plugin plugin;
    private final Grid grid;
    final HouseBuilder houses;
    private final Map<UUID, Integer> clicked = new HashMap<>();

    Builder(Plugin plugin, Grid grid) { this.plugin = plugin; this.grid = grid; houses = new HouseBuilder(plugin, grid); houses.pick = this::pickUp; }

    void forget(Player p) { tried.remove(p.getUniqueId()); clicked.remove(p.getUniqueId()); houses.forget(p); }
    /** The game sends some clicks twice. */
    boolean twice(Player p) { Integer was = clicked.put(p.getUniqueId(), Bukkit.getCurrentTick()); return was != null && Bukkit.getCurrentTick() - was < 4; }
    static void tell(Player p, String text, boolean good) { p.sendActionBar(Component.text(text, good ? NamedTextColor.GOLD : NamedTextColor.RED)); }
    static void say(Player p, String text, boolean good) { p.sendMessage(Component.text(text, good ? NamedTextColor.GOLD : NamedTextColor.RED)); }
    static boolean free(Player p) { return p.getGameMode() == GameMode.CREATIVE; }
    static String name(UUID who) { if (who.equals(Grid.SERVER)) return "the server"; String n = Bukkit.getOfflinePlayer(who).getName(); return n == null ? "someone" : n; }

    /** Twice a second: shows where the machine in the hand would stand. */
    void tick() {
        houses.tick();
        for (Player p : Bukkit.getOnlinePlayers()) {
            Items held = Items.of(p.getInventory().getItemInMainHand());
            if (held != null && held.old()) tell(p, held.refused(), false);
            else if (held != null && p.getGameMode() != GameMode.ADVENTURE) { if (Machine.Kind.of(held) == null) houses.show(p, held); else showMachine(p, Machine.Kind.of(held)); }
        }
    }

    private Machine aim(Player p, Machine.Kind kind) {
        var hit = p.rayTraceBlocks(8, FluidCollisionMode.NEVER);
        Block b = hit == null ? null : hit.getHitBlock();
        if (b == null) return null;
        if (!b.isReplaceable() || b.isLiquid()) b = b.getRelative(hit.getHitBlockFace());
        return new Machine(UUID.randomUUID().toString().substring(0, 13), kind, b.getWorld(), b.getX(), b.getY(), b.getZ(), Math.floorMod((int) Math.round(Math.toRadians(p.getYaw() + 270) / (Math.PI / 2)) + (kind == Machine.Kind.PUMP ? 2 : 0), 4), p.getUniqueId(), free(p));
    }

    /** A big machine has many blocks, so while somebody only looks around it is checked once a second. */
    private record Tried(int x, int y, int z, int turn, Machine.Kind kind, int tick, String wrong) {}
    private final Map<UUID, Tried> tried = new HashMap<>();
    private String quick(Player p, Machine m) {
        if (!m.kind.big) return problem(m);
        Tried t = tried.get(p.getUniqueId());
        if (t == null || t.x != m.x || t.y != m.y || t.z != m.z || t.turn != m.turn || t.kind != m.kind || Bukkit.getCurrentTick() - t.tick > 25) tried.put(p.getUniqueId(), t = new Tried(m.x, m.y, m.z, m.turn, m.kind, Bukkit.getCurrentTick(), problem(m)));
        return t.wrong;
    }

    private String problem(Machine m) {
        if (m.kind.big && grid.broken) return "The big machines are off, because plant.yml could not be read";
        if (m.kind.big && !grid.resting.isEmpty()) return "The big machines are turned off. An admin turns them on with /power plant on";
        Plant to = m.kind.big ? grid.nearest(m) : null;
        int most = switch (m.kind) { case BIG_BOILER -> Numbers.BIG_BOILERS; case BIG_TURBINE -> Numbers.BIG_TURBINES; case WALL -> 1; default -> 99; };
        if (to != null && to.count(m.kind) >= most) return "This power station has " + most + " already, that is the most";
        if (!m.loaded()) return "Too far away";
        for (Machine.Pos c : m.cells.keySet()) {
            if (c.y() < m.world.getMinHeight() || c.y() >= m.world.getMaxHeight()) return "Too high or too low";
            Block b = m.block(c);
            if (grid.houses.at(b) != null) return "In the way: " + grid.houses.at(b).item().name;
            for (PowerNet n : grid.nets) { String no = n.inTheWay(b); if (no != null) return no; }
            if (grid.houses.cabled(b)) return HouseBuilder.CABLE;
            if (!b.isEmpty() && (b.isLiquid() || !b.isReplaceable())) return "In the way at " + b.getX() + " " + b.getY() + " " + b.getZ() + ": " + b.getType().getKey().getKey().replace('_', ' ');
        }
        if (m.kind == Machine.Kind.PUMP && !m.pumps()) return "Its pipe hangs over the white edge. It needs a sea or a river there, at most 4 blocks down";
        if (m.kind.flat()) {
            for (Machine.Pos g : m.ground()) {
                Block k = m.block(g);
                String size = "It needs " + m.kind.wide + " x " + m.kind.deep + " blocks of flat ground. ";
                if (!k.isEmpty() && (k.isLiquid() || !k.isReplaceable())) return size + "In the way at " + g.x() + " " + g.y() + " " + g.z() + ": " + k.getType().getKey().getKey().replace('_', ' ');
                if (k.getRelative(0, -1, 0).isPassable()) return size + "There is a hole at " + g.x() + " " + (g.y() - 1) + " " + g.z();
            }
            // The fence is closed, so nobody may be inside.
            if (!m.world.getNearbyEntities(org.bukkit.util.BoundingBox.of(m.point(0, 0, 0), m.point(m.kind.wide, 3, m.kind.deep)), e -> e instanceof org.bukkit.entity.LivingEntity).isEmpty()) return "Someone is standing there";
        }
        if (m.kind.big) return m.world.getNearbyEntities(org.bukkit.util.BoundingBox.of(m.point(0, 0, 0), m.point(m.kind.wide, m.kind.high, m.kind.deep)), e -> e instanceof org.bukkit.entity.LivingEntity && m.cells.containsKey(new Machine.Pos(e.getLocation().getBlockX(), e.getLocation().getBlockY(), e.getLocation().getBlockZ()))).isEmpty() ? null : "Someone is standing there";
        for (Machine.Pos c : m.cells.keySet()) if (!m.world.getNearbyEntities(org.bukkit.util.BoundingBox.of(m.block(c)), e -> e instanceof org.bukkit.entity.LivingEntity).isEmpty()) return "Someone is standing there";
        return null;
    }

    void machine(Player p, Items item, ItemStack held) {
        if (twice(p) || p.getGameMode() == GameMode.ADVENTURE || p.isInsideVehicle() && item != Items.TOWER) return;
        if (item.old()) { tell(p, item.refused(), false); return; }
        Machine.Kind kind = Machine.Kind.of(item);
        if (kind == null) { houses.place(p, item, held); return; }
        Machine m = aim(p, kind);
        if (m == null) { tell(p, "Right-click the ground with it", false); return; }
        String wrong = problem(m);
        if (wrong != null) { tell(p, wrong, false); return; }
        int moved = grid.add(m);
        if (!free(p)) held.subtract();
        p.playSound(p, Sound.BLOCK_ANVIL_PLACE, SoundCategory.BLOCKS, 0.4f, 0.9f);
        // What is still missing is said once in the chat, so it can be read in peace.
        boolean works = m.plant != null && m.plant.works != null && (kind.big || kind == Machine.Kind.DESK);
        if (works) for (String t : m.plant.works.pipes.problems.stream().limit(3).toList()) say(p, t, false);
        if (works && m.plant.works.pipes.problems.isEmpty()) say(p, "Everything is joined. The power house can start", true);
        if (kind == Machine.Kind.BIG_TRANSFORMER && m.plant != null) {
            int n = grid.houses.cablesOf(m, true) + grid.houses.cablesOf(m, false);
            say(p, moved > 0 ? moved + (moved == 1 ? " cable" : " cables") + " of the small Transformer moved over to this one" + (m.plant.of(Machine.Kind.TRANSFORMER).stream().anyMatch(t -> grid.houses.cablesOf(t, false) > 0 || grid.oldCable.contains(t)) ? ". It still has cables that do not reach this one" : ". You can pick the small one up") : n > 0 ? n + (n == 1 ? " cable joins it" : " cables join it") : "Now bring a Power Tower or a Power Pole to it", true);
        }
        tell(p, kind == Machine.Kind.DESK ? "The desk joined " + (m.plant.all.size() - 1) + " machines. Right-click it for the screen" : m.plant != null ? kind.item.name + " joined the power station" : "Place a control desk within " + (int) kind.near + " blocks, then it joins", m.plant != null);
    }

    /** The box it would fill, and in white where its front is. */
    private void showMachine(Player p, Machine.Kind kind) {
        Machine m = aim(p, kind);
        if (m == null) return;
        String wrong = quick(p, m);
        Particle.DustOptions dust = new Particle.DustOptions(wrong == null ? Color.fromRGB(248, 196, 60) : Color.fromRGB(230, 50, 40), 1.1f), front = new Particle.DustOptions(Color.WHITE, 1.1f);
        int high = m.cells.keySet().stream().mapToInt(c -> c.y() - m.y + 1).max().orElse(1);
        double far = kind.big ? 1 : 0.5;
        for (double i = 0; i <= kind.wide; i += far) for (int k : new int[]{0, high}) for (int j : new int[]{0, kind.deep}) p.spawnParticle(Particle.DUST, m.point(i, k + 0.05, j), 1, 0, 0, 0, 0, j == 0 ? front : dust);
        for (double j = far; j < kind.deep; j += far) for (int k : new int[]{0, high}) for (int i : new int[]{0, kind.wide}) p.spawnParticle(Particle.DUST, m.point(i, k + 0.05, j), 1, 0, 0, 0, 0, dust);
        for (double k = far; k < high; k += far) for (int i : new int[]{0, kind.wide}) for (int j : new int[]{0, kind.deep}) p.spawnParticle(Particle.DUST, m.point(i, k, j), 1, 0, 0, 0, 0, dust);
        tell(p, wrong == null ? "Right-click: place it here. White is the front" : wrong, wrong == null);
    }

    /** Shift + right-click on a machine. */
    void pickUp(Player p, Machine m) {
        String name = m.kind.item.name;
        String more = m.kind == Machine.Kind.DESK ? "The power in the store is lost: " + Math.round(m.store.stored) + " blocks. Fuel comes back as coal." : grid.oldCable.contains(m) && grid.nets.stream().anyMatch(PowerNet::knowsLines) ? "Its cable to the train wire does not come back. Then that line needs a Depot Transformer." : m.kind.fuel() ? "You get the fuel in it too." : "";
        if (m.kind.item.old()) more = (last(m.kind.item, m.free) + " " + more).trim();
        String all = more;
        ActionButton yes = ActionButton.builder(Component.text("Pick up")).width(150).action(DialogAction.customClick(
            (view, who) -> Bukkit.getScheduler().runTask(plugin, () -> { if (p.isOnline()) take(p, m); }),
            ClickCallback.Options.builder().uses(1).lifetime(java.time.Duration.ofMinutes(10)).build())).build();
        p.showDialog(Dialog.create(f -> f.empty()
            .base(DialogBase.builder(Component.text(name + " of " + name(m.owner))).canCloseWithEscape(true).body(List.of(DialogBody.plainMessage(Component.text("Do you want to pick it up? " + all), 300))).build())
            .type(DialogType.multiAction(List.of(yes), ActionButton.builder(Component.text("Close")).build(), 2))));
    }

    /** The desk of a station whose fuse is out: one click and the power is back. */
    void fuse(Player p, Machine desk, Runnable open) {
        java.util.function.BiFunction<String, Runnable, ActionButton> b = (name, job) -> ActionButton.builder(Component.text(name)).width(150).action(DialogAction.customClick(
            (view, who) -> Bukkit.getScheduler().runTask(plugin, () -> { if (p.isOnline() && grid.machines.get(desk.id) == desk && desk.plant != null && desk.plant.works != null && grid.mayUse(desk.owner, p) && p.getWorld() == desk.world && p.getLocation().distanceSquared(desk.middle()) < 12 * 12) job.run(); }),
            ClickCallback.Options.builder().uses(1).lifetime(java.time.Duration.ofMinutes(10)).build())).build();
        p.showDialog(Dialog.create(f -> f.empty()
            .base(DialogBase.builder(Component.text("The fuse is out")).canCloseWithEscape(true).body(List.of(DialogBody.plainMessage(Component.text("Too much power was used, so the power station turned everything dark. If it happens again, turn something off or place a second Steam Turbine."), 300))).build())
            .type(DialogType.multiAction(List.of(b.apply("Reset the fuse", () -> { desk.plant.works.fuse(p); grid.save(); }), b.apply("Open the desk", open)), ActionButton.builder(Component.text("Close")).build(), 2))));
    }

    /** Somebody who picks an old one up has to know that it can not stand there again. */
    static String last(Items old, boolean free) { return "It is not made any more, so you can not place it again" + (free ? "" : ". You get its materials back") + ". A " + old.instead() + " takes its place."; }
    static String gone(Items item, boolean free) { return free ? item.name + " is gone. It was free, so you get nothing back" : item.old() ? "The " + item.name + " is gone. You got its materials back" : "You picked up the " + item.name; }
    /** What was picked up and paid for: the item, or the materials of an old one. */
    static void give(Player p, Items item) {
        if (!item.old()) { item.give(p, 1); return; }
        Draft.materials(item).forEach((what, n) -> { for (ItemStack left : p.getInventory().addItem(new ItemStack(what, n)).values()) p.getWorld().dropItem(p.getLocation(), left); });
    }

    private void take(Player p, Machine m) {
        if (grid.machines.get(m.id) != m || !grid.allowed(m.owner, p) || p.getWorld() != m.world || p.getLocation().distanceSquared(m.middle()) > 24 * 24 || !m.loaded()) return;
        Set<String> before = grid.fed();
        List<ItemStack> in = grid.remove(m);
        for (ItemStack i : in) for (ItemStack left : p.getInventory().addItem(i).values()) p.getWorld().dropItem(p.getLocation(), left);
        if (!m.free) give(p, m.kind.item);
        say(p, gone(m.kind.item, m.free), true);
        grid.lost(p, before);
    }
}
