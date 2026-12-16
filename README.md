# MinePrism Ulti

A **client-side Fabric mod for Minecraft Java Edition 26.3**. It runs an on-device rule/utility
agent that can fight in PvP by itself: it picks targets and goals, aims, moves, manages its
inventory, uses consumables, splash potions, water and lava buckets, cobwebs, ranged weapons and
(when you allow it) explosives. You control it
from an in-game panel opened with **`[`**.

> **Status: experimental (1.2.0-beta.4).** The jar builds in CI. The pure-Java decision core has 272 passing unit
> tests (including benchmarks and a duel simulator), and 27 real 26.3 client game-test scenarios pass in CI. See
> [docs/test-report.md](docs/test-report.md) for exactly what was and was not verified. Nobody has play-tested it
> against human opponents. The simulator numbers come from a model, not from Minecraft matches.
> Expect rough edges, and **don't use it on servers whose rules forbid automation**.

## Install

1. Install **Fabric Loader ≥ 0.19.3** (tested with 0.19.5) for **Minecraft 26.3**, running on **Java 25**.
2. Put **Fabric API 0.169.4+26.3** (or a newer 26.3 build) in `.minecraft/mods`.
3. Put `mineprism-ulti-<version>.jar` (for example `mineprism-ulti-1.2.0-beta.4.jar`) in `.minecraft/mods`. You can get it from the `mineprism-ulti-jar`
   artifact of a successful *Build* workflow run, from a GitHub release (if one has been published),
   or by building it yourself (see below). Use the plain jar, **not** `-sources.jar`.
4. Check the jar against the `.sha256` file next to it: `sha256sum -c mineprism-ulti-<version>.jar.sha256` (optional).

## Use

- Press **`[`** in game to open the control panel. You can rebind it under *Options → Controls →
  Key Binds → MinePrism Ulti*.
- **Control** tab: Start / Pause / Resume / Stop, target mode (nearest player, lowest-health player,
  crosshair player, named player, nearest living), target name, kit (auto-detect or manual), strategy, and the
  **Test techniques (practice mode)** button.
- **Practice** tab (new, singleplayer only): a test mode that is separate from Start. Pick a drill and press
  *Start practice*:
  - **Fight practice mobs**: summons 1–3 mobs named "MinePrism Dummy" 6 blocks in front of you (zombie, husk,
    skeleton, spider, vindicator, wither skeleton, piglin brute or iron golem; optional iron/diamond/netherite armour;
    moving or standing still). The AI fights **only** these mobs, never other mobs or players.
  - **Fall clutch**: teleports you 25 blocks up so you can watch the water / cobweb / block clutch.
  - **Knockback off an edge**: builds a 3x3 stone platform 30 blocks up, stands you near its edge and gives you a
    vanilla-strength hit, to test the block clutch.

  The drill ends by itself (mobs defeated, landed, fell, died, or the time limit) and prints a report in chat and
  on the tab: outcome, time, health, and every technique the AI used (attacks, crit swings, W-/S-taps, jump resets,
  clutches, ...). It uses server commands, so it **adds** the chosen kit to your inventory and works even when
  cheats are off; the practice mobs and the sky platform are removed afterwards. Isolate one technique by
  switching others off in the Techniques tab first.
- **Combat** tab: thresholds for healing and retreating, totem policy, crits, sprint hits and strafing,
  minimum attack charge, and a cap on attacks per second.
- **Humanlike** tab: aim speed, acceleration, gain and noise, reaction delay, mistake chance, and a seed
  (0 = new random seed every start; any other value makes a run reproducible).
- **Tactics** tab (1.1.0): hotbar layout, inventory sorting, shield pressure (axe → sword), offensive
  cobwebs and lava, water clutch / web escape / extinguishing, picking buckets back up, splash healing,
  combo response, placement reach and the profiler. Every key is listed in
  [docs/configuration.md](docs/configuration.md).
- **Technique** tab (1.2.0): jump reset, S-tap, hit select, half swing, anti-mace, stun-slam.
- **Techniques** tab (1.2.0-beta.2): the technique catalogue with filter, description, conditions, combos and an
  honest status for each entry (implemented and tested / implemented but untested / unavailable / blocked).
  It has switches for the timing and resource openings (whiff punish, pearl follow, shield-disable follow-up,
  totem follow-up, force pearl/gapple/totem and others) and a master switch *Use openings*.
- New in 1.2.0-beta.3: **block clutch** (`useBlockClutch`): when knocked off an edge over the void or a deadly drop
  it builds a 1–4 block catch from hotbar blocks, places a wall when it is still sliding along the floor, and
  sneak-bridges back to land. Also new: the **cobweb fall clutch** (where water evaporates) and the **loyalty-trident
  throw** (`useTridentThrow`).
- New in 1.2.0-beta.4:
  - **Fall saves** (`useFallSaves`): slime or hay bale, ladder, boat, elytra, wind charge and pearl straight down.
    Each one ran in the real client: 0 damage, except the pearl, which costs its usual 5.
  - **Knockback cancel**: a cobweb or water in the path of a hit that would carry you off an edge.
  - **Pearl back onto land** when knocked off over the void (lobs too, once below the platform).
  - **1v2 tactics** (`outnumberedTactics`): focus the enemy that dies first, keep both in front of you, throw
    snowballs at the second while your hit recharges, web the second as it closes in, and escape when critical.
  - **Low health**: water at your feet when the opponent is close (no crits for them in water), and the shield
    stays up while turning to pearl away.
  - **Utility**: bed bombs in the Nether/End, fishing rod, snowballs, double-handing totems, sprint-reset crits and
    crit spam (off by default).
  - Knockback cancel, 1v2, low-health water, shield + pearl and utility are unit-tested only.
