<h1 align="center">
  <img src="docs/readme/moontide-icon.svg" alt="MoonTide icon" width="52" height="52" align="middle"> MoonTide · 月汐
</h1>
<p align="center">
  <sub>Walk across a sandbar at low tide. Row back at high tide.</sub>
</p>
<hr>
<p align="center">
  MoonTide is a Fabric mod that brings two high tides and two low tides a day to Minecraft’s Overworld. The moon sets the tidal range, and the terrain shapes the shoreline. Swim or row over flooded sand.
</p>
<p align="center">
  <b>Install on both client and server</b> · <b>English and Simplified Chinese</b>
</p>
<p align="center">
  [<a href="#first-run">Install MoonTide · 0.1.1</a>] ·
  [<a href="https://github.com/qianchen321/Moontide/archive/refs/heads/main.zip">Download source ZIP</a>] ·
  [<a href="https://github.com/qianchen321/Moontide/issues/new">Report an issue</a>]
  <br><br>
  [<ins>English</ins>] [<a href="README.zh-CN.md">简体中文</a>]
</p>
<p align="center">
  <a href="gradle.properties"><img src="https://img.shields.io/badge/Minecraft-1.21-529341?style=flat" alt="Minecraft Java Edition 1.21"></a>
  <a href="https://fabricmc.net/use/installer/"><img src="https://img.shields.io/badge/Loader-Fabric-4378b5?style=flat" alt="Fabric Loader"></a>
  <a href="src/main/resources/fabric.mod.json"><img src="https://img.shields.io/badge/Java-21%2B-e47635?style=flat" alt="Java 21 or later"></a>
</p>
<br><br>

