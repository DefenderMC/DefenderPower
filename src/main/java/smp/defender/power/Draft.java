package smp.defender.power;

import java.util.Map;
import org.bukkit.Material;
import smp.defender.common.Part;

/** What the machines cost in survival. All of it is a DRAFT until the owner has tried it and decided. The numbers of the power are in Numbers. */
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
            case "boiler" -> new Part.Cost(1, "BwB", "cfc", "BbB");
            case "chimney" -> new Part.Cost(1, "b b", "brb", "b b");
            case "turbine" -> new Part.Cost(1, "IKI", "PQP", "BBB");
            case "bunker" -> new Part.Cost(1, "p p", "php", "SSS");
            case "wheel" -> new Part.Cost(1, "pIp", "IBI", "pIp");
            case "transformer" -> new Part.Cost(1, "clc", "IKI", "SSS");
            case "power_pole" -> new Part.Cost(2, "cIc", " p ", "pSp");
            case "power_small" -> new Part.Cost(1, "ccc", "IKI", "IRI");
            case "power_rail" -> new Part.Cost(1, "bbb", "bKb", "IRI");
            case "power_tower" -> new Part.Cost(1, "cIc", "IBI", "SIS");
            case "power_station" -> new Part.Cost(1, "KIK", "BQB", "SSS");
            case "power_box" -> new Part.Cost(1, "III", "GmR", "III");
            case "power_lamp" -> new Part.Cost(4, "cIc", "GTG");
            case "power_switch" -> new Part.Cost(2, "I", "v", "R");
            default -> throw new IllegalArgumentException(id);
        };
    }

    private Draft() {}
}
