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

    /** Houses: how far a cable reaches from pole to pole, and how far a box supplies. */
    static final double POLES = 26, AREA = 16;
    /** How far a lamp may be from its light switch. */
    static final double SWITCH = 64;
    /** Big towers: how far a thick cable reaches to the next tower, to a substation, and to the big transformer, whose end is low. */
    static final double TOWERS = 80, STATION = 50, START = 40;
    /** How deep the feet of a tower go down by themselves. */
    static final int DEEP = 30;
    /** How far a small power house may be from a wire pole. */
    static final double WIRE = 16;
    /** How many houses a street box takes, how many cables a pole, and how many lamps a house. */
    static final int HOUSES = 4, CABLES = 4, LAMPS = 40;
    /** What one lamp uses in a second. One coal is 83 minutes of light. */
    static final double LAMP = 0.02;
    /** When a train uses the same power station, houses stop under the first part of the store and come back at the second. */
    static final double HOUSE_STOP = 0.2, HOUSE_BACK = 0.3;

    // The cables of the houses, since 3.0. All of them can be seen.
    /** How far a street box may be from its pole: at most one block is between them. */
    static final int BESIDE = 2;
    /** How far a cable reaches from a street box, a hook or a junction box to the next one or to a house box. */
    static final double HOOKS = 16;
    /** How many cables a hook and a junction box take: one in and one out, and one in and four out. */
    static final int HOOK_CABLES = 2, JUNCTION_CABLES = 5;
    /** What one unit of power is: 1 in a second is 1 kW, so a lamp has 20 watts and a fast train 30 kW. This many are one kWh. */
    static final double KWH = 3600;

    // The train depot, since 3.2.
    /** What one battery rack holds: 4 minutes for one train at 40 km/h. And how many racks one depot takes. */
    static final double RACK = 2667, SLOW = 40 / 3.6;
    static final int RACKS = 2, DEPOT_CABLES = 2;
    /** So much goes into the battery in a second, so an empty one is full after 20 minutes. */
    static final double CHARGE = 4.5;
    /** The battery only fills while the power station has this part of its store. That is over HOUSE_BACK, so the houses never wait for it. */
    static final double CHARGE_FROM = 0.4;
    /** From the battery back to the power station only when there is so much in its store, so the trains do not jerk. */
    static final double DEPOT_BACK = 1000;
    /** How far a red lamp may be from its depot. */
    static final double BEACON = 32;

    // The realistic power house, since 2.0.
    /** What a big boiler makes and a steam turbine takes in a second. */
    static final double BIG_BOILER = 60, BIG_TURBINE = 120;
    /** Seconds until a big boiler is hot, and until it is cold again. */
    static final int HEAT = 60, COOL = 180;
    /** Fuel in a second while it heats up, and while it only stays warm. */
    static final double HEATING = 10, WARM = 1;
    /** What the fuse holds for every steam turbine and for every old turbine beside it, in a second. */
    static final double FUSE_BIG = 200, FUSE_OLD = 100;
    /** Seconds with too much load until the lights flicker, and until the fuse is out. */
    static final int FLICKER = 5, FUSE = 20;
    /** The most of them in one power station, and how far they may be from the desk. */
    static final int BIG_BOILERS = 4, BIG_TURBINES = 2;
    static final double BIG_NEAR = 40;
    /** How long the pipes and the belt may be. The belt is counted from wall to wall. */
    static final double STEAM_PIPE = 24, SMOKE_PIPE = 6, WATER_PIPE = 32, COOL_PIPE = 16, BELT_LEAST = 4, BELT_MOST = 24;
    /** How far a player may be to see the pictures of it. 7 chunks. */
    static final double SEEN = 112;

    private Numbers() {}
}
