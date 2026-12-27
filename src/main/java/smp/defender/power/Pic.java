package smp.defender.power;

import java.util.*;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.*;
import smp.defender.common.Look;

/**
 * One picture of the big machines. Other than a Look it is only there while a player is near, it knows how big it is, so the players' games leave it out when it is not in view,
 * and one picture can show needles and lamps. Never saved in the world.
 */
final class Pic {
    /** Two with the same words are the same picture in the same place. */
    final String spec;
    /** The machine it belongs to: it is there while somebody is near that one. */
    final Machine of;
    private final Location foot;
    private final Vector3f shift, size;
    private final Quaternionf turn;
    private final float wide, high, range;
    private final boolean text;
    private String model;
    private List<Float> numbers = List.of();
    private List<Boolean> flags = List.of();
    private Component words = Component.empty();
    private Display now;
    private int late;
    /** How often something was sent to the players. */
    static long sent;

    /** at is the middle of the model, wide, down and up how far it goes from there. */
    Pic(Machine of, Location at, String model, Quaternionf turn, Vector3f size, double wide, double down, double up, double range) {
        this.of = of; this.model = model; this.turn = turn; this.size = size; this.wide = (float) wide; this.high = (float) (down + up); this.range = (float) range; text = false;
        foot = at.clone().subtract(0, down, 0);
        shift = new Vector3f(0, (float) down, 0);
        // What changes later, like smoke, is not a part of it.
        spec = String.format(Locale.ROOT, "%s %.2f %.2f %.2f %.2f %.2f %.2f %.2f", model, at.getX(), at.getY(), at.getZ(), turn.x + 2 * turn.y, turn.z + 2 * turn.w, size.y, size.z);
    }
    /** A text without a background, seen from the side that facing points to. */
    Pic(Machine of, Location at, Vector facing, float size) {
        this.of = of; text = true; turn = new Quaternionf(); this.size = new Vector3f(size); shift = new Vector3f(); wide = 3; high = 3; range = 0.6f;
        foot = at.clone().setDirection(facing);
        spec = "text " + at.toVector();
    }

    boolean there() { return now != null && now.isValid(); }
    void check() {
        if (there() || !foot.getWorld().isChunkLoaded(foot.getBlockX() >> 4, foot.getBlockZ() >> 4) || !foot.getChunk().isEntitiesLoaded()) return;
        now = text ? foot.getWorld().spawn(foot, TextDisplay.class, t -> { basics(t); t.text(words); t.setLineWidth(1000); t.setBackgroundColor(Color.fromARGB(0)); t.setBrightness(new Display.Brightness(15, 15)); })
            : foot.getWorld().spawn(foot, ItemDisplay.class, i -> { basics(i); i.setItemStack(item()); i.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE); });
        sent++;
    }
    private void basics(Display d) {
        d.setPersistent(false);
        d.getPersistentDataContainer().set(Look.PART, PersistentDataType.BYTE, (byte) 1);
        d.setViewRange(range);
        d.setDisplayWidth(wide);
        d.setDisplayHeight(high);
        d.setTransformation(new Transformation(shift, turn, size, new Quaternionf()));
    }
    void remove() { if (now != null) now.remove(); now = null; }

    @SuppressWarnings("UnstableApiUsage") private ItemStack item() {
        ItemStack i = new ItemStack(Material.PAPER);
        i.editMeta(m -> {
            m.setItemModel(new NamespacedKey("stalin", "train_" + model));
            if (numbers.isEmpty() && flags.isEmpty()) return;
            var c = m.getCustomModelDataComponent();
            c.setFloats(numbers);
            c.setFlags(flags);
            m.setCustomModelDataComponent(c);
        });
        return i;
    }
    /** Nothing is sent when it shows that already. */
    void show(String name, List<Float> n, List<Boolean> f) {
        if (name.equals(model) && n.equals(numbers) && f.equals(flags)) return;
        model = name; numbers = n; flags = f;
        if (there() && now instanceof ItemDisplay d) { d.setItemStack(item()); sent++; }
    }
    void show(String name) { show(name, List.of(), List.of()); }
    void write(Component c) { if (c.equals(words)) return; words = c; if (there() && now instanceof TextDisplay d) { d.text(c); sent++; } }
    /** Turns on over that many ticks. The players' games do the movement, and only start when the delay changes. */
    void spin(float angle, int ticks) {
        turnNow.set(turn).rotateX(angle);
        if (!there()) return;
        now.setInterpolationDelay(late = -1 - late);
        now.setInterpolationDuration(ticks);
        now.setTransformation(new Transformation(shift, new Quaternionf(turnNow), size, new Quaternionf()));
        sent++;
    }
    private final Quaternionf turnNow = new Quaternionf();
}
