# Test report

Date: 2026-12-14. Everything below was actually run; nothing is extrapolated. Where something
was **not** tested, this report says so.

## Environments

| Where | What could run | Why |
|---|---|---|
| Development sandbox (2 CPUs, 3 GB, no access to Maven Central, Fabric Maven or Mojang) | Core unit tests only, compiled with ECJ 3.45 on a Java 25 runtime (`jdk4py 25.0.5.1`) | Loom cannot download Minecraft or Fabric there, so no Gradle build and no game |
| GitHub Actions, `ubuntu-24.04`, Temurin 25, workflow `.github/workflows/build.yml` | Full `./gradlew build` (compile + JUnit + remap + jar) and a real Minecraft 26.3 client game test under Xvfb (Mesa Vulkan, llvmpipe) | Authoritative environment |

## 1. Unit tests: pure-Java core (54 tests in 1.0.0; 79 in 1.1.0, see 3d)

**Commands**
```sh
./gradlew build                  # CI
scripts/local-core-test.sh       # sandbox (after sourcing a toolchain env providing java, ecj.jar, junit.jar, hamcrest.jar)
```

**Outcomes**
- Sandbox: `JUnit version 4.13.2 … Time: 0.268  OK (54 tests)`, exit code 0.
- CI, *Build* runs 49351295963 (`29ce6a7`) and 49352941278 (`bc18227`), `build-report` check run:
  `JUnit: tests=54 failures=0 errors=0 skipped=0`.

| Class | Tests | What it checks (break attempts in *italics*) |
|---|---|---|
| `AgentTest` | 8 | Neutral intent while stopped or paused (cancellation); attacks a charged target in reach only when aimed; *no swing into invulnerability frames or while uncharged*; *foreign screen and death produce no input*; chases a distant target along a path; moves the totem to the offhand first and *freezes movement during the click*; same seed gives identical intents; heals when low and out of reach |
| `AimControllerTest` | 6 | Converges without snapping; same seed replays exactly; different seeds vary; reaction delay holds still; pitch clamped; tracks a moving target |
| `BallisticsTest` | 5 | Bow power curve; vanilla tick order; solved pitch hits static targets; lead hits a moving target; *out of range returns NaN* |
| `CombatFormulaTest` | 8 | Cooldown delay and strength; damage vs. charge and crit; crit/sweep conditions; mace piecewise bonus; armour/protection and invulnerability; shield blocks only in front; knockback shape; explosion damage and the *self-damage safety gate* |
| `InventoryTest` | 8 | *Classification ignores display names (renamed decoys)*; melee ranking penalises nearly broken weapons; totem to offhand; select or fetch a weapon; equip better armour; menu-slot mapping; *executor confirms, then backs off on desync*; kit detection |
| `MiscCoreTest` | 4 | Steering round-trips 8 directions; curated block knowledge plus *unknown-block fallback*; tracker prediction and uncertainty; *config round-trip and rejection of invalid values* |
| `PathfinderTest` | 10 | Straight line; around a wall; step up 1 but not 2; *avoids forbidden hazard*; *no corner cutting*; *budget exhaustion returns a partial path*; *unloaded chunks never planned*; replan after a world change; flee goal; drop with fall penalty |
| `PlannerTest` | 5 | Basic goal choices; emergency pre-empts commitment; *hysteresis prevents flip-flop at the reach boundary*; *timeout suppresses a goal without progress*; same seed gives the same decisions |

Reproducibility: every random choice goes through `SeededRandom`. Tests use fixed seeds (for
example `12345`) and assert identical replays.

## 2. Compile of the Minecraft-facing layer

**Command:** `./gradlew build` in CI.

**Outcome:** run 49348552761 (commit `c8ad9d1`) was the first in which every `client/` class and the
game test compiled against Minecraft 26.3 + Fabric API 0.169.4+26.3. The only diagnostics are 6
deprecation warnings (`Block#builtInRegistryHolder`, `Holder#is(Holder)`). Every later run is
also green.

