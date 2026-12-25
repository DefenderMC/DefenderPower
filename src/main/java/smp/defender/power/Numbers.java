package smp.defender.power;

/** The numbers of the power, counted in blocks of driving. All of them are a DRAFT until the owner has tried it and decided. No game code here, so the tests can use it. */
final class Numbers {
    // What one piece of fuel is worth.
    static final double LOG = 20, COAL = 100, BLAZE_ROD = 300, COAL_BLOCK = 900, LAVA = 1000;
    /** What a power station stores, and how much fuel its boilers take out of the bunker early. */
    static final double STORE = 20000, RESERVE = 6400;
    /** What one boiler and one water wheel make in a second. At full speed a train uses 30. */
    static final double BOILER = 30, WHEEL = 5;
    /** How many boilers or wheels one turbine takes, and how many wheels count. */
    static final int TURBINE = 2, WHEELS = 4;
    /** Coal as a backup starts under the first part of the store and stops at the second. */
    static final double BACKUP_FROM = 0.25, BACKUP_TO = 0.35;
    /** How far a machine may be from its desk, and the transformer from a pole. */
    static final double MACHINES = 24, CABLE = 48;

    /** Houses: how far a cable reaches from pole to pole, from the small transformer to a house box, and how far a box supplies. */
    static final double POLES = 26, HOUSE = 24, AREA = 16;
    /** Big towers: how far a thick cable reaches to the next tower, to a substation, and to the big transformer, whose end is low. */
    static final double TOWERS = 80, STATION = 50, START = 40;
    /** How deep the feet of a tower go down by themselves. */
    static final int DEEP = 30;
    /** How far a small power house may be from a wire pole. */
    static final double WIRE = 16;
    /** How many houses a small transformer takes, how many cables a pole, and how many lamps a house. */
    static final int HOUSES = 4, CABLES = 4, LAMPS = 40;
    /** What one lamp uses in a second. One coal is 83 minutes of light. */
    static final double LAMP = 0.02;
    /** When a train uses the same power station, houses stop under the first part of the store and come back at the second. */
    static final double HOUSE_STOP = 0.2, HOUSE_BACK = 0.3;

    private Numbers() {}
}
