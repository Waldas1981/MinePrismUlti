# Coverage matrix

Legend:
- **G** = verified in the real 26.3 client game test.
- **U** = covered by core unit tests.
- **C** = compiles against 26.3 (Minecraft-facing code), no runtime check.
- **I** = implemented, not tested.
- **P** = partial.
- **—** = not implemented.

Evidence: [test-report.md](test-report.md).

## Research and project

| Requirement | Status | Where |
|---|---|---|
| Verify 26.3 mechanics and toolchain versions | done | `docs/research/api-notes-26.3.md`, `docs/VERSIONS.md` |
| Research report with URLs, access dates, uncertainty | done | `docs/research/report.md` |
| Baritone / Mineflayer assessment | done (studied, not used) | api-notes "Projects studied", report §3 |
| Full Fabric Gradle project, wrapper, pinned deps | done (G) | `build.gradle`, `gradle.properties`, `gradlew` |
| Entrypoint, `fabric.mod.json`, lang, icon | done (G) | `MinePrismClient`, `src/main/resources` |
| Config persistence (incl. the 13 tactics/profiler keys of 1.1.0) | U (round-trip, clamping, old files) + C | `AgentConfig`, `ConfigStore`, [configuration.md](configuration.md) |
| Architecture docs | done | `docs/architecture.md` |
| CI build + jar artifact (not sources) | done (ran green) | `.github/workflows/build.yml` |
| Tag-triggered release with checksum | done (ran for v1.0.0–v1.0.2) | `.github/workflows/release.yml`, `docs/RELEASING.md` |

## Controls and lifecycle

| Requirement | Status | Notes |
|---|---|---|
| Key `[` opens the panel, visible in Controls | **G** | scenarios 1–2 |
| Rebinding the panel key is honoured (`consumeClick` on the mapping, no hard-coded key) | **G** scenario 2a (press injected at `KeyMapping.click`; physical keyboard path not covered) | `MinePrismClient` |
| Start / Pause / Resume / Stop | **G** (pause via manual input, resume via controller) + U | scenarios 3–5b |
| Stop releases inputs immediately | **G** + U | scenario 4 |
| Target modes (nearest, lowest HP, crosshair, named, nearest living) | NEAREST_LIVING **G**; others I | `TargetSelector` |
| Kit auto-detect + manual | U (detection) + I | `KitDetector` |
| Strategy, humanlike settings, tactics, limits, diagnostics, status HUD, profiler | C (UI); settings used by the core (U) | `ControlScreen` (6 tabs), `StatusHud` |
| Menus open → hold still | **G** + U | scenario 5 |
| Death → stop | **G** + U | scenario 6 |
| Respawn handling | manual respawn after death **G**; auto-respawn option I | |
| Disconnect / leave world | **G** (world closed under a RUNNING agent: STOPPED, inputs released) | scenario 7 |
| World/dimension change → pause, rescan | I | `AgentController.onLevelChange` (detected by level identity each tick) |
| Auto take-over after 5 s idle (v1.0.2) | U (config) + game test 5b (see test report) | `AgentController.playerActive` |
| Manual input → pause | **G** (forward key; mouse look off by default ignores view changes; with it on, jitter ignored and sustained turning pauses) | scenarios 5b, 5c |
| Multiplayer permission gate | I | |
| Exception → stop + release | I | |

## Perception and world model

| Requirement | Status |
|---|---|
| Tick-aware snapshot (self, entities, world) | **G** (drove the husk fight) |
| Velocities, LOS, reach, cooldown, health/absorption/food/armour/effects/equipment/inventory/dimension | G for the fields the fight used; C otherwise |
| Terrain, fluids, hazards | U (path costs) + C |
| Uncertain opponent estimates | U (`TargetTracker` uncertainty); labelled "estimate" |
| Runtime block registry scan + conservative fallback | U (fallback) + C (scan) |

## Decision making

| Requirement | Status |
|---|---|
| Goals: engage/chase/disengage/heal/reposition/escape/defend/counter/restock/recover | U (planner and several goals); ENGAGE **G** |
| Utility scoring, hysteresis, timeouts | U |
| Budgeted pathfinding with partial paths and replanning | U |
| Humanlike aim (bounded, delayed, noisy, seeded) | U; G (aimed well enough to hit) |
| Structured decision logs + export | U (log) + C (export) |
| No remote LLM | done (fully local) |

## Inventory

