package smp.defender.power;

import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import smp.defender.common.Part;

/** What players craft. */
enum Items implements Part {
    DESK("desk", "Control Desk", 1, "The middle of a power station", "Machines within 24 blocks join by themselves"),
    BOILER("boiler", "Boiler", 16, "Burns coal, wood, blaze rods or lava", "Needs a chimney, a coal bunker and a turbine"),
    CHIMNEY("chimney", "Chimney", 16, "One for every boiler, 9 blocks high"),
    TURBINE("turbine", "Turbine", 16, "Makes the power", "One for 2 boilers or 2 water wheels"),
    BUNKER("bunker", "Coal Bunker", 16, "Fuel goes in the barrel in front", "Hoppers can fill it"),
    WHEEL("wheel", "Water Wheel", 16, "Right-click water with it", "Free power, up to 4 for a station"),
    TRANSFORMER("transformer", "Transformer", 16, "The power leaves the station here", "Power poles bring it to houses and to the railway"),
    POLE("power_pole", "Power Pole", 64, "Click one after the other, at most 26 blocks apart", "The cable joins by itself"),
    SMALL("power_small", "Small Transformer", 16, "Click a power pole with it", "For up to 4 houses within 24 blocks"),
    BOX("power_box", "House Box", 16, "For the wall. Gives power to everything within 16 blocks"),
    LAMP("power_lamp", "Ceiling Lamp", 64, "Right-click the ceiling with it"),
    RAIL("power_rail", "Small Power House", 16, "Gives power to a train line", "Place it within 16 blocks of a wire pole", "Power poles bring the power to it"),
    SWITCH("power_switch", "Light Switch", 64, "Right-click the wall with it", "It is for the lamps that are nearest to it"),
    TOWER("power_tower", "Power Tower", 16, "For long ways, at most 80 blocks apart", "Stands on land and in water", "Normal poles join at a substation"),
    STATION("power_station", "Substation", 16, "Power towers come in, normal poles go out", "Needs 13 x 10 blocks of flat ground");

    final String id, name;
    final NamespacedKey key;
    private final int stack;
    private final String[] help;

    Items(String id, String name, int stack, String... help) { this.id = id; this.name = name; this.stack = stack; this.help = help; key = Part.key(id); }

    @Override public String id() { return id; }
    @Override public String label() { return name; }
    @Override public int stack() { return stack; }
    @Override public String[] help() { return help; }
    @Override public NamespacedKey key() { return key; }

    static Items of(ItemStack i) { return Part.of(i, values()); }
    static void recipes(Plugin plugin) { for (Items t : values()) t.recipe(plugin, Draft.recipe(t.id), Draft.PARTS); }
}
