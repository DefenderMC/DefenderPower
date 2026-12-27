package smp.defender.power;

import java.util.Map;
import org.bukkit.Material;
import smp.defender.common.Part;

/** What the machines cost in survival. The old ones have no recipe any more, see Items.old. The numbers of the power are in Numbers. */
final class Draft {
    /** The letters in the recipes. p is any planks. */
    static final Map<Character, Material> PARTS = Map.ofEntries(
        Map.entry('I', Material.IRON_INGOT), Map.entry('S', Material.SMOOTH_STONE), Map.entry('R', Material.REDSTONE), Map.entry('B', Material.IRON_BLOCK), Map.entry('G', Material.GLASS),
        Map.entry('K', Material.COPPER_BLOCK), Map.entry('P', Material.PISTON), Map.entry('Q', Material.REDSTONE_BLOCK), Map.entry('c', Material.COPPER_INGOT), Map.entry('w', Material.WATER_BUCKET),
        Map.entry('f', Material.BLAST_FURNACE), Map.entry('b', Material.BRICKS), Map.entry('r', Material.CAMPFIRE), Map.entry('h', Material.HOPPER), Map.entry('l', Material.LIGHTNING_ROD),
        Map.entry('m', Material.COMPARATOR), Map.entry('T', Material.TORCH), Map.entry('v', Material.LEVER));

    static Part.Cost recipe(String id) {
        return switch (id) {
            case "desk" -> new Part.Cost(1, "GGG", "RmR", "IBI");
            case "power_pole" -> new Part.Cost(2, "cIc", " p ", "pSp");
            case "power_tower" -> new Part.Cost(1, "cIc", "IBI", "SIS");
            case "power_station" -> new Part.Cost(1, "KIK", "BQB", "SSS");
            case "power_box" -> new Part.Cost(1, "III", "GmR", "III");
            case "power_lamp" -> new Part.Cost(4, "cIc", "GTG");
            case "power_switch" -> new Part.Cost(2, "I", "v", "R");
            case "plant_boiler" -> new Part.Cost(1, "BKB", "BfB", "BwB");
            case "plant_turbine" -> new Part.Cost(1, "BKB", "PQP", "BKB");
            case "plant_chimney" -> new Part.Cost(1, "bIb", "brb", "bBb");
            case "plant_bunker" -> new Part.Cost(1, "S S", "PhP", "SBS");
            case "plant_cooler" -> new Part.Cost(1, "S S", "SwS", "SBS");
            case "plant_pump" -> new Part.Cost(1, "cPc", "BKB", " w ");
            case "plant_wall" -> new Part.Cost(1, "GGG", "QmQ", "BBB");
            case "power_yard" -> new Part.Cost(1, "KlK", "BKB", "SQS");
            case "power_tie" -> new Part.Cost(1, "I I", " I ", " c ");
            case "power_hook" -> new Part.Cost(8, "Ic", "I ");
            case "power_junction" -> new Part.Cost(1, "III", "cKc", "III");
            case "power_street" -> new Part.Cost(1, "III", "KIK", "SRS");
            case "power_depot" -> new Part.Cost(1, "KlK", "BQB", "SBS");
            case "power_rack" -> new Part.Cost(1, "IcI", "QKQ", "IcI");
            case "power_panel" -> new Part.Cost(1, "GGG", "RmR", "BQB");
            case "power_beacon" -> new Part.Cost(1, "GRG", " I ");
            default -> throw new IllegalArgumentException(id);
        };
    }

    /** What a modern lamp costs, beside one Ceiling Lamp. Empty for everything else. */
    static java.util.List<Material> modern(Items i) {
        return switch (i) {
            case RING -> java.util.List.of(Material.BLACK_DYE, Material.IRON_INGOT);
            case LINE -> java.util.List.of(Material.BLACK_DYE, Material.COPPER_INGOT);
            case PENDANT -> java.util.List.of(Material.BLACK_DYE, Material.STRING);
            case PANEL_LAMP -> java.util.List.of(Material.WHITE_DYE);
            default -> java.util.List.of();
        };
    }

    /** What an old one did cost, the same in every version that had a recipe for it. Only for giving it back. */
    static Part.Cost was(Items old) {
        return switch (old) {
            case BOILER -> new Part.Cost(1, "BwB", "cfc", "BbB");
            case CHIMNEY -> new Part.Cost(1, "b b", "brb", "b b");
            case TURBINE -> new Part.Cost(1, "IKI", "PQP", "BBB");
            case BUNKER -> new Part.Cost(1, "p p", "php", "SSS");
            case WHEEL -> new Part.Cost(1, "pIp", "IBI", "pIp");
            case TRANSFORMER -> new Part.Cost(1, "clc", "IKI", "SSS");
            case SMALL -> new Part.Cost(1, "ccc", "IKI", "IRI");
            case RAIL -> new Part.Cost(1, "bbb", "bKb", "IRI");
            default -> throw new IllegalArgumentException(old.id);
        };
    }
    /** The materials in it. The water is gone: its bucket came back to the player who crafted the boiler. Nobody knows which planks it were, so they are oak. */
    static Map<Material, Integer> materials(Items old) {
        Map<Material, Integer> all = new java.util.EnumMap<>(Material.class);
        for (char c : String.join("", was(old).rows()).toCharArray()) if (c != ' ' && c != 'w') all.merge(c == 'p' ? Material.OAK_PLANKS : PARTS.get(c), 1, Integer::sum);
        return all;
    }

    private Draft() {}
}
