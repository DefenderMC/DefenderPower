# DefenderPower ⚡

**A realistic coal power station for survival Minecraft. Make steam, build power lines and light up your house. No mods for players.**

![A power station with boilers, chimneys, a turbine, a cooling tower and a coal belt](docs/plant.png)

<sub>Pictures are drawn from the plugin's own models, not taken in the game.</sub>

**New here?** [Install it](#install), then follow [the guide](#the-guide). It explains every item and every button.

## What it can do

- **A real power station**: boilers that heat up, a steam turbine, a cooling tower, a coal belt and a water pump. The pipes come by themselves
- **A control desk and a control wall**: what is stored, what burns, what is used and what is missing
- **Power lines that you can see**: towers, poles, street boxes and hooks, from the station to your house
- **Lights for houses**: a house box with a meter, 5 kinds of lamps and light switches
- **A train depot**: with [DefenderTrain](https://github.com/DefenderMC/DefenderTrain) the trains get their power from here, and batteries keep them going in a blackout
- **Power for lifts**: with [DefenderLift](https://github.com/DefenderMC/DefenderLift)

## Install

1. Download the jar from [Releases](https://github.com/DefenderMC/DefenderPower/releases) and put it into the `plugins` folder of your Paper server.
2. Set [DefenderPack](https://github.com/DefenderMC/DefenderPack) as the server's resource pack. [Here is how](https://github.com/DefenderMC/DefenderPack#how-to-install-it). Without it the items and screens look broken.
3. Restart.

Optional: **PacketEvents**. It hides the player's own items while a screen is open.

## The guide

1. [Build the power station](#1-build-the-power-station)
2. [Use it](#2-use-it)
3. [Bring power far away](#3-bring-power-far-away)
4. [Bring power to your house](#4-bring-power-to-your-house)
5. [Lamps and switches](#5-lamps-and-switches)
6. [Power for a train](#6-power-for-a-train)
7. [Pick things up](#7-pick-things-up)
8. [It does not work?](#it-does-not-work)

Everything can be crafted in survival, and all recipes are in the recipe book. Admins get a whole station with `/power kit`.

**Hold a part in your hand to see where it will stand.** Gold dots mean that it fits, red dots mean that something is in the way. For the big machines, the white dots are the front.

### 1. Build the power station

![The power station from above](docs/how-plant.png)

Look for flat ground beside water, about 45 x 30 blocks. The pipes, the coal belt and the cables inside the station come by themselves.

**Step 1: Control Desk.** The middle of your station. Everything else has to be **within 40 blocks** of it.

<img src="docs/recipes/desk.png" width="400" alt="Recipe: Control Desk">

**Step 2: Big Boiler and Tall Chimney.** The boiler burns the coal and makes steam. It is 5 x 5 blocks and 8 high. The chimney stands **straight behind it, at most 6 blocks away**, and is 17 blocks high. One station can have 4 boilers.

<img src="docs/recipes/plant_boiler.png" width="400" alt="Recipe: Big Boiler"> <img src="docs/recipes/plant_chimney.png" width="400" alt="Recipe: Tall Chimney">

**Step 3: Steam Turbine and Cooling Tower.** The turbine makes the power. It is 12 x 5 blocks and stands **within 24 blocks of the boiler**. One is enough for 2 boilers, and a station can have 2. The Cooling Tower stands **straight behind it, within 16 blocks**. It needs 13 x 13 blocks and is 16 high.

<img src="docs/recipes/plant_turbine.png" width="400" alt="Recipe: Steam Turbine"> <img src="docs/recipes/plant_cooler.png" width="400" alt="Recipe: Cooling Tower">

**Step 4: Coal Yard.** Place it **in one line with the boilers, 4 to 24 blocks beside them**. It is 7 x 7 blocks. Put the fuel into the barrel at its front. Hoppers can fill it too.

<img src="docs/recipes/plant_bunker.png" width="400" alt="Recipe: Coal Yard">

**Step 5: Water Pump.** Place it **at the edge of a sea or a river**, within 32 blocks of the boilers. Its pipe hangs into the water, which may be at most 4 blocks down. One is enough for 4 boilers.

<img src="docs/recipes/plant_pump.png" width="400" alt="Recipe: Water Pump">

**Step 6: Big Transformer.** The power leaves the station here. It needs 13 x 10 blocks of flat ground.

<img src="docs/recipes/power_yard.png" width="400" alt="Recipe: Big Transformer">

**If you like: Control Wall.** Big screens, a switch for every boiler, the fuse and a red button that turns everything off. It is 9 x 3 blocks. One for each station.

<img src="docs/recipes/plant_wall.png" width="400" alt="Recipe: Control Wall">

![The Control Wall](docs/wall.png)

### 2. Use it

| Fuel | Worth |
|---|---|
| Coal or charcoal | 1 coal |
| Log | 5 logs are 1 coal |
| Blaze rod | 3 coal |
| Block of coal | 9 coal |
| Lava bucket | 10 coal, and you get the bucket back |

A cold boiler needs **about a minute** until it is hot. After it stops, it stays warm for 3 minutes.

![A boiler with its gauges](docs/boiler.png)

Right-click the **Control Desk** for its screen. The power is counted in metres of train driving. The store is full at 20000m.

| Button | What it does |
|---|---|
| ADD FUEL | Opens the barrel of the Coal Yard |
| COAL: ALWAYS or COAL: BACKUP | With BACKUP the coal only burns when the store is nearly empty |
| TURN OFF or TURN ON | Stops or starts the whole station |
| SHOW BROKEN | Tells you in the chat what is missing or wrong, and who uses power |

**The fuse.** One turbine carries 200m a second. With more than that for 20 seconds, the fuse goes out and everything is dark. Click the Control Desk, or press FUSE on the Control Wall, to turn it on again.

![A steam turbine](docs/turbine.png)

### 3. Bring power far away

Is your house near the station? Then go straight to part 4 and start with a Power Pole at the Big Transformer.

![Big Transformer, power towers, substation, power poles](docs/how-towers.png)

![Power towers over water](docs/towers.png)

**Power Tower.** It is 24 blocks high and 5 wide. In water its feet go down to the ground by themselves, up to 30 blocks.

<img src="docs/recipes/power_tower.png" width="400" alt="Recipe: Power Tower">

**Substation.** Towers come in, normal poles go out. It needs 13 x 10 blocks of flat ground.

<img src="docs/recipes/power_station.png" width="400" alt="Recipe: Substation">

1. Place the first tower **at most 40 blocks** from the Big Transformer.
2. Place the next towers **at most 80 blocks** apart.
3. Place a Substation **at most 50 blocks** from the last tower.
4. Go on with Power Poles from there.

### 4. Bring power to your house

![Last pole, street box, cable hooks, house box, lamps](docs/how-house.png)

**Step 1: Power Poles.** Place one after the other to your house, **at most 26 blocks apart**. The cables join by themselves. A pole is 9 blocks high, so it needs free air over it. It takes up to 4 cables.

<img src="docs/recipes/power_pole.png" width="400" alt="Recipe: Power Pole. Gives 2">

**Step 2: Street Box.** Place it right beside the last pole. It joins the pole by itself and has places for 4 houses.

<img src="docs/recipes/power_street.png" width="400" alt="Recipe: Street Box">

**Step 3: Cable Hooks.** Right-click the Street Box with a hook. Then place one hook after the other on walls and ceilings up to your house, **at most 16 blocks apart**. The cable follows you. It never goes through a block. If something is in the way, the game says which block.

<img src="docs/recipes/power_hook.png" width="400" alt="Recipe: Cable Hook. Gives 8">

**Step 4: House Box.** Hang it on a wall. Then take a **Cable Connector**, click the last hook and then the House Box. The house has power now.

<img src="docs/recipes/power_box.png" width="400" alt="Recipe: House Box"> <img src="docs/recipes/power_tie.png" width="400" alt="Recipe: Cable Connector">

Right-click the House Box to see what your house uses now, today and since you built it. **Show the area** shows how far it reaches. That is 16 blocks.

**If you like: Junction Box.** One cable goes in, and up to 4 come out. It needs a cable that comes from a Street Box.

<img src="docs/recipes/power_junction.png" width="400" alt="Recipe: Junction Box">

The **Cable Connector** joins any two things of a line that see each other. Click the same two again to take the cable off.

### 5. Lamps and switches

One House Box is enough for 40 lamps within 16 blocks.

<img src="docs/recipes/power_lamp.png" width="400" alt="Recipe: Ceiling Lamp. Gives 4">

Right-click the ceiling from below with the lamp. Out of a Ceiling Lamp you can make 4 modern ones:

![The four modern lamps in a room](docs/lamps.png)

<img src="docs/recipes/power_lamp_ring.png" width="400" alt="Recipe: Ring Lamp"> <img src="docs/recipes/power_lamp_line.png" width="400" alt="Recipe: Line Lamp">
<img src="docs/recipes/power_lamp_pendant.png" width="400" alt="Recipe: Pendant Lamp"> <img src="docs/recipes/power_lamp_panel.png" width="400" alt="Recipe: Panel Lamp">

| Lamp | Free blocks under the ceiling |
|---|---|
| Ring Lamp | 3 x 3 |
| Line Lamp | 3 in a row. It lies the way you look |
| Pendant Lamp, Panel Lamp | 1 |

**Light Switch.** Right-click a wall with it.

<img src="docs/recipes/power_switch.png" width="400" alt="Recipe: Light Switch. Gives 2">

A lamp without a switch is always on. You join them by hand:

![Take a Cable Connector, click the switch, click its lamps, click the switch again](docs/how-switch.png)

1. Take a **Cable Connector** and right-click the switch.
2. Right-click its lamps, one after the other. They may be up to 64 blocks away.
3. Right-click the switch again. Done.

This wire can't be seen. With the Cable Connector in your hand, blue dots show which lamps belong to a switch. The same clicks again take a lamp off.

One coal keeps one lamp on for 83 minutes. A house only uses power while a player is near.

### 6. Power for a train

This is for [DefenderTrain](https://github.com/DefenderMC/DefenderTrain).

![Wire pole, depot transformer, cable hooks, batteries, control room](docs/how-depot.png)

1. Put **Wire Poles** over the track first. They are a part of DefenderTrain.
2. Place the **Depot Transformer** outside, **within 16 blocks of a wire pole**. Its front looks at the track. It needs 9 x 6 blocks and is 7 high.
3. Bring a **Power Tower** or a **Power Pole** to it. The cable joins by itself. **Now the trains have power.**

<img src="docs/recipes/power_depot.png" width="400" alt="Recipe: Depot Transformer">

**If you like: batteries for a blackout.**

4. Click the front of the Depot Transformer with a **Cable Hook**, and bring the cable to where the batteries will stand.
5. Place up to 2 **Depot Batteries** and the **Depot Control Room**. Join them with the Cable Connector: last hook, first battery, second battery, control room.
6. Hang a **Depot Red Lamp** on a wall, within 32 blocks of the transformer. It is on while the trains use the battery.

<img src="docs/recipes/power_rack.png" width="400" alt="Recipe: Depot Battery"> <img src="docs/recipes/power_panel.png" width="400" alt="Recipe: Depot Control Room">
<img src="docs/recipes/power_beacon.png" width="400" alt="Recipe: Depot Red Lamp">

One battery keeps one train going for 4 minutes at 40 km/h. An empty one is full again after about 20 minutes. They only fill while the station has 40 % in its store. The control room shows the trains and the battery, and turns the wire on and off.

When the store of the station falls under 20 %, the houses on a station with trains go dark first. They come back at 30 %.

### 7. Pick things up

| What | How |
|---|---|
| Machines of the station | Empty hand, Shift + right-click |
| Poles, towers, boxes, hooks, lamps, everything of the depot | Right-click, then **Pick up** |
| Light switch | Shift + right-click, then **Pick up** |

You get everything back. When you pick up the Control Desk, the power in its store is lost.

### It does not work?

| Problem | Answer |
|---|---|
| The station makes nothing | Press SHOW BROKEN on the Control Desk. It says what is missing |
| "It does not reach a power station" | A cable is missing somewhere between here and the Big Transformer |
| "The next pole is 30 blocks away. A cable reaches 26" | Put a pole in between |
| Everything is dark | Maybe the fuse is out. Click the Control Desk |
| The house has no power | Right-click the House Box. It says why |
| The switch does nothing | Join it with its lamps, see part 5 |

## You had version 1?

- The old Boiler, Chimney, Turbine, Coal Bunker, Water Wheel, Transformer, Small Transformer and Small Power House can't be crafted or placed anymore. The ones in your world stay. You can pick them up and get their materials back.
- A Small Transformer gives no power to houses anymore. Place a **Street Box** beside that pole and bring a cable to the House Box.
- Use DefenderPack 2.0.0 or newer, and DefenderTrain 1.3.1 or newer for the depot.

## Commands

| Command | What it does |
|---|---|
| `/power kit` | A whole power station and power for two houses |
| `/power kit <house\|towers\|cables\|depot>` | Only the parts for that |
| `/power stats` | All power stations, depots and what they make and use |
| `/power houses <on\|off>` | Takes the power for houses out of the world and brings it back. Nothing is lost |
| `/power cables <on\|off>` | The same for street boxes, hooks, junction boxes and depots |
| `/power plant <on\|off>` | The same for the big machines |
| `/power everyone <on\|off>` | Whether every player may use the stations, switches and lamps |

Permission: `defender.power` (OPs have it). Players need no permission to craft and build.

`config.yml` has one setting, `everyone-may-use`. It is the same as `/power everyone`.

## Build it yourself

You need Java 21 or newer and Maven.

```
mvn package
```

The jar is then `target/DefenderPower-3.2.7.jar`.

## Good to know

- Only the owner, their friends and admins pick things up or take fuel out. The friends come from DefenderTrain.
- Lamps here are pictures with real light, not redstone.
- The recipes and all numbers are still being tried out and may change.
- Another plugin can use the power too, see `smp.defender.power.api`.
- The inner names `stalin:` and `stalinradio` are from the first version. Items that players already own depend on them, so they stay.
- If the server used the plugin under its old name, StalinPower, its folder is copied over at the first start.

## About

Made by Defender_XD1 for our own SMP, with a lot of help from AI. Tested on Paper 26.3.

## Licence

[GPL-3.0](LICENSE). It uses the API of PacketEvents (GPL-3.0).