**Jar:** `build/libs/mineprism-ulti-1.0.0.jar`, 220,358 bytes,
sha256 `122ab0d3e7192c921c20dcda23eb4cf42f4305ecdc0cb2b4deb0ee02bd92106b`. The build is reproducible:
every CI run since `c8ad9d1` produced the same hash, including the *Jar export* run 49354951265 that
delivered the copy in `jar/`. The `mineprism-ulti-jar` artifact (a zip of the jar plus its
`.sha256`, 202,305 bytes) expires 2027-03-14.

## 3. Integration: client game test in a real 26.3 client

**Command (CI):**
```sh
mkdir -p run && echo "eula=true" > run/eula.txt && echo 'preferredGraphicsBackend:"vulkan"' > run/options.txt
xvfb-run -a -s "-screen 0 1280x720x24" ./gradlew runClientGameTest --stacktrace
grep -q MINEPRISM_GAMETEST_PASSED gametest.log
```

**History (all honest outcomes):**

| Run | Commit | Result | Finding |
|---|---|---|---|
| 49348552761 | `c8ad9d1` | job green, but **invalid** | Used `runProductionClientGameTest`. The gametest mod was not loaded, so no test ran and the client simply exited. A pass marker was added so this can't happen silently again. |
| 49350392195 | `ee2701b` | **failed** at scenario 3 | Scenarios 1–2 passed. Scenario 3 asserted input installation synchronously after `start()`, but the controller installs it on the next tick. This was a test bug, not a mod bug. |
| 49351295963 | `29ce6a7` | **passed**, marker present | All 7 scenarios passed |
| 49352941278 | `bc18227` | **passed**, marker present | 8 scenarios: added 5b (manual input pauses) and made 7 leave the world while the agent is RUNNING |
| 49359288623 | `f076681` (v1.0.1) | **passed**, marker present | 9 scenarios: added 5c (mouse look). Log: `5c reason shown: manual input detected (mouse look)`. Jar sha256 `a60a97819fe7735042ecb6b595d5181c13811bbc9c6cfe079a0b96cae3cfdeda` |
| 49362198993 | `c454b67` (v1.0.2) | **passed**, marker present | 10 scenarios: added 5a (attack button already held at resume is ignored, a fresh click pauses, idle takes over again) and 5b now checks the automatic take-over (no take-over while a key is held, none before the idle delay, take-over after it). 55 JUnit tests. Jar sha256 `55b7d8707cd7ccd9054f07a37b87107f718ae17e1590b78e489fdb4025290ceb` |
| 49390535737 | `148736e` (v1.1.0) | **passed**, marker present | 16 scenarios: added 2a (rebinding), the profile step, and 8–12 (cobweb, fall clutch and pickup, splash heal, offensive lava, Nether). 79 JUnit tests. Jar sha256 `4346e150db482f5ad8ccdd8e8fb58391a488e4d68557d974f40feffa1ec8b7b6`. Details in 3d. |

Log excerpt from run 49352941278:
```
Loading Minecraft 26.3 with Fabric Loader 0.19.5
  - mineprism 1.0.0 / - mineprism-gametest
Using graphics backend Vulkan, using drivers: 1.4.318 llvmpipe Mesa 25.2.8
[MinePrism gametest] 1 key mapping: begin
[MinePrism gametest] 2 panel opens: begin
[MinePrism gametest] 3 engage husk: begin
[MinePrism gametest] 3 husk health now 13.1119995, attacks issued 1
[MinePrism gametest] 4 stop releases inputs: begin
[MinePrism gametest] 5 screen pause: begin
[MinePrism gametest] 5b manual input pauses: begin
[MinePrism gametest] 6 death stops agent: begin
[MinePrism gametest] 7 left world: begin
[MinePrism gametest] MINEPRISM_GAMETEST_PASSED all 8 scenarios
BUILD SUCCESSFUL in 1m 21s
```

