# DefenderPower ⚡

**Power stations for survival Minecraft. Burn coal or use water, build power lines and light up your house. No mods for players.**

![A power station with boilers, chimneys, turbines and water wheels](docs/plant.png)

<sub>Pictures are drawn from the plugin's own models, not taken in the game.</sub>

**New here?** [Install it](#install), then follow [the guide](#the-guide). It explains every item and every button.

## What it can do

- **Power stations**: boilers for coal, wood, blaze rods and lava, or water wheels that need no fuel
- **A control desk** with a screen: what is stored, how much fuel is left, what is used and what is broken
- **Power lines**: poles for short ways, 24 blocks high towers for long ways, and substations between them
- **Lights for houses**: a house box on the wall, ceiling lamps and light switches
- **Power for trains**: with [DefenderTrain](https://github.com/DefenderMC/DefenderTrain) the wire over the track gets its power from here

## Install

1. Download the jar from [Releases](https://github.com/DefenderMC/DefenderPower/releases) and put it into the `plugins` folder of your Paper server.
2. Set [DefenderPack](https://github.com/DefenderMC/DefenderPack) as the server's resource pack. [Here is how](https://github.com/DefenderMC/DefenderPack#how-to-install-it). Without it the items and screens look broken.
3. Restart.

Optional: **PacketEvents**. It hides the player's own items while a screen is open.

## The guide

1. [Build a coal power station](#1-build-a-coal-power-station)
2. [Or use water](#2-or-use-water)
3. [Light up your house](#3-light-up-your-house)
4. [Bring power far away](#4-bring-power-far-away)
5. [Power for a train](#5-power-for-a-train)
6. [Pick things up](#6-pick-things-up)
7. [It does not work?](#it-does-not-work)

Everything can be crafted in survival, and all recipes are in the recipe book. Admins get a whole station with `/power kit`.

**Hold a part in your hand to see where it will stand.** Gold dots mean that it fits, red dots mean that something is in the way. For the big machines, the white dots are the front.

### 1. Build a coal power station

![Coal bunker, boiler, chimney, turbine, control desk and transformer](docs/how-coal.png)

The machines join by themselves. There are no pipes or cables inside the station. They only have to be **within 24 blocks of the Control Desk**.

**Control Desk.** The middle of your station. Place it first and right-click it for the screen.

<img src="docs/recipes/desk.png" width="400" alt="Control Desk: 3 glass, redstone, comparator, redstone, iron ingot, block of iron, iron ingot">

**Boiler and Chimney.** The boiler burns the fuel. Every boiler needs its own chimney.

<img src="docs/recipes/boiler.png" width="400" alt="Boiler: block of iron, water bucket, block of iron, copper ingot, blast furnace, copper ingot, block of iron, bricks, block of iron"> <img src="docs/recipes/chimney.png" width="400" alt="Chimney: bricks on both sides, a campfire in the middle">

**Coal Bunker.** Put the fuel into the barrel at its front. Hoppers can fill it too.

<img src="docs/recipes/bunker.png" width="400" alt="Coal Bunker: planks, empty, planks, planks, hopper, planks, 3 smooth stone">

**Turbine.** It makes the power. One turbine is enough for 2 boilers.

<img src="docs/recipes/turbine.png" width="400" alt="Turbine: iron ingot, block of copper, iron ingot, piston, block of redstone, piston, 3 blocks of iron">

**Transformer.** The power leaves the station here.

<img src="docs/recipes/transformer.png" width="400" alt="Transformer: copper ingot, lightning rod, copper ingot, iron ingot, block of copper, iron ingot, 3 smooth stone">

| Fuel | Worth |
|---|---|
| Coal or charcoal | 1 coal |
| Log | 5 logs are 1 coal |
| Blaze rod | 3 coal |
| Block of coal | 9 coal |
| Lava bucket | 10 coal, and you get the bucket back |

Now right-click the **Control Desk**:

![The screen of the control desk](docs/screen.png)

| Button | What it does |
|---|---|
| ADD FUEL | Opens the coal bunker |
| COAL: ALWAYS or COAL: BACKUP | With BACKUP the coal only burns when the store is nearly empty, so the water works first |
| TURN OFF or TURN ON | Stops or starts the whole station |
| SHOW BROKEN | Tells you in the chat what is missing or wrong |

The power is counted in metres of train driving. The store is full at 20000m.

### 2. Or use water

![Water wheel, turbine, control desk and transformer](docs/how-water.png)

<img src="docs/recipes/wheel.png" width="400" alt="Water Wheel: planks, iron ingot, planks, iron ingot, block of iron, iron ingot, planks, iron ingot, planks">

1. Right-click **water** with the Water Wheel. It needs water under it, 4 blocks along and 2 across.
2. Place a **Turbine**, a **Control Desk** and a **Transformer**, just like above. One turbine is enough for 2 wheels.

Water is free, but slow: 6 wheels would make as much as 1 boiler, and only 4 count for one station. For lamps that is plenty. You can have coal and water in the same station. Then you need enough turbines for both.

### 3. Light up your house

![Transformer, power poles, small transformer, house box, ceiling lamp](docs/how-house.png)

**Step 1: Power Poles.** Place the first one near the Transformer, then one after the other to your house, **at most 26 blocks apart**. The cables join by themselves. A pole is 9 blocks high, so it needs free air over it.

<img src="docs/recipes/power_pole.png" width="400" alt="Power Pole: copper ingot, iron ingot, copper ingot, empty, planks, empty, planks, smooth stone, planks. Gives 2">

**Step 2: Small Transformer.** Right-click the last pole with it. It gives power to up to 4 houses within 24 blocks.

<img src="docs/recipes/power_small.png" width="400" alt="Small Transformer: 3 copper ingots, iron ingot, block of copper, iron ingot, iron ingot, redstone, iron ingot">

**Step 3: House Box.** Right-click a wall of your house. It gives power to everything within 16 blocks. Right-click it later to turn the whole house off, or press **Show the area** to see how far it reaches.

<img src="docs/recipes/power_box.png" width="400" alt="House Box: 3 iron ingots, glass, comparator, redstone, 3 iron ingots">

**Step 4: Ceiling Lamp.** Right-click the ceiling from below. One house can have 40 lamps.

<img src="docs/recipes/power_lamp.png" width="400" alt="Ceiling Lamp: copper ingot, iron ingot, copper ingot, glass, torch, glass. Gives 4">

**Step 5: Light Switch.** Right-click a wall. A lamp listens to the switch that is nearest to it. Without a switch it is always on. When there are more switches, right-click the lamp and press **Other switch**.

<img src="docs/recipes/power_switch.png" width="400" alt="Light Switch: iron ingot, lever, redstone, one below the other. Gives 2">

![A room with a house box, a light switch and a ceiling lamp](docs/room.png)

One coal keeps one lamp on for 83 minutes.

### 4. Bring power far away

Power Towers reach much further than poles, also over water.

![Transformer, power towers, substation, power poles](docs/how-towers.png)

![Power towers over water](docs/towers.png)

**Power Tower.** It is 24 blocks high and 5 wide. In water its feet go down to the ground by themselves, up to 30 blocks.

<img src="docs/recipes/power_tower.png" width="400" alt="Power Tower: copper ingot, iron ingot, copper ingot, iron ingot, block of iron, iron ingot, smooth stone, iron ingot, smooth stone">

**Substation.** Towers and poles can't join each other. The substation stands between them. It needs 13 x 10 blocks of flat ground.

<img src="docs/recipes/power_station.png" width="400" alt="Substation: block of copper, iron ingot, block of copper, block of iron, block of redstone, block of iron, 3 smooth stone">

1. Place the first tower **at most 40 blocks** from the Transformer.
2. Place the next towers **at most 80 blocks** apart.
3. Place a Substation **at most 50 blocks** from the last tower.
4. Go on with Power Poles from there, as in part 3.

### 5. Power for a train

This is for [DefenderTrain](https://github.com/DefenderMC/DefenderTrain).

![Transformer, power poles, small power house, wire pole](docs/how-train.png)

<img src="docs/recipes/power_rail.png" width="400" alt="Small Power House: 3 bricks, bricks, block of copper, bricks, iron ingot, redstone, iron ingot">

1. Put **Wire Poles** over the track first. They are a part of DefenderTrain.
2. Place the **Small Power House** within 16 blocks of a wire pole. It needs flat ground, 5 x 3 blocks. One is enough for a line.
3. Bring **Power Poles** from the Transformer to it.

One boiler is enough for one train at full speed. When the store gets low, the train goes first and the houses wait.

### 6. Pick things up

| What | How |
|---|---|
| Machines of the station | Empty hand, Shift + right-click |
| Poles, towers, substation, small power house, house box, lamp | Right-click, then **Pick up** |
| Light switch | Shift + right-click, then **Pick up** |
| Small transformer | Right-click its pole, then **Take the transformer** |

You get everything back. When you pick up the Control Desk, the power in its store is lost.

### It does not work?

| Problem | Answer |
|---|---|
| The station makes nothing | Press SHOW BROKEN on the Control Desk. It says what is missing |
| "Place a control desk within 24 blocks" | The machine is too far away, or there is no desk yet |
| "The next pole is 30 blocks away. A cable reaches 26" | Put a pole in between |
| "The cable hits ..." | A block is in the way. Leaves are fine |
| The house has no power | Right-click the House Box. It says why |
| The water wheel does not turn | It needs more water under it |

## Commands

| Command | What it does |
|---|---|
| `/power kit [house\|towers]` | A whole power station and power for two houses, or only the parts for houses or towers |
| `/power stats` | All power stations and what they make |
| `/power houses <on\|off>` | Turns the power for houses off and on again. Nothing is lost |
| `/power everyone <on\|off>` | Whether every player may use the stations, switches and lamps |

Permission: `defender.power` (OPs have it). Players need no permission to craft and build.

`config.yml` has one setting, `everyone-may-use`. It is the same as `/power everyone`.

## Build it yourself

You need Java 21 or newer and Maven.

```
mvn package
```

The jar is then `target/DefenderPower-1.2.1.jar`.

## Good to know

- Only the owner, their friends and admins pick things up or take fuel out. The friends come from DefenderTrain.
- Lamps here are pictures with real light, not redstone.
- The recipes and all numbers are still a first version and may change.
- Another plugin can use the power too, see `smp.defender.power.api`.
- The inner names `stalin:` and `stalinradio` are from the first version. Items that players already own depend on them, so they stay.
- If the server used the plugin under its old name, StalinPower, its folder is copied over at the first start.

## About

Made by Defender_XD1 for our own SMP, with a lot of help from AI. Tested on Paper 26.3.

## Licence

[GPL-3.0](LICENSE). It uses the API of PacketEvents (GPL-3.0).