**Jump to** &nbsp; [Tide chart](#tides) · [First run](#first-run) · [No tide?](#waters) · [Commands](#commands) · [Coastal builds and removal](#building) · [Build and test](#build-and-test) · [Changelog](CHANGELOG.md)

<br>

<a id="tides"></a>

## How far up the beach does the tide reach?

In automatic mode, **the tide rises most at full and new moons and least at first and last quarter moons.**

On a flat beach at sea level with water on just one side, count inland from the low-tide waterline. The first dry block of sand is block 1.

| Moon phase | How far the water reaches | Peak water level |
| --- | ---: | ---: |
| Full or new moon (spring tide) | 15 blocks | 16 |
| First or last quarter (neap tide) | 7 blocks | 8 |
| All other phases | 11 blocks | 12 |

**Levels tell you how high the water rises. Blocks tell you how far it reaches inland.** The water gets one level shallower with each block it travels up the beach. At level 16, a thin layer of water covers the 15th block. The 16th stays dry.

Each day, low tide comes at ticks **0 and 12,000** and high tide at **6,000 and 18,000**. The moon phase changes at low tide. Rejoining a world preserves the cycle. Sleeping or using `/time` recalculates the target immediately, and the visible water catches up one step at a time.

<a id="first-run"></a>

## Installation and your first tide

**Back up your world before installing or updating.** Rising water can wash away crops, sugar cane, torches and redstone dust. Normal item drop rules apply. Lost blocks stay gone when the water recedes.

1. Set up **Minecraft Java Edition 1.21** with Java 21 and [Fabric Loader](https://fabricmc.net/use/installer/) 0.15.11 or later. Download [Fabric API](https://modrinth.com/mod/fabric-api/versions?g=1.21) for Minecraft 1.21, version `0.100.3+1.21` or later.
2. [Build MoonTide from source](#build-and-test). Put `moontide-0.1.1.jar` and the Fabric API JAR in your instance’s `mods` folder. For multiplayer, install both on the server and on every client. Leave the source ZIP and `-sources.jar` out of `mods`.
3. Find an open beach in the Overworld. New worlds start in automatic mode. No commands are needed.

**Tide Tables:** 1 Heart of the Sea + 1 book (shapeless). Right-click to read.

**Tide pools:** When the tide reaches a hollow, vanilla water flows in. Enclosed shallows can keep source blocks after the tide goes out. Dig through the floor or open a side wall and water flows through the gap. After you take a bucket, nearby water can refill the space under normal Minecraft rules.

**Cliffs:** At a drop of four blocks or more, the tide falls instead of crossing the gap. The waterfall uses vanilla water and can leave a source block where it lands on solid ground. Water spreads up to seven blocks on a flat floor.

**Want to compare two high tides right away?** In a test world with commands enabled, run `/moontide level 8` and wait for the waterline to settle. Then run `/moontide high` and watch the eighth block of sand. Use `/moontide auto` to return to the natural cycle.

<a id="waters"></a>

## Why is the shore still dry?

| What to check | What to look for |
| --- | --- |
| **Target level** | If the Tide Tables show `0/16`, the tide is low or receding. After the target rises, allow time for the water to catch up. |
| **Height and cover** | Tides start on still water open to the sky at the Overworld’s original sea level. Oceans, rivers and lakes qualify in any biome. Mountain lakes, underground or roofed water and waterlogged blocks do not qualify. |
| **Connected area** | New worlds require **more than 100,000 surface blocks** in one body of water. Each column counts once. Water connects across shared edges, so ponds touching only at a corner count separately. |
| **Loaded chunks** | With the area filter on, an operator can check “Largest connected surface in last survey” in `/moontide stats`. Even open ocean needs at least 391 full chunks. Give the survey time after arriving. A short view distance may keep the count below the threshold. |

The survey only counts loaded chunks that MoonTide is tracking. It never forces terrain to load or generate. **Forcing high tide still respects the area filter.** Turning the filter off can bring tides to small ponds and irrigation channels at sea level.

<a id="commands"></a>

## Commands

All `/moontide` commands require **permission level 2**.

| Command | Effect |
| --- | --- |
| `/moontide` or `/moontide status` | Show the mode and target level. |
| `/moontide forecast` | Show the current forecast. |
| `/moontide auto` | Follow the current moon phase and time of day. |
| `/moontide high` | Rise gradually to level 16 and hold, even during a neap tide. |
| `/moontide low` | Drain the tide, its pools and its waterfall sources. Original and player-placed sources stay in place. Use `/moontide level 0` to keep pools as at natural low tide. |
| `/moontide level <0-16>` | Set a fixed target. For example, `/moontide level 8` holds level 8 regardless of the moon phase. |
| `/moontide largeOnly true` | Require more than 100,000 connected surface blocks. |
| `/moontide largeOnly false` | Remove the area threshold. Tides still require open, stationary water at sea level. |
| `/moontide stats` | Show the current wave level, chunks remaining and scheduler time. With the filter on, also show the largest connected surface in the last survey. |

The world saves the tide mode and area filter independently. To restore both defaults, run `/moontide auto` followed by `/moontide largeOnly true`.

<a id="building"></a>

## Building on the coast and removing the mod

- **Protect farms.** Raise your fields or block all paths from the water with a continuous solid wall. When the tide reaches the base of a sugar cane stalk, it washes the base away. Vanilla block updates detach the upper sections.
- **Configure data packs.** Use `#moontide:protected` to protect blocks. Blocks from other mods are exempt by default unless tagged as crops or flowers. Add `#moontide:washable` to include other blocks in washout checks. Protection takes priority. Waterloggable blocks, unbreakable blocks and those with block entities stay protected.
- **Drain the coast before uninstalling.** Chunks save tidal water. With MoonTide still installed, run `/moontide low` and revisit affected shores. Wait for the water to recede in each area, then save the world and remove the mod. A target of `0/16` alone does not confirm that the coast has drained.

Only the rising and falling surface uses `moontide:tidal_water`, a separate fluid in the `#minecraft:water` tag. Pools, channels and waterfalls use vanilla water. Compatibility with third-party renderers and boat mods remains unverified.

<details>
<summary><b>How does the server keep the water in sync?</b></summary>

Visible chunks work toward the same level in each round. As you move, MoonTide checks your route and both sides every 8 blocks, looking 64 to 192 blocks ahead depending on speed. Loaded chunks along your route go first. The tide beside your boat follows the same pace as the rest of the coast. A rising tide can reverse mid-round. On the ebb, higher neighboring columns drain first.

Before a chunk reaches its first viewer, MoonTide tries to bring it to the current round’s level. If the budget runs out, the chunk goes out on time and catches up later. All players share these per-tick block write budgets.

| Stage | Base budget | With spare time |
| --- | ---: | ---: |
| Visible chunks | 192 | 4,096 |
| Before the first chunk send | 768 | 2,048 |

Extra work requires an average server tick below 40 ms and time to spare. Extra writes to visible chunks also require fewer than 256 initial writes that tick. The scheduler uses a soft 2 ms threshold to decide whether to start more work. The microsecond reading in `/moontide stats` covers only the end-of-world-tick scheduler. It excludes initial writes before sending chunks, lighting, network traffic and client rendering.

MoonTide also checks for previously loaded chunks in a 32 × 32 chunk window around each player. It checks two rows at a time from the center out, for up to four players per tick. The window sets no limit on view distance or total survey area. Unloading a chunk releases its surface and path caches. Tidal blocks store only depth. Path distances stay out of the save. MoonTide records its inlets and the sources formed by the tide for cleanup.

</details>

<a id="build-and-test"></a>

## Build and test

Extract the [source ZIP](https://github.com/qianchen321/Moontide/archive/refs/heads/main.zip). From the project root containing `gradlew`, use **JDK 21** and the included Gradle Wrapper.

```sh
./gradlew build
```

The installable JAR is `build/libs/moontide-0.1.1.jar`. On Windows, replace `./gradlew` with `.\gradlew.bat`.

| Command | Purpose |
| --- | --- |
| `./gradlew runClient` | Start a development client to inspect the shoreline and try a boat. |
| `./gradlew runTideTest` | Run [GameTests](src/gametest/java/dev/moontide) in a separate server world. They cover lunar phases, the area threshold, tides across chunk boundaries, crop washout and vanilla boats. |

Set `MOONTIDE_LARGE_TEST=true` before running `runTideTest` to expand the [single-step test](src/gametest/java/dev/moontide/LoadTest.java) from 64 × 64 to 320 × 320 blocks. This test temporarily keeps 400 chunks loaded with the area filter off. It checks water updates and does not measure client frame rates. The mod JAR excludes test code.

When [reporting an issue](https://github.com/qianchen321/Moontide/issues/new), include your game and mod versions, whether you play solo or on a server, and steps to reproduce. Include `/moontide status` and `/moontide stats` if available.

## License

**All rights reserved.** MoonTide’s source code is public, but it is not open source. See [LICENSE](LICENSE) for details.