| # | Scenario | Verified |
|---|---|---|
| 1 | Key mapping registered, default `[`, listed in `options.keyMappings` (the Controls screen) | yes |
| 2 | Pressing `[` in a world opens `ControlScreen` | yes (screenshot `0000_mineprism_control_panel.png`) |
| 3 | Agent starts in singleplayer (target mode NEAREST_LIVING, seed 12345), installs its input, and lands a real melee hit with a diamond sword on a NoAI husk 4 blocks away (20 → 13.11 HP after 1 attack) | yes (screenshot `0001_mineprism_engaging.png`) |
| 4 | `stop()` gives STOPPED, keyboard input restored, use key not held | yes |
| 5 | Opening the inventory: agent stays RUNNING but its label says it's waiting for the screen | yes |
| 5c | (v1.0.1) View turned 15°/tick with mouse-look detection off: stays RUNNING. With it on: 1°/tick jitter stays RUNNING, 12°/tick pauses with reason "mouse look" | yes (run 49359288623) |
| 5b | Holding the forward key: agent goes PAUSED and gives input back; after release and `resume()` it is RUNNING again | yes |
| 6 | `/kill`: agent STOPPED, input released; respawn works | yes |
| 7 | Agent restarted after respawn, then the world is closed while it is RUNNING: agent STOPPED, use key not held | yes |

Screenshots are in the `gametest-screenshots` artifact of runs 49351295963 and 49352941278. I could not download
the artifacts into the sandbox (the blob host is blocked), so **I have not looked at the
screenshots myself**. The run report confirms only that they exist.

## 3b. v1.0.1: false "manual input detected" pauses

**User report (2026-12-14):** on a real client (OneClient 2.15.0, Minecraft 26.3) the agent kept
pausing with "paused: manual input detected". The 1.0.0 detector paused on any view change of more
than 1.5° per tick that the agent didn't make. A real mouse (small bumps, the cursor jump when the
mouse is re-grabbed after closing a screen) or a server rotation correction triggers that. The CI
game test never moves a real mouse, so it missed this.

**Fix:**
- Mouse-look detection is a separate option, off by default.
- When it's on, there is a 20-tick grace period after start, resume, closing a screen or respawn,
  and a decaying sum of un-commanded rotation must exceed 20°.
- The pause reason names the input, e.g. "manual input detected (forward key)".
- Game-test scenario 5c covers it and passed in run 49359288623. Not yet confirmed on your real client.

## 3c. v1.0.2: "manual input detected (attack button)" without clicking

**User report:** after pressing Start the agent paused with "attack button" although the user wasn't
clicking. The click on the panel's Start/Resume button closes the screen while the mouse button is
still down, and the game then sees the attack key as held.

**Fix:** keys already down at start, resume or screen close are ignored until they are released. The
new automatic take-over (resume after `autoResumeSeconds`, default 5, of no input) uses the same
rule. Game-test scenarios 5a and 5b passed in run 49362198993. Not yet confirmed on your client.

## 3d. v1.1.0: inventory, fluids and combat

### Unit tests and benchmarks (79 tests)

CI *Build* run 49390535737 (`148736e`): `JUnit: tests=79 failures=0 errors=0 skipped=0`. Sandbox
(`scripts/local-core-test.sh`): `OK (79 tests, 0 failures)`.

New in 1.1.0: `PlacementTest` (12), `TacticsTest` (9), `BenchmarkTest` (2) and 1 config test in `MiscCoreTest`.
The regression tests for the lava-safety and Nether fixes were checked by reverting each fix and watching the test fail.

