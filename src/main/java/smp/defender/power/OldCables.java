package smp.defender.power;

import java.util.*;
import java.util.function.Predicate;
import org.bukkit.Location;
import smp.defender.power.api.PowerNet;

/**
 * Up to 1.0 a big transformer joined the nearest wire by itself. Now a small power house does that. So that no railway loses its power by the update, a transformer that was there before keeps its cable
 * to the line that it was joined to, until a small power house gives that line power. After that the old cable never comes back.
 */
final class OldCables {
    /** Transformers that were there before the update. null until the file is read, then every transformer counts as an old one. */
    Set<String> old;
    /** The tracks that each of them may still give power to. */
    final Map<String, Set<String>> lines = new LinkedHashMap<>();
    /** From now on an old transformer that was joined to nothing gets no old cable either. */
    boolean settled;
    boolean changed;

    static boolean meet(Set<String> a, Set<String> b) { return a.size() > b.size() ? meet(b, a) : a.stream().anyMatch(b::contains); }

    /** Where the old cable of this transformer goes, or null. */
    PowerNet.Hook hook(PowerNet net, String transformer, Location from, double most, UUID owner) {
        PowerNet.Hook any = net.nearest(from, most, owner);
        if (any == null || old == null || !net.knowsLines()) return any;
        Set<String> mine = lines.get(transformer);
        if (mine == null) {
            if (settled || !old.contains(transformer)) return null;
            lines.put(transformer, new LinkedHashSet<>(net.line(any)));
            changed = true;
            return any;
        }
        if (mine.isEmpty()) return null;
        Map<Object, Boolean> known = new IdentityHashMap<>();
        Predicate<PowerNet.Hook> fits = h -> known.computeIfAbsent(h.part(), k -> meet(net.line(h), mine));
        PowerNet.Hook h = fits.test(any) ? any : net.nearest(from, most, owner, fits);
        // The line may have grown.
        if (h != null) changed |= mine.addAll(net.line(h));
        return h;
    }
    /** A small power house gives power to this line now. */
    void replaced(Set<String> line) { for (Set<String> l : lines.values()) changed |= l.removeAll(line); }
}
