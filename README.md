# DuckeSlayer: Sven T5 Solver

Slayer tools for Hypixel SkyBlock, for Minecraft 26.2 on Fabric. DuckeSlayer is the slayer part of DuckeAddons as a small mod of its own.

## What it does

- **Tier V Sven solver.** In a Tier V Sven Packmaster fight, highlights the Alpha Chief the boss is hiding in, and the boss itself while it can be hit. Glow, box, or both.
- **Slayer timer.** A panel that times every boss kill and shows your best and last time for that boss and tier. Times are saved on your own computer. `/killtimes` lists your recent and fastest kills.
- **Line to your boss.** A line from your crosshair to your own slayer boss, seen through walls. It only ever leads to a boss whose name tag says you spawned it; in a Tier V Sven fight it leads to the wolf the solver marks. `/ds line` switches it.
- **Slayer profit tracker.** Counts the drops you pick up during slayer quests, prices them, subtracts quest costs, and shows profit and profit per hour. It is a tab of the timer panel, or its own panel next to it with the split button.
- **1.8.9 Sneak.** Optional 1.8.9-style sneak camera. Off by default.
- **Hide Status Effects.** Hides the potion effect list in the inventory and the effect icons on screen. On by default.

## Using it

- `/ds` or `/duckeslayer` opens the settings. There is also a DuckeSlayer button in the Escape menu.
- Open any inventory to drag the timer panel by its top bar, switch between the Timer and Profit tabs, or split them.

## Good to know

- **No leaderboard, no account.** Nothing about you or your kills is sent anywhere.
- **Network use.** To price drops, the mod downloads two public price lists: the Bazaar from Hypixel's public API (`api.hypixel.net`) and lowest BIN prices from `api.eliteskyblock.com`. It uploads nothing.
- **Files.** Settings and data are kept in `config/duckeaddons.txt`, `config/pv_config.json` and the `config/duckeaddons/` folder: the same files DuckeAddons uses, so times and settings carry over between the two.
- **With DuckeAddons installed**, DuckeSlayer switches itself off: the full mod already has all of this.
- **Server rules.** The Sven solver shows something the game does not show you. Using it on Hypixel is at your own risk; check the server's rules on mods.

## Requirements

- Minecraft 26.2
- Fabric Loader 0.19.0 or newer
- Fabric API
- Java 25

## Building

There is no Gradle wrapper in this repository. With Gradle 9.5 or newer and a JDK 25 installed:

```
gradle build
```

The jar is written to `build/libs/`. `gradle test` runs the unit tests.

## Credits and licence

DuckeSlayer is MIT licensed; see [LICENSE](LICENSE).

- Item names are derived from [NotEnoughUpdates-REPO](https://github.com/NotEnoughUpdates/NotEnoughUpdates-REPO) (MIT).
- The list of slayer drops is from [SkyHanni-REPO](https://github.com/hannibal002/SkyHanni-REPO) (MIT). The profit tracker is written to look and behave like the one in SkyHanni.

Parts of this mod's code were written with AI assistance (Claude).