| Requirement | Status |
|---|---|
| Classification by id / components / enchantments / durability / potions (not names) | U |
| Slot selection, offhand totem/shield, armour upgrades | U (planner); in-game clicks **not tested** |
| Valid container clicks with confirmation + desync back-off | U (executor); C (`handleContainerInput`) |
| Eating / drinking | U (heal decision) + I |
| Adapting when out of resources | U (heal with nothing usable; partial) |

## Combat

| Requirement | Status |
|---|---|
| 26.3 cooldown, crits, sprint knockback, sweep, shields, axe disable, mace | U (formulas); melee hit **G** |
| Spacing, strafing, w-tap, hitbox aim | I (in Agent); hitbox aim G |
| Hit-select, half-swing (kill / leaving reach), jump-reset, S-tap/W-tap choice, outspacing from both readinesses, swap cost, stun-slam (1.2.0 work) | U (`MeleeTechniqueTest`); not yet in a real client |
| Anti-mace: predict a smash from a falling mace holder, then dodge or shield (1.2.0 work) | U + **G** (scenario 14: 3.13 blocks clear, 20/20 HP) |
| Opponent habit estimates with 95 % intervals (shield, jump-reset, approach, pearls, hit timing) | U; shown in Diagnostics (C) |
| Terrain-aware movement: melee spacing and direct chase never step into a hazard (e.g. own lava) | U (a regression test fails without each of the two fixes) |
| Bow/crossbow/trident lead | U (ballistics) + I |
| Crystal PvP with self-damage check | U (explosion gate) + I; **off by default** |
| Respawn anchors / beds dimension rules | U/I (anchors used; beds only modelled) |
| Pearls (escape) | I |
| TNT tactics, elytra combat | — |
| Restocking from chests/ender chests | — (RESTOCK = rearranging your own inventory only) |

## Priorities (1.1.0)

| Requirement | Status |
|---|---|
| Survive → escape traps → heal → defend → attack; reflex layer before goals | U (planner order, reflex order) |
| Survival reflexes without an opponent (falls, webs) | U; real client: scenarios 8, 9 |
| Anti-flapping (hysteresis, min commitment, timeouts) | U |

## Placement engine and fluids (1.1.0)

| Requirement | Status |
|---|---|
| Target/face/hit vector/reach/collision/replaceability/line of sight; eye inside a block | U (`PlacementTest`) |
| Use only when the real crosshair ray hits the planned face / fluid source (client re-check) | U (core gate) + C (`ActionApplier`) |
| Buckets go through `useItem` after a passing `useItemOn` (vanilla behaviour) | C + **G** (scenarios 9 and 11) |
| Short-lived record of placed sources, verified by block state **and** item count | U |
| Pick up own water/lava; recovered only when the bucket is full and the source is gone | U; real client: **G** water scenario 9, lava scenario 11 |
| Water clutch within real bucket reach, once per fall | U; **G** scenario 9 |
| Water escape from cobwebs (corrected in 1.2.0) | Water is placed **next to or above** the web, and the flow washes it away (`WASHED_AWAY_BY_FLUIDS`). A bucket cannot place water into the web cell itself. Verified by the web disappearing, then the water is picked up again: U + **G** scenario 8 (CI run 49416459106: washed after 13 ticks). 1.1.0 wrongly said this was impossible |
| Cobweb fallbacks ranked by estimated ticks (shears, sword with durability cost, step out, pearl only under threat), reason logged | U + **G** scenario 8b (shears, 16 ticks, all options in the log line) |
| Humanlike reaction before the first escape action (sampled `reactionTicksMin..Max`) | U (`actionMetricsMeasureFailureRateAndReactionLatency`); **G** profile line: web reaction 8 ticks |
| Detect opponent water/lava (fresh, foreign, not a pool) and drain it with an empty bucket; verified by source gone **and** filled bucket | U (`fluidWatchFlagsOnlyFreshForeignSources`); **G** scenario 13 |
| Use the stolen water to escape a web when there is no water bucket | U (`stolenWaterWashesTheWebStuckWithOnlyAnEmptyBucket`); **G** scenario 13 (26 ticks from the water appearing to the web being gone) |
| Extinguish fire with water | U (planning) + I |
| No water use where it evaporates (26.3 `WATER_EVAPORATES` attribute + dimension fallback) | U; **G** scenario 12 (Nether clutch skipped, bucket kept) |
| Offensive lava: 2.8–5.5 m, outside its own flow reach (3 / 7 blocks), never on own path, retrieved after `lavaRetrieveTicks` | U; **G** scenario 11 |
| Offensive cobwebs at the predicted step, chaining limits, never on own route | U; not run in the real client (needs a moving opponent) |
| Water–lava interactions | P: no water placed next to lava for extinguishing; obsidian/cobblestone generation not used deliberately |

