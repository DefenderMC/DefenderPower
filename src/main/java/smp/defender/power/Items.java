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
    SMALL("power_small", "Small Transformer", 16, "It gives no power to houses any more", "Take a Street Box"),
    BOX("power_box", "House Box", 16, "For the wall. Gives power to everything within 16 blocks", "Its meter shows what the house uses", "Join it with the Cable Connector"),
    LAMP("power_lamp", "Ceiling Lamp", 64, "Right-click the ceiling with it"),
    RING("power_lamp_ring", "Ring Lamp", 64, "Right-click the ceiling with it", "2 blocks wide, hangs 1 block under the ceiling"),
    LINE("power_lamp_line", "Line Lamp", 64, "Right-click the ceiling with it", "3 blocks long, along the way you look"),
    PENDANT("power_lamp_pendant", "Pendant Lamp", 64, "Right-click the ceiling with it", "Hangs 1 block under the ceiling"),
    PANEL_LAMP("power_lamp_panel", "Panel Lamp", 64, "Right-click the ceiling with it", "Flat, 1 x 1 block"),
    RAIL("power_rail", "Small Power House", 16, "Gives power to a train line", "Place it within 16 blocks of a wire pole", "Power poles bring the power to it"),
    SWITCH("power_switch", "Light Switch", 64, "Right-click the wall with it", "Join it with its lamps: click it with a Cable Connector, then the lamps"),
    TOWER("power_tower", "Power Tower", 16, "For long ways, at most 80 blocks apart", "Stands on land and in water", "Normal poles join at a substation"),
    STATION("power_station", "Substation", 16, "Power towers come in, normal poles go out", "Needs 13 x 10 blocks of flat ground"),
    BIG_BOILER("plant_boiler", "Big Boiler", 16, "Burns coal and makes steam, needs a minute to get hot", "Needs a Tall Chimney behind it, water, coal and a Steam Turbine", "5 x 5 blocks, 8 high"),
    BIG_TURBINE("plant_turbine", "Steam Turbine", 16, "One for 2 Big Boilers, within 24 blocks", "Needs a Cooling Tower behind it", "12 x 5 blocks"),
    BIG_CHIMNEY("plant_chimney", "Tall Chimney", 16, "One straight behind every Big Boiler, within 6 blocks", "17 blocks high"),
    YARD("plant_bunker", "Coal Yard", 16, "Fuel goes in the barrel in front, hoppers can fill it", "In one line with the Big Boilers, 4 to 24 blocks beside them", "7 x 7 blocks"),
    COOLER("plant_cooler", "Cooling Tower", 16, "One behind every Steam Turbine, within 16 blocks", "13 x 13 blocks, 16 high"),
    PUMP("plant_pump", "Water Pump", 16, "Place it at the edge of a sea or a river", "Its pipe hangs into the water. One is enough for 4 Big Boilers"),
    WALL("plant_wall", "Control Wall", 16, "Screens, switches for the boilers, the fuse and the red button", "Needs a Control Desk within 40 blocks"),
    BIG_TRANSFORMER("power_yard", "Big Transformer", 16, "The power leaves the station here, for towers and for poles", "Needs 13 x 10 blocks of flat ground, within 40 blocks of the desk", "The cables of the small Transformer move over by themselves"),
    FOOT("power_foot_piece", "Pole to Ground", 16, "Not used any more, because it hides the cable", "Place a Street Box beside the pole"),
    UNDER("power_under", "Underground Cable", 1, "Not used any more, because it hides the cable", "Take Cable Hooks"),
    TIE("power_tie", "Cable Connector", 1, "Click one thing, then the other, and they are joined", "Works for poles, hooks and boxes that see each other", "Click the same two again to take the cable off", "Also joins a light switch with its lamps"),
    HOOK("power_hook", "Cable Hook", 64, "For walls and ceilings, at most 16 blocks apart", "Click a Street Box with it, then place one hook after the other", "The cable goes from the last hook to the next one"),
    JUNCTION("power_junction", "Junction Box", 16, "One cable goes in, up to 4 come out", "For a wall, a ceiling or the ground", "Gives power only when a cable from a Street Box comes in"),
    STREET("power_street", "Street Box", 16, "Place it right beside a power pole", "It has 4 places for cables, for up to 4 houses"),
    DEPOT("power_depot", "Depot Transformer", 16, "For the train depot. Place it outside, within 16 blocks of a wire pole", "Power towers or poles bring the power to it", "9 x 6 blocks, 7 high"),
    RACK("power_rack", "Depot Battery", 16, "Trains go on at 40 km/h for 4 minutes when the power is gone", "Join it to the Depot Transformer with Cable Hooks. A depot takes 2", "5 x 2 blocks, 5 high"),
    PANEL("power_panel", "Depot Control Room", 16, "Shows the trains, the battery and the wire", "Join it to the Depot Transformer with Cable Hooks", "9 x 3 blocks, 5 high"),
    BEACON("power_beacon", "Depot Red Lamp", 16, "For a wall of the depot", "It is on while the trains drive with the battery");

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
    /** Only since 2.1, see cables.yml. */
    boolean fresh() { return ordinal() >= FOOT.ordinal() && ordinal() <= STREET.ordinal(); }
    /** Only since 3.2, see depots.yml. */
    boolean depot() { return ordinal() >= DEPOT.ordinal(); }
    /** With this a player clicks two things. */
    boolean cable() { return this == TIE; }
    /** What took the place of this one, or null when it is still made. */
    String instead() {
        return switch (this) {
            case BOILER, WHEEL -> "Big Boiler";
            case CHIMNEY -> "Tall Chimney";
            case TURBINE -> "Steam Turbine";
            case BUNKER -> "Coal Yard";
            case TRANSFORMER -> "Big Transformer";
            case RAIL -> "Depot Transformer";
            case SMALL, FOOT -> "Street Box";
            case UNDER -> "Cable Hook";
            default -> null;
        };
    }
    /** Since 3.2.3 nobody can craft, get or place these. What stands in a world from before works as always, and gives its materials back when it is picked up. */
    boolean old() { return instead() != null; }
    /** Said to somebody with an old one in the hand. */
    String refused() { return "The " + name + " is not used any more. Take a " + instead(); }
    static void recipes(Plugin plugin) { for (Items t : values()) if (t.old()) plugin.getServer().removeRecipe(t.key); else if (Draft.modern(t).isEmpty()) t.recipe(plugin, Draft.recipe(t.id), Draft.PARTS); else {
        // Out of a Ceiling Lamp, in any order.
        org.bukkit.inventory.ShapelessRecipe r = new org.bukkit.inventory.ShapelessRecipe(t.key, t.make(1));
        r.addIngredient(new org.bukkit.inventory.RecipeChoice.ExactChoice(LAMP.make(1)));
        Draft.modern(t).forEach(r::addIngredient);
        plugin.getServer().removeRecipe(t.key);
        plugin.getServer().addRecipe(r);
    } }
}