| Test | What it checks (break attempts in *italics*) |
|---|---|
| `raycastHitsFloorTopFaceAndSkipsFluids`, `plansTopFacePlacementWithinReachAndRejectsHiddenFaces` | Voxel ray (vanilla face rules, *start inside a block*), reach, *hidden faces*, collision with the player box |
| `clicksOnlyWellInsideThePlannedFace` | *A click 0.07 blocks from the face edge is refused* (regression from the real client, see below) |
| `fluidTargetsRespectSourcesAndReplaceability`, `pickupAimNeedsAnUnobstructedSource` | Only replaceable cells; pickup only of a source the bucket's own ray reaches |
| `placedSourcesVerifyPlacementFailureAndRecovery` | Confirmed only with block present **and** item spent; *unobserved placement → FAILED*; recovery only with source gone **and** bucket gained |
| `webEscapePutsWaterAboveTheWebAndNeverInTheNether`, `closedLoopWebEscapeWithWaterAndRecovery`, `vanillaWebIsCutNotWateredAndShearsArePreferred` | Water escape only where the live block state lets fluids replace cobwebs (a hypothetical rule set); *vanilla cobwebs are cut* (shears before sword) |
| `lavaOffenceKeepsDistanceAndAvoidsOwnPath`, `lavaIsTakenBackAfterItsTimeToLive` | *Flow could reach our cell (3 / 7 blocks)*, *own path*, Nether rule; lava picked up again |
| `meleeNeverStepsIntoLavaNextToTheOpponent` | *Spacing and chase never walk into lava* |
| `webOffenceTargetsPredictedFeetNotOwnCells` | Predicted feet; *never own cells, step or path* |
| `waterClutchInTheOverworldButNotWhereWaterEvaporates` | Clutch in the Overworld, *none in the Nether* |
| `splashAimLandsAtOwnFeetWhenStillAndWhileRetreating`, `splashHealIsThrownAndItsEffectVerified` | Splash simulation lands within 1 block (still and retreating); throw → health gain verified |
| `shieldBreakerVerifiesTheDisableBeforeTheSwordFollowUp`, `shieldBreakerReportsFailureAndIgnoresBaitedShields` | Axe → observed lowering → sword; *failure reported*, *flicked shields ignored* |
| `comboIsDetectedAfterThreeUnansweredHits`, `hotbarLayoutParsesAndSortsOnlyWhenAllowed`, `latencyProfilerPercentiles`, `newTacticsConfigRoundTripsAndClamps` | Combo detection; layout parsing, *no sorting near an opponent*; percentile maths; *out-of-range config values clamped* |

**Benchmarks** (`BenchmarkTest`, CI runner, run 49390535737):

| Operation | p50 | p95 | p99 | max | n |
|---|---|---|---|---|---|
| `Agent.tick`, scripted fight (pathing, aim, tactics, verification) | 0.010 ms | 0.023 ms | 0.042 ms | 5.185 ms | 20,000 |
| `InventoryPlanner.next`, full 41-slot inventory | 0.002 ms | 0.004 ms | 0.008 ms | 0.061 ms | 5,000 |

Mean `Agent.tick` was 0.013 ms, and 1 of 20,000 ticks took more than 2 ms. The rare maxima also show up in
the sandbox (up to ~10 ms) and are most likely GC or JIT pauses. This is not proven. These figures are for the pure-Java core on synthetic
worlds. They don't include reading the Minecraft world.

### Real client (CI, Minecraft 26.3, software Vulkan under Xvfb)

Run 49390535737 (`148736e`), attempt 3 (attempts 1–2 failed while downloading dependencies with HTTP 429 from
Maven Central, before any test ran): **`MINEPRISM_GAMETEST_PASSED all 16 scenarios`**.

| # | Scenario (1.1.0 additions) | Result from the log |
|---|---|---|
| 2a | Rebind the panel key to `O` the way vanilla's Controls screen does (`setKey` + `resetMapping`) | Bound to `key.keyboard.o`. A `[` press no longer opens the panel, an `O` press does. The presses are injected at `KeyMapping.click`, the call the keyboard handler makes. Synthetic keyboard events from the test harness did not reach the mapping in CI (cause not found), so the physical keyboard path is **not** covered. |
| 3 | Profile after the first hit (includes warm-up) | perceive p95 4.0 ms, decide p95 6.0 ms, apply p95 2.8 ms, 44 FPS |
| 8 | In a cobweb with a water bucket **and** shears | Cut with shears after 11 ticks. The water bucket was kept, because water can't clear webs in vanilla 26.3. |
| 9 | 16-block fall with a water bucket | Water placed and verified, landed after 25 ticks at **20.0 HP**, source picked up again and verified |
| 10 | 8 HP, splash potion of Healing II, no opponent | Thrown at its own feet: **8.0 → 16.8 HP** within 10 ticks |
| 11 | Lava allowed, stationary husk 4 blocks away | Lava at its feet verified after 10 ticks, picked up again after 33 ticks. The agent stayed at 20.0 HP and was never on fire. |
| 12 | 8-block fall in the Nether with a water bucket | No clutch (water evaporates there). Bucket kept, decision log explains it, fall damage taken (15.0 HP). |
| — | Profile over the whole run | perceive p95 0.16 ms, decide p95 0.88 ms (max 6.0), apply p95 0.72 ms, tick interval p50 50.1 / p95 61.5 ms, 50 FPS |