## Potions, healing, shields, combos (1.1.0)

| Requirement | Status |
|---|---|
| Splash healing aimed at own feet with movement compensation (constants confirmed from 26.3 code: power 0.5, −20° offset, gravity 0.05) | U (lands within 1 block, still and retreating); **G** scenario 10 (8.0 → 16.8 HP) |
| Drink/eat until finished, verify the effect, no needless refresh, pre-fight buffs | U + I |
| Create space before healing | U/I (moves away from the opponent while healing) |
| Shield pressure: detect blocking, random delay, axe hit, verify disable, sword follow-up, bait guard, 5 s cooldown | U (`ShieldBreaker`); **not run in the real client**: no shield-using opponent exists in a singleplayer test |
| Combo detection (3 hurts in 60 ticks without landing a hit) and response (spacing, combo-break web) | U |
| Smooth aim with angular speed and acceleration limits | U |

## Timing/resource openings, smooth aim, Techniques tab (1.2.0-beta.2, pre-release)

**S** = exercised in DuelSim, a test-only model, not Minecraft.

| Requirement | Status |
|---|---|
| Client capture of swings, totem pops, shield disable/block sounds, item breaks, pearl throw/landing, potions, wind charges (packet hooks) | C + **G** scenario 17 (swing, totem, pearl thrown, pearl landed) |
| Fight memory: observed facts vs estimates with confidence and expiry | U + **G** (summary line in scenario 17) |
| #56 whiff punish | U + S (SPAMMER 118–124 episodes). Known false positives from item-use swings |
| #57 land timing, #62 cooldown read, #61 strafe intercept (now also steers CHASE) | U + S |
| #58 gapple punish, #65 potion punish (drinking and splash) | U + S (HEALER, POTTER) |
| #59 pearl follow (prediction without block collisions; landing from the teleport sound) | U + S (PEARLER: 10–13 of 43–47 re-engaged within 3 s) |
| #60 block timing / shield bait | U + S (BLOCKER, SHIELDER) |
| #63 shield-disable follow-up; axe swings at a raised shield regardless of charge (probe 16) | U + S (BLOCKER: 0 disables before the fix, 16 episodes after). **Not run in the real client** |
| #64 totem follow-up, #69 force totem | U + S (TOTEMER). Totem capture is **G** |
| #66 force pearl, #68 force gapple | U + S |
| #67 force crystal | — (no observable trigger found) |
| #70 "Force their WC" | — (unresolved: the user chose not to define it) |
| Techniques tab: catalogue list, filter, details, honest status, per-technique switches, persisted | U (`TechniqueCatalogTest`, `TechniqueSwitchesTest`) + **G** scenario 16 |
| Frame-rate-independent smooth aim, no single-frame snaps, mouse-look takeover | U (`AimBench`, 30–240 fps) + **G** scenario 5c |

## Inventory (1.1.0 additions)

| Requirement | Status |
|---|---|
| Configurable hotbar layout, reserved slots, optional sorting only when no opponent within 12 blocks | U |
| Shears preferred for cobwebs (role `SHEARS`) | U + **G** scenario 8 |

## Testing

| Requirement | Status |
|---|---|
| Unit tests: scoring, cooldown, inventory classification, replanning, aim, damage, cancellation, placement, tactics, config, catalogue, metrics, rollback | **92 passing** (local shim + real JUnit in CI run 49416459106) |
| Reaction latency and failed-action rate (`ActionMetrics`), shown in the Diagnostics profile line | U + **G** (values in the gametest profile line) |
| Opt-in local match log (JSONL, background thread, rotation) + offline report script | U (record format); the file writer is C only. Nothing adjusts settings automatically from the log |
| Keep the previous config, roll back (undoable), reset to defaults | U (`ConfigHistory`); the button is C only |
| Benchmarks (decision latency, inventory planning) | U (`BenchmarkTest`, numbers in the test report) |
| Reproducible seeds | U |
| Integration scenarios | 18 in a real 26.3 client, all passing in CI run 49416459106 (see test report 3e) |
| Break attempts | Partial: decoy names, desync, invalid config, unloaded chunks, budget exhaustion, invulnerability frames, screen/death (unit level) |
