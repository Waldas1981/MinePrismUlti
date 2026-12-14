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
| Config persistence | U (round-trip) + C | `AgentConfig`, `ConfigStore` |
| Architecture docs | done | `docs/architecture.md` |
| CI build + jar artifact (not sources) | done (ran green) | `.github/workflows/build.yml` |
| Tag-triggered release with checksum | written, **never run** | `.github/workflows/release.yml`, `docs/RELEASING.md` |

## Controls and lifecycle

| Requirement | Status | Notes |
|---|---|---|
| Key `[` opens the panel, visible in Controls | **G** | scenarios 1–2 |
| Start / Pause / Resume / Stop | **G** (pause via manual input, resume via controller) + U | scenarios 3–5b |
| Stop releases inputs immediately | **G** + U | scenario 4 |
| Target modes (nearest, lowest HP, crosshair, named, nearest living) | NEAREST_LIVING **G**; others I | `TargetSelector` |
| Kit auto-detect + manual | U (detection) + I | `KitDetector` |
| Strategy, humanlike settings, limits, diagnostics, status HUD | C (UI); settings used by the core (U) | `ControlScreen` (5 tabs), `StatusHud` |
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
| Terrain-aware movement (safe steps, hazards) | U + I |
| Bow/crossbow/trident lead | U (ballistics) + I |
| Crystal PvP with self-damage check | U (explosion gate) + I; **off by default** |
| Respawn anchors / beds dimension rules | U/I (anchors used; beds only modelled) |
| Potions (heal, splash) | I |
| Pearls (escape) | I |
| Water clutch, cobweb cutting, leave lava/fire | I |
| Lava placement as a weapon | — (lava only gated, no offensive use) |
| Offensive cobweb placement, TNT tactics, elytra combat | — |
| Restocking from chests/ender chests | — (RESTOCK = rearranging your own inventory only) |

## Testing

| Requirement | Status |
|---|---|
| Unit tests: scoring, cooldown, inventory classification, replanning, aim, damage, cancellation | **54 passing** (local + CI) |
| Reproducible seeds | U |
| Integration scenarios | 9 in a real client (see test report for the latest run) |
| Break attempts | Partial: decoy names, desync, invalid config, unloaded chunks, budget exhaustion, invulnerability frames, screen/death (unit level) |
