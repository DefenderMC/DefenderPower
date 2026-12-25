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

    Builder(Plugin plugin, Grid grid) { this.plugin = plugin; this.grid = grid; houses = new HouseBuilder(plugin, grid); }

    void forget(Player p) { clicked.remove(p.getUniqueId()); houses.forget(p); }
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
            if (held != null && p.getGameMode() != GameMode.ADVENTURE) { if (Thing.Kind.of(held) != null || held == Items.SMALL) houses.show(p, held); else showMachine(p, Machine.Kind.of(held)); }
        }
    }

    private Machine aim(Player p, Machine.Kind kind) {
        var hit = p.rayTraceBlocks(8, kind == Machine.Kind.WHEEL ? FluidCollisionMode.ALWAYS : FluidCollisionMode.NEVER);
        Block b = hit == null ? null : hit.getHitBlock();
        if (b == null) return null;
        if (kind == Machine.Kind.WHEEL) { if (b.getType() != Material.WATER) return null; while (b.getType() == Material.WATER) b = b.getRelative(0, 1, 0); }
        else if (!b.isReplaceable() || b.isLiquid()) b = b.getRelative(hit.getHitBlockFace());
        return new Machine(UUID.randomUUID().toString().substring(0, 13), kind, b.getWorld(), b.getX(), b.getY(), b.getZ(), Math.floorMod((int) Math.round(Math.toRadians(p.getYaw() + 270) / (Math.PI / 2)), 4), p.getUniqueId(), free(p));
    }

    private String problem(Machine m) {
        if (!m.loaded()) return "Too far away";
        for (Machine.Pos c : m.cells.keySet()) {
            if (c.y() < m.world.getMinHeight() || c.y() >= m.world.getMaxHeight()) return "Too high or too low";
            Block b = m.block(c);
            if (grid.houses.at(b) != null) return "In the way: " + grid.houses.at(b).kind.item.name;
            for (PowerNet n : grid.nets) { String no = n.inTheWay(b); if (no != null) return no; }
            if (!b.isEmpty() && (b.isLiquid() || !b.isReplaceable())) return "In the way at " + b.getX() + " " + b.getY() + " " + b.getZ() + ": " + b.getType().getKey().getKey().replace('_', ' ');
        }
        if (m.kind == Machine.Kind.WHEEL && !Machine.water(m.world, m)) return "It needs more water under it, 4 blocks along and 2 across";
        for (Machine.Pos c : m.cells.keySet()) if (!m.world.getNearbyEntities(org.bukkit.util.BoundingBox.of(m.block(c)), e -> e instanceof org.bukkit.entity.LivingEntity).isEmpty()) return "Someone is standing there";
        return null;
    }

    void machine(Player p, Items item, ItemStack held) {
        if (twice(p) || p.getGameMode() == GameMode.ADVENTURE || p.isInsideVehicle() && item != Items.TOWER) return;
        Machine.Kind kind = Machine.Kind.of(item);
        if (kind == null) { houses.place(p, item, held); return; }
        Machine m = aim(p, kind);
        if (m == null) { tell(p, kind == Machine.Kind.WHEEL ? "Right-click water with it" : "Right-click the ground with it", false); return; }
        String wrong = problem(m);
        if (wrong != null) { tell(p, wrong, false); return; }
        grid.add(m);
        if (!free(p)) held.subtract();
        p.playSound(p, Sound.BLOCK_ANVIL_PLACE, SoundCategory.BLOCKS, 0.4f, 0.9f);
        tell(p, kind == Machine.Kind.DESK ? "The desk joined " + (m.plant.all.size() - 1) + " machines. Right-click it for the screen" : m.plant != null ? kind.item.name + " joined the power station" : "Place a control desk within " + (int) Plant.NEAR + " blocks, then it joins", m.plant != null);
    }

    /** The box it would fill, and in white where its front is. */
    private void showMachine(Player p, Machine.Kind kind) {
        Machine m = aim(p, kind);
        if (m == null) return;
        String wrong = problem(m);
        Particle.DustOptions dust = new Particle.DustOptions(wrong == null ? Color.fromRGB(248, 196, 60) : Color.fromRGB(230, 50, 40), 1.1f), front = new Particle.DustOptions(Color.WHITE, 1.1f);
        int high = m.cells.keySet().stream().mapToInt(c -> c.y() - m.y + 1).max().orElse(1);
        for (double i = 0; i <= kind.wide; i += 0.5) for (int k : new int[]{0, high}) for (int j : new int[]{0, kind.deep}) p.spawnParticle(Particle.DUST, m.point(i, k + 0.05, j), 1, 0, 0, 0, 0, j == 0 ? front : dust);
        for (double j = 0.5; j < kind.deep; j += 0.5) for (int k : new int[]{0, high}) for (int i : new int[]{0, kind.wide}) p.spawnParticle(Particle.DUST, m.point(i, k + 0.05, j), 1, 0, 0, 0, 0, dust);
        for (double k = 0.5; k < high; k += 0.5) for (int i : new int[]{0, kind.wide}) for (int j : new int[]{0, kind.deep}) p.spawnParticle(Particle.DUST, m.point(i, k, j), 1, 0, 0, 0, 0, dust);
        tell(p, wrong == null ? "Right-click: place it here. White is the front" : wrong, wrong == null);
    }

    /** Shift + right-click on a machine. */
    void pickUp(Player p, Machine m) {
        String name = m.kind.item.name;
        String more = m.kind == Machine.Kind.DESK ? "The power in the store is lost: " + Math.round(m.store.stored) + " blocks. Fuel comes back as coal." : grid.oldCable.contains(m) && grid.nets.stream().anyMatch(PowerNet::knowsLines) ? "Its cable to the train wire does not come back. Then that line needs a small power house." : m.kind == Machine.Kind.BUNKER ? "You get the fuel in it too." : "";
        ActionButton yes = ActionButton.builder(Component.text("Pick up")).width(150).action(DialogAction.customClick(
            (view, who) -> Bukkit.getScheduler().runTask(plugin, () -> { if (p.isOnline()) take(p, m); }),
            ClickCallback.Options.builder().uses(1).lifetime(java.time.Duration.ofMinutes(10)).build())).build();
        p.showDialog(Dialog.create(f -> f.empty()
            .base(DialogBase.builder(Component.text(name + " of " + name(m.owner))).canCloseWithEscape(true).body(List.of(DialogBody.plainMessage(Component.text("Do you want to pick it up? " + more), 300))).build())
            .type(DialogType.multiAction(List.of(yes), ActionButton.builder(Component.text("Close")).build(), 2))));
    }

    private void take(Player p, Machine m) {
        if (grid.machines.get(m.id) != m || !grid.allowed(m.owner, p) || p.getWorld() != m.world || p.getLocation().distanceSquared(m.middle()) > 24 * 24 || !m.loaded()) return;
        Set<String> before = grid.fed();
        List<ItemStack> in = grid.remove(m);
        for (ItemStack i : in) for (ItemStack left : p.getInventory().addItem(i).values()) p.getWorld().dropItem(p.getLocation(), left);
        if (!m.free) m.kind.item.give(p, 1);
        say(p, m.free ? m.kind.item.name + " is gone. It was free, so you get nothing back" : "You picked up the " + m.kind.item.name, true);
        grid.lost(p, before);
    }
}