A second full run on the docs commit `1f143cc` (same jar, sha256 `4346e150…`) also passed all 16 scenarios. Its
whole-run profile was perceive p95 0.19 ms, decide p95 0.65 ms but **max 34.8 ms**, apply p95 0.22 ms, tick
interval p50 49.7 / p95 64.6 ms and **30 FPS**. The maximum is a single slow decision. Its cause wasn't
identified: candidates are JIT, GC, or a first-time block-registry lookup on a shared runner. So the in-client
maximum varies a lot between runs (6 ms vs 35 ms), while p95 stays under 1 ms. The core benchmark in that run
had a max of 0.263 ms with no tick over 2 ms.

FPS and tick interval come from llvmpipe (software rendering on a GitHub-hosted runner). They show that the agent
doesn't stall the game there. They don't predict FPS on a real GPU.

**Bugs these scenarios found and fixed** (before → after):
- *Lava never placed in the real client (scenario 11).* The core approved the click when the crosshair ray hit
  the planned face 0.07 blocks from its edge. The client re-checked with the game's own ray and landed on the
  neighbouring block, so it correctly refused, and the agent then waited out a 5-second cooldown. Clicks now
  have to be at least 0.12 blocks inside the face. An unobserved lava or cobweb placement can be retried after
  1 second, and the client records why it skipped a use. Unit test `clicksOnlyWellInsideThePlannedFace`.
- Test-only bugs: wrong key-type constant (`KEYSYM` no longer exists in 26.3), `/damage @a` (vanilla takes one
  target), waiting for a fall before the client had seen the teleport, Nether `fill` before the chunks were loaded.

### Findings from the 26.3 game code (read in CI, see `docs/research/api-notes-26.3.md`)

- **Cobwebs are solid for fluids** (`forceSolidOn`, not replaceable), so placed water does **not** remove a
  cobweb in vanilla 26.3. The brief asked for water-based web escape. It's implemented, but only fires when the
  live block state lets fluids replace the web (modded or changed rules). In vanilla the agent cuts the web,
  shears before sword, or walks out (scenario 8).
- **Splash potion throw:** power 0.5, pitch offset −20°, gravity 0.05, splash radius 4. `SplashAim` uses these
  values.
- **Shield disable:** the weapon's `disable_blocking_for_seconds` component sets the duration. Its default is
  0, and the axe's actual value was **not confirmed** from code (the wiki says 5 s). The agent doesn't assume a
  window: it waits until it sees the shield lowered.
- **Water evaporates** where the 26.3 environment attribute `WATER_EVAPORATES` is set (the Nether). Lava flows 7
  blocks there instead of 3. Both rules are used.

### Not tested in 1.1.0

- **Shield pressure** (axe → verify → sword) and **offensive cobwebs** in the real client: there was no shield-using or
  moving opponent in a singleplayer test. Unit-tested only.
- **Combo response, golden-apple interrupt, inventory desync recovery and sorting** in the real client:
  unit-tested only.
- Extinguishing fire with water, and countering lava with water: decision level only.
- **Blocked pickup** in game: the unit test covers an obstructed source. The real client wasn't tested.
- Latency and ping: everything ran in singleplayer, so no network delay.

## 4. Not tested (blocked or out of scope)

- Fights against real or moving opponents, including other players. The only live target was a
  stationary NoAI husk.
- Multiplayer servers: latency, anti-cheat, the permission gate in a real multiplayer session.
- Real inventory clicks (`handleContainerInput`): totem/shield/armour moves were not run in game.
  `InventoryMenu` slot numbers are covered only by a unit test of the mapping.
- Ranged combat, pearls, eating and explosives (crystals and anchors) in game. (Since 1.1.0 the water
  clutch, cobweb cutting, splash healing and lava placement have run in the real client, see 3d.) These are covered only by core unit tests at the
  decision level, or not at all.
- Pathfinding across real terrain (unit-tested only on synthetic grids).
- Performance on real hardware and in multiplayer. Section 3d has CI-runner benchmarks and an in-client
  profile under software rendering only.
- Humanlikeness: never evaluated with people. **No claim** that the agent is indistinguishable
  from a human.
- The OpenGL backend under Xvfb failed ("Couldn't find matching GLX visual"); the tests ran on
  Vulkan (llvmpipe). Real GPUs were not tested.