- Unreleased (on the branch, not in a jar yet):
  - **Risk gate** (`riskGate`): before closing in, it compares the worst 3 s of damage (crits at the enemies' weapon
    rates after your armour, plus a crystal/TNT blast at your feet) with health + absorption. It goes in, prepares
    (totem to hand, golden apple) or holds off a fight that would kill it, as long as there is a way out.
  - **Death autopsy** (`deathLessons`): the cause of each death (void, lava/fire, explosion, fall, outnumbered, melee)
    is remembered for the session, and the risk gate gets stricter about that cause.
  - Both come from the doctrine in the "IMMORTAL" LLM prompt. They are built deterministically, without an LLM. See
    [docs/research/immortal-prompt-review.md](docs/research/immortal-prompt-review.md).
- **Limits** tab: allow or deny block placing/breaking, webs, water, lava, explosives (off by default),
  pearls, potions and inventory moves; the path-search budget; pause on manual keys / mouse look; auto-respawn;
  stop on death; and the multiplayer confirmation.
- **Diagnostics** tab: live state, goal, target, reason, tick cost, decision/perception/apply latency (p95, decision max), tick interval, FPS, the recent decision log, *Export
  decision log* (written to `logs/mineprism-decisions.txt`) and *Clear log*.
- The top-left HUD shows state, goal and target while the agent is running or paused (toggle: *Status HUD*).

Safety behaviour:
- **Stop** releases every key and restores your keyboard input in the same tick.
- Pressing a movement, jump or attack key pauses the agent (*Pause on manual keys*, on by default).
  The HUD says which key it was. Optionally, sustained mouse look can pause it too (*Also pause on
  mouse look*, off by default; small bumps and the cursor jump after closing a screen are ignored).
  After such a pause the agent **takes over again once you've been idle for 5 seconds** (any key,
  mouse button, hotbar change, open screen or mouse look restarts the countdown, shown on the HUD).
  Change or disable it with *Take over again after idle* on the Limits tab (0 = off). Pressing
  Pause yourself never auto-resumes.
- Opening any screen makes the agent hold still.
- On death it stops (*Stop on death*, on by default). Disconnecting or quitting stops it. A world or
  dimension change pauses it.
- Outside singleplayer it refuses to start until you tick *This server allows automated PvP clients*
  on the Limits tab.

Settings are saved to `config/mineprism-ulti.properties` (reference: [docs/configuration.md](docs/configuration.md)).

What the agent does, in priority order:
1. **Survive**: water clutch on a dangerous fall (skipped where water evaporates, e.g. the Nether), get out of
   lava/fire, totem.
2. **Escape traps**: get out of a cobweb by placing water *next to or above* it (flowing water washes webs away in
   26.3; a bucket can't place water into the web cell itself), verifying that the web is gone, then picking the
   water back up. Otherwise it uses shears, a sword, stepping out or (under threat) a pearl, whichever costs least.
3. **Heal**: back off, then splash (aimed at its own feet with movement compensation), drink or eat.
4. **Defend / counter**: shield, combo response (spacing, strafing, a web between you and the opponent).
5. **Attack**: melee with 26.3 cooldowns, shield pressure (axe hit, verify the shield is disabled, sword
   follow-up), ranged lead, offensive cobwebs and lava (lava is **off by default**). Since 1.2.0-beta.2 it also
   acts on observed openings: a missed swing, a gapple or potion in use, a pearl landing, a shield
   disable or a totem pop. Each one is verified first and re-checked every tick, and never assumed guaranteed.

Every placement is verified: the crosshair must hit the planned face (or fluid source) before it uses the
item, and the result is confirmed from the block state and the item count a few ticks later. It picks up
its own water and lava again when that's safe.

## Build

You need JDK 25 and network access to the Fabric and Mojang Maven repositories.

```sh
./gradlew build                 # compiles, runs the 79 core unit tests and benchmarks, builds build/libs/mineprism-ulti-1.1.0.jar
./gradlew runClientGameTest     # opens a real 26.3 client and runs the end-to-end game test (needs a display or xvfb-run)
scripts/local-core-test.sh      # core-only unit tests without Gradle (needs ecj + junit jars, see the script)
```

## Documentation

| Document | What it covers |
|---|---|
| [docs/VERSIONS.md](docs/VERSIONS.md) | Pinned dependency versions and why each was chosen |
| [docs/architecture.md](docs/architecture.md) | Module layout, tick pipeline, design decisions |
| [docs/research/report.md](docs/research/report.md) | Research report with sources, access dates and uncertainty |
| [docs/research/api-notes-26.3.md](docs/research/api-notes-26.3.md) | 26.3 API names and mechanics read from the game code in CI |
| [docs/research/immortal-prompt-review.md](docs/research/immortal-prompt-review.md) | Fact check of the "MASTER PROMPT v5.0 — THE IMMORTAL" LLM prompt, and how its risk gate / death autopsy were built without an LLM |
| [docs/research/blocks-and-items.md](docs/research/blocks-and-items.md) | Combat-relevant blocks and items and how the mod treats them |
| [docs/configuration.md](docs/configuration.md) | Every setting: key, default, range, effect |
| [docs/coverage-matrix.md](docs/coverage-matrix.md) | Every requirement: implemented / tested / not done |
| [docs/test-report.md](docs/test-report.md) | Exact commands, outcomes and what could not be tested |
| [docs/RELEASING.md](docs/RELEASING.md) | How to publish a release |

## License

MIT, see [LICENSE](LICENSE). The mod depends on Fabric Loader and Fabric API (Apache-2.0) at runtime
and contains no third-party code. Baritone (LGPL-3.0) and Mineflayer (MIT) were studied for
reference only; no code was copied from either.
