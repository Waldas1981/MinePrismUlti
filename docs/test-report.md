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

- **Cobwebs are solid for fluids** (`forceSolidOn`, not replaceable), so a bucket cannot place water *into* a
  web. **Corrected in 1.2.0 (see 3e):** this finding was incomplete. Flowing water entering from a neighbouring
  cell *does* wash a web away (the cobweb is tagged `WASHED_AWAY_BY_FLUIDS`). Since 1.2.0 the agent uses that.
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

## 3e. Unreleased (1.2.0 work): cobwebs, hostile fluids, mace, metrics

Version 1.2.0 isn't released yet. Everything here was measured on the working branch.

### Unit tests (92)

CI *Build* run 49416459106 (`055866a`): `JUnit: tests=92 failures=0 errors=0 skipped=0`. Sandbox shim:
`OK (92 tests, 0 failures)`. New since 1.1.0:
- cobweb escape ranking and water-flow escape;
- stolen water;
- the FluidWatch freshness/pool rules;
- mace smash-or-clutch, Density and Breach;
- the technique catalogue validator (code, test and gametest references must exist);
- `ActionMetrics` (also end to end through the agent: no reaction before `reactionTicksMin`);
- `ConfigHistory` rollback and undo;
- the match-record JSON.

**Benchmarks** (`agent.tick`, scripted fight, 20,000 ticks, CI runner):

| Run | Commit | p50 | p95 | p99 | max | > 2 ms |
|---|---|---|---|---|---|---|
| 49411943434 | `6a8d4e1` (before FluidWatch) | 0.027 | 0.070 | 0.112 | 2.910 | 2 |
| 49415350434 | `707ed48` | 0.018 | 0.064 | 0.103 | 5.846 | 2 |
| 49416459106 | `055866a` | 0.027 | 0.095 | 0.136 | 6.212 | 3 |

All values are in ms. The same code gives p95 0.064 or 0.095 ms on different runners, so runner noise is bigger
than the FluidWatch cost here. In the sandbox, p95 rose from about 0.034 to 0.044–0.055 ms when FluidWatch was
added (it scans a radius of 5 every 5 ticks). In the real client the scan took 0.2–0.6 ms when it ran
(`last scan` in the profile line).

### Real client (CI run 49416459106, `055866a`): `MINEPRISM_GAMETEST_PASSED all 18 scenarios`

| # | Scenario | Result from the log |
|---|---|---|
| 8 | Stuck in a web with a water bucket and shears | Decision `water_flow` (estimates: water ~8 t, shears ~9 t, step out ~33 t). Web washed away **13 ticks** after the start, then the water was picked up again (`recovered=1`) |
| 8b | Same, without water | Shears; web cut after **16 ticks**. The log line lists all options and why (sword costs 2 durability per web) |
| 13 | Stuck in a web, walled on three sides, only an **empty** bucket. Opponent water appears 2 blocks away in a closed basin it can't flow out of | Hostile water drained (verified: source gone, filled bucket gained), then used to wash the web away. **26 ticks** from the water appearing to the web being gone |
| — | Profile over scenario 13 (metrics reset each time the agent starts) | perceive p95 0.15 ms, decide p95 0.96 ms (max 7.8), apply p95 0.33 ms, tick interval p50 50.0 / p95 61.4 ms, 105 FPS, **failed actions 0/3**, **reaction: web 8 ticks, hostile fluid 3 ticks** |

All 1.1.0 scenarios still pass in the same run: water clutch at 20.0 HP, splash heal 8.0 → 16.8 HP, lava placed
and retrieved, and no Nether clutch.

Reaction times count from the first tick the trigger is seen to the first action that answers it. They include
the humanlike reaction delay and aim travel, so they aren't compute time. Before 1.2.0 added the delay, the web
reaction was **0 ticks** in run 49414218373 when the camera already faced the web. That isn't humanlike, so it
was changed.

**Bugs found on the way:**
- *Scenario 8 race.* The test asserted before the agent had verified the removal on its next tick. The test now
  waits 3 ticks.
- *Scenario 13 (first version).* The opponent water could flow toward the web by itself, and the pickup aim
  could only see the source over a wall edge. Pickup aim now samples a grid of points inside the source. It
  prefers points whose neighbours also hit (robust to aim noise), and keeps the 0.12-block face margin of the
  click gate. The test now uses a closed basin.
- *Catalogue validator.* It rejected free-text gametest references. The Python validator now applies the same
  rule as the Java one.

### Melee techniques and anti-mace (CI run for `ee048e0`)

Implemented from the user's technique list, using the 26.3 code read in API probes 10 and 11 (`Player#attack`,
`MaceItem`, `BlocksAttacks`, `LivingEntity#hurt/knockback/jumpFromGround`).

**Unit tests: 116 in CI** (`JUnit: tests=116 failures=0`), **117 in the sandbox.** The extra test is the stun-slam
test, added after that run. `MeleeTechniqueTest` covers:
- each charge-threshold branch: kill-shot half-swing, hit-select, target leaving reach, configured;
- jump-reset knockback, 0.4 → 0.2 when facing, and its trigger conditions;
- the S-tap / W-tap choice and the four outspacing cases;
- swap cost;
- Wilson intervals (40/50 → lower bound 0.670, and 2/2 is *not* confident);
- the opponent model: shields, jump-resets, hit timing from weapon speed, pearls, approach;
- anti-mace prediction: dodge, block, brace and non-threats;
- the measured-velocity tracker;
- agent integration: jump-reset on a fresh hit only, dodge, shield fallback when every dodge step is unsafe, a
  charged sword kept over a marginal upgrade, and axe → mace stun-slam once per fall.

**Real client, scenario 14 (anti-mace).** A husk holding a mace dropped 19 blocks, 2 blocks to the side:
- The agent decided "`mace smash in ~16 t (fall ~17.3, +31 dmg): dodge 2.9 blocks`".
- The husk landed after 26 ticks with the agent **3.13 blocks** away, at **20.0/20 HP**.
- Run total: `MINEPRISM_GAMETEST_PASSED all 19 scenarios`.
- Profile over the scenarios: decide p95 1.08 ms, 109 FPS, failed actions 0/0.

**Bug found:** `safeStep` only checked the point 1 block ahead, so a diagonal step could clip a lava corner. The
new outspacing exposed this; the existing lava regression test caught it. It now sweeps the player's footprint
(±0.3) at 0.35, 0.7 and 1.0 blocks.

**Bench** (`agent.tick`, sandbox, 3 runs after the change): p95 0.061–0.072 ms, in line with before.

**Not tested in a real client:**
- jump-reset, hit-select, S-tap, half-swing, outspacing, swap cost, stun-slam and the opponent model;
- whether a jump-reset lands on the same server tick as the knockback (it depends on latency).

### Not tested yet in 1.2.0

- **Mace** smash-or-clutch: unit tests only. There is no real-client scenario with a mace fall yet. Anti-mace
  defence has one (scenario 14, above).
- **Breach**: the armour-reduction model isn't verified against the game code.
- **Match log file writing** and the **Roll back settings** button: they compile in CI but haven't been run in a
  client. The core logic (`MatchRecord`, `ConfigHistory`) is unit-tested.
- **Hostile lava draining, multiple hostile sources, blocked reach, misleading movement**: unit level or not
  covered at all.
- Moving opponents, multiplayer latency and anti-cheat: still not tested (see section 4).

## 3f. Unreleased: feature audit ("does the AI use its features?")

Full method, findings and checklist: [`feature-audit.md`](feature-audit.md).

**Unit tests:** 130 in total, 0 failures (CI run 49586450354, `25fa6f8`). `FeatureAuditTest` has 12, one or more
per finding (F1, F2, F3, A, A2, W, decision trace). Each one was seen to fail before its fix.

**Duel simulator** (`core/sim/DuelSim`, test-only). The real decision core plays against six scripted opponents,
with 2 kits × 6 opponents × 8 seeds = 96 matches. The simulator is the same for both columns, built at each ref by
`WORKTREE=1 scripts/sim-compare.sh 5ff306a HEAD`:

| | baseline 5ff306a | after (5a3d209 … 25fa6f8) |
|---|---|---|
| W-L-D | 12-84-0 | 82-14-0 |
| SWORD kit | 2-46 | 35-13 |
| UTILITY kit (sword, axe, shield, gapples, webs) | 10-38 | 47-1 |
| weakest cell | — | SWORD vs WEBBER 3-5 |

These numbers come from a model (flat arena, no latency, scripted bots), not from Minecraft matches or human
opponents. The simulator's limits are listed in `feature-audit.md`.

**Real client (CI run 49586450354, `25fa6f8`): `MINEPRISM_GAMETEST_PASSED all 20 scenarios`.**
- New **scenario 15 (audit A).** The agent is in a web with stone on three sides, holding only an iron axe, and a
  husk attacks from the open side. It hit back from inside the web cell after **6 ticks** (husk 20 → 19.06; label
  `recover: step out of cobweb (0.78 blocks), hitting back`).
- The first version of this scenario gave the agent an iron sword. That run failed, and the cause was the scenario, not the agent: the
  agent cut the web in about 8 ticks first, then killed the husk outside the web, which is the intended choice. The
  scenario now uses an axe, which can't cut webs.
- The 0.94 damage was a fist hit, made before the delayed hotbar swap. A rule against this was measured as worse and
  rejected (see `feature-audit.md`, A3).
- Profile: decide p95 1.06 ms (max 9.6 ms), 111 FPS, failed actions 0/0.

## 3g. 1.2.0-beta.2 (pre-release): timing and resource openings, Techniques tab

Published as a GitHub **pre-release**: <https://github.com/Waldas1981/MinePrismUlti/releases/tag/v1.2.0-beta.2>
(tag on `1071127`, Build run 49608861298 green: 167/0 unit tests, 22/22 game-test scenarios). Asset
`mineprism-ulti-1.2.0-beta.2.jar`, 432124 bytes, SHA-256
`2c32d7f4e8c3871db758d732abc21ae4ac69c680442cb619634bd082448ea079`. That is GitHub's asset digest, and it matches
the jar from the Jar export workflow for the same commit.

**Unit tests:** 167 in total, 0 failures, both locally (`scripts/local-core-test.sh`) and in CI
(run 49607910341, `eab9129`: `JUnit: tests=167 failures=0 errors=0 skipped=0`). The same run passed
`MINEPRISM_GAMETEST_PASSED all 22 scenarios`. Final profile line: decide p95 0.846 ms (max 8.9 ms), perceive p95
0.086 ms, client tick interval p50/p95 50.2/58.4 ms, 97 FPS, failed actions 0/0, web reaction median 4 t (n=1).
Conditions: GitHub-hosted runner, software Vulkan (llvmpipe) under Xvfb, singleplayer, no network latency. New: `OpeningsTest` (17), `OpeningsAgentTest` (6), `TechniqueCatalogTest` (3),
`TechniqueSwitchesTest` (3), `SimMatchTest#openingsMatrix`.

**Real client (CI run 49603814376, `777b0ee`): `MINEPRISM_GAMETEST_PASSED all 22 scenarios`.**
- **16 Techniques tab.** The tab rendered 88 catalogue entries. A per-technique switch (`whiff-punish`) was turned
  off, saved, re-read from disk as off, then restored.
- **17 Combat events from packets.** A husk holding a totem took 500 damage, then got `/swing`, a teleport sound
  and a summoned ender pearl. The client captured `SWING=1, TOTEM_POP=1, PEARL_THROWN=1, PEARL_LANDED=1`.
  Fight memory reported "swings 1 seen, 1 judged misses; totems 1 used (remaining unknown)". The husk swung
  from beyond 3 blocks without hurting us, so the whiff judgement is right; it is labelled an estimate.
- **Not tested in the client:** the agent *acting* on these openings against a moving opponent. That is only
  tested in DuelSim and unit tests.

**Bug found by the activation work and fixed (reproduced first):**
- **Symptom.** In DuelSim the agent disabled **0** shields against any opponent, so #63 (shield-disable follow-up)
  never fired.
- **Causes.**
  1. `counter()` swung the axe only at full charge, about 18 t after the swap. That is longer than most shield
     windows.
  2. The COUNTER goal (0.8) rarely beat ENGAGE plus its hysteresis mid-fight.
- **26.3 code (probe 16).** A blocked hit that deals any damage disables the shield when the weapon has
  `disable_blocking_for_seconds > 0`. Charge does not matter.
- **Fix.** The axe swings at once inside ENGAGE once the shield breaker has committed.
- **Test.** `OpeningsAgentTest#justSwappedAxeStillSwingsAtARaisedShield` failed before the fix and passes after.

**Openings that never fired: investigation.** The baseline opponents never whiff, pearl, carry totems or use
potions. The old SHIELDER only raised its shield once we were charged, so it never finished the 5-tick block delay
in time. Five opponents were added for an openings matrix; the 192-match baseline uses only the original six, so it
stays comparable:
- **BLOCKER:** holds the shield while recharging.
- **SPAMMER:** swings up to 1.2 blocks out of reach.
- **PEARLER:** pearls away when low, with ballistic flight and the teleport sound.
- **POTTER:** alternates drinking and splashing Instant Health II.
- **TOTEMER:** keeps a visible off-hand totem and has 2 totems.

The test asserts that each targeted opening is detected and acted on at least once.

Openings matrix, 16 seeds per cell (detected / acted / confirmed episodes; DuelSim, not Minecraft):

| kit | opponent | #56 whiff | #59 pearl | #60 block | #63 shield disabled | #64 totem | #65 potion | #69 force totem |
|---|---|---|---|---|---|---|---|---|
| SWORD | BLOCKER | 15/15/9 | – | 278/275/130 | – (no axe) | – | – | – |
| SWORD | SPAMMER | 118/118/86 | – | – | – | – | – | – |
| SWORD | PEARLER | 34/34/27 | 43/42/13 | – | – | – | – | – |
| SWORD | POTTER | 7/7/7 | – | – | – | – | 21/21/18 | – |
| SWORD | TOTEMER | 22/22/16 | – | – | – | 30/30/11 | – | 3/1/1 |
| UTILITY | BLOCKER | 9/4/4 | – | 107/107/42 | 16/16/12 | – | – | – |
| UTILITY | SPAMMER | 124/124/90 | – | – | – | – | – | – |
| UTILITY | PEARLER | 36/36/28 | 47/44/10 | – | – | – | – | – |
| UTILITY | POTTER | 6/6/6 | – | – | – | – | 34/34/26 | – |
| UTILITY | TOTEMER | 26/23/14 | – | – | – | 48/48/24 | – | 8/7/7 |

What the confirmations mean:
- **#59:** back in reach within 60 t of the observed landing.
- **Other openings:** our hit landed within 12 t of acting.

Caveats:
- **#56 false positives.** #56 also fires against PEARLER, POTTER and TOTEMER. Throwing an item swings the arm,
  and a swing from beyond 3 blocks that does not hurt us is judged a miss. A real client has the same ambiguity.
- **#67 force crystal** still has no detector.
- **#70** is unresolved by the user's choice.
- **Weakest cells.** SWORD vs TOTEMER **0-16** and UTILITY vs TOTEMER 6-10: two totems plus 45 s of
  Regeneration II outheal the sword kit. There is no dedicated counter beyond the #64 press/reset reassessment.

Full results (W-L-D 131-29-0 over 160 matches):

```
| kit | opponent | W-L-D | survival s | dmg dealt/taken | heal | hits/swings | failed | decide p95 ms |
|---|---|---|---|---|---|---|---|---|
| SWORD | BLOCKER | 14-2-0 | 109.8 | 46.2 / 57.0 | 18.8 | 24.3 / 25.8 | 0.0 | 0.201 |
| SWORD | SPAMMER | 16-0-0 | 120.0 | 21.6 / 7.9 | 0.1 | 9.6 / 9.6 | 0.0 | 0.098 |
| SWORD | PEARLER | 16-0-0 | 120.0 | 15.6 / 16.0 | 2.7 | 8.3 / 8.4 | 0.0 | 0.081 |
| SWORD | POTTER | 15-1-0 | 114.8 | 23.2 / 15.1 | 1.9 | 12.4 / 12.4 | 0.0 | 0.062 |
| SWORD | TOTEMER | 0-16-0 | 41.6 | 49.8 / 68.8 | 20.4 | 27.6 / 27.6 | 0.0 | 0.059 |
| UTILITY | BLOCKER | 16-0-0 | 120.0 | 21.8 / 23.7 | 13.5 | 11.3 / 12.8 | 0.3 | 0.106 |
| UTILITY | SPAMMER | 16-0-0 | 120.0 | 20.9 / 7.9 | 0.5 | 9.5 / 9.5 | 0.3 | 0.083 |
| UTILITY | PEARLER | 16-0-0 | 120.0 | 14.7 / 14.0 | 6.4 | 7.8 / 8.0 | 0.2 | 0.081 |
| UTILITY | POTTER | 16-0-0 | 120.0 | 27.2 / 15.0 | 6.0 | 14.3 / 14.3 | 0.2 | 0.062 |
| UTILITY | TOTEMER | 6-10-0 | 77.2 | 65.6 / 82.3 | 41.1 | 36.4 / 36.4 | 0.3 | 0.072 |
```

**Baseline matrix, same simulator, 16 seeds (192 matches), `scripts/sim-compare.sh 777b0ee` + worktree:**
- Result: **178-14 → 180-12**.
- The only changed cell is SWORD vs KITER, 13-3 → 15-1. Intercept openings now also steer CHASE (#61 strafe
  lead).
- 2 matches in 16 is within noise. **No improvement is claimed.**
- UTILITY vs SHIELDER: 16-0 either way, now with 1 axe disable where there were 0.

## 3h. 1.2.0-beta.3 (pre-release): Techniques-tab states, cobweb fall clutch, trident throw

Published as a GitHub **pre-release**: <https://github.com/Waldas1981/MinePrismUlti/releases/tag/v1.2.0-beta.3>.
- **Tag:** `v1.2.0-beta.3` on `864f3ce`. The Build workflow passed for that commit: unit tests, and
  `MINEPRISM_GAMETEST_PASSED all 24 scenarios`.
- **Jar:** `mineprism-ulti-1.2.0-beta.3.jar`, 461850 bytes, built by the release workflow.
- **Local copy:** the jar exported earlier from `b249cc4` has SHA-256
  `1c6acac8d04cda42ba4d501ae24e6aec9f2cdaa2bc9a97d5d9b2094628da523c`. That commit differs from the tag only in
  README and docs, and the size matches. The release assets could not be downloaded from this sandbox, so the
  hashes were not compared; the attached `.sha256` is authoritative.

**Real client (CI run 49634831684, `175b14c`): all game-test scenarios passed, including the new 12b.** Unit tests 181/0.
- **12b Nether: cobweb clutch.** The agent fell 16 blocks in the Nether holding 4 cobwebs and a water bucket. It
  did not use the bucket (water evaporates) and placed a web on the landing block: "landed in web=1 web block at
  feet=true health 20.0 -> 20.0 cobwebs left 3".
- **12 Nether: no water clutch** now also logs why there was no clutch (fixed in `bbaf85f`: the log moved from
  `recover()` to `fallClutch()`, because RECOVER is only entered when some clutch is possible;
  `FallClutchTest#netherWithOnlyWaterLogsWhyThereIsNoClutch` failed first).

**Bug found by 12b and fixed (reproduced first):**
- **Symptom.** In 12b the agent chose the cobweb clutch 9 ticks before landing, but its pitch went
  0, 0, 3, 4, 4, 22, 22, 23 and never passed the 75 degrees needed to look at the landing block. It took the full
  fall (20 -> 7). The local replay of the same fall reached 90 degrees in 6 ticks.
- **Cause.** With per-frame aim the camera follows a curve during each tick. The client game test renders one
  frame right after each tick, so that frame sampled the curve at its start and the view barely moved. The driver
  only completed a segment when *no* frame had been rendered, so the camera fell further behind every tick. The
  agent assumes actions are sent from the rotation it chose the tick before, which was not true. A low frame rate
  causes the same lag in a milder form.
- **Fix.** `FrameAim.pendingTarget()` returns the segment's end if no frame has shown it yet. At the start of each
  tick, before perception, `CameraDriver.catchUp` applies it. That point lies on the same curve, so the next frame
  continues it. The remaining step is at most one tick's controller step, the same bound as the per-tick mode.
  Rotation made by the user or the server is still respected. The Diagnostics tab counts these catch-ups.
- **Test.** `FrameAimTest#earlyFramesAloneNeverReachTheTargetButCatchUpDoes` replays the game-test timing: the view
  stays below 5 degrees without catching up and reaches 90 with it. `AimBenchTest` (snap and speed bounds) still
  passes; the bench already assumed the view reaches each tick's end.
- **Not measured:** the effect on aim in normal play at real frame rates. The no-snap bounds are from AimBench only.

## 3i. 1.2.0-beta.3 (pre-release): block clutch (`useBlockClutch`)

**Unit tests (local, ECJ + JUnit 4): 198 run, 0 failures.** New: `EdgeClutchTest` (8, the planner) and
`EdgeClutchAgentTest` (10, the whole agent in a tick simulation with block placement). DuelSim is unchanged:
89-7-0 on both `8e1c1bd` and the working tree (`scripts/sim-compare.sh`). The arena has no edges, so this was expected.

- **Catch.** The agent predicts its fall each tick. When the path ends in the void or a fall of at least 4 damage, it
  places 1–4 hotbar blocks outward from the edge so that the path lands on them, one every 2 ticks. Blocks in the
  main inventory are not used mid-fall.
- **Wall.** If it is still sliding on the floor towards the edge, one block in front stops it.
- **Bridge back.** Standing on a small island (fewer than 16 connected floor cells) next to a deadly drop, it sneaks
  and places towards the nearest land.
- **Catch matrix** (`EdgeClutchAgentTest#catchRateMatrix`): **34 of 48 caught.** The cases vary knockback
  0.25/0.32/0.40/0.45 blocks per tick, start position 1.5 blocks inside the edge to 0.6 overhanging, and pitch 10 or 45.
  Misses are mostly strong knockback (0.40–0.45) taken right at the edge, where 2–3 blocks must be built within about
  11 ticks while the view is still turning. The test fails below 34.
- **Hit while standing** (`catchRateMatrixHitWhileStanding`, the usual vanilla case: the block's friction slows the
  first airborne tick): **38 of 40 caught**; the misses are knockback 0.45 taken 0.7 blocks from the edge.
- **Bugs found by the agent-level tests and fixed:**
  - **Aim speed.** Urgent aim turns about 10–18 degrees per tick, not the 35 the first plan assumed. The planner now
    simulates the aim controller (`EdgeClutch.aimTicks`), and catches give the controller a one-tick gain of 0.8
    (`AimController.setGainForNextStep`).
  - **Spinning view.** Aiming from the current eye at a face that only becomes visible later pointed at the back of
    the block and spun the view. The plan now carries the eye position the face is aimed from (`Plan.aimEye`).
  - **Stuck while bridging back.** The agent stopped at the edge of the catch block. One box corner overhanging the
    platform by under 0.02 counted as "on the platform", so `stranded` turned false. `stranded` now flood-fills the
    connected floor island instead of checking the cells under the box.
- **Real client, first CI run (`7111e15`), game test 12c failed, and it found two problems.**
  - The push started 1.7 blocks from the edge and the flight ended on the platform's edge (x=42.29), so no catch was
    needed. The bridge-back check then failed.
  - The agent first planned a wall block on the floor that it would have flown over. A hit taken while standing has
    0.36 lift.
  - **Fixes:**
    - A wall is only planned where the body is below the wall's top.
    - `predict` applies ground friction after the first move of a hit taken on the ground, as vanilla does.
    - New tests: `hitWhileStandingAtTheEdgeIsCaughtNotWalled` and the standing matrix.
    - The scenario now starts 0.7 blocks from the edge.
- **Real client, CI for `bbeed19`: `MINEPRISM_GAMETEST_PASSED all 24 scenarios`.**
  - 12c result: "clutches=1 catch blocks=2 landed=1 at x=43.86 y=151.00 stone left 14; placed 42,150,0 43,150,0".
  - The chain starts at the edge, so it joins the platform and no bridge back is needed. Bridging back from a
    separate island is unit-tested only.
  - Second run (`4c53e02`): the catch already worked, but the scenario wrongly required a bridge back.

## 3j. Unreleased: practice mode (Practice tab)

- **Unit tests: 212 (198 + 14 in `PracticeTest`), 0 failures** (local and CI for `f882054`). They cover the drill
  commands (summon text, armour, kits, fall teleport, sky platform and its cleanup region), refusal of player names
  that could inject command text, the `PRACTICE_DUMMY` target mode (a wild zombie, a player and a player *named*
  "MinePrism Dummy" are never chosen; neutral practice mobs are), every end condition of a drill, the report, and
  the decision-log grouping.
- **Real client, CI for `f882054`: `MINEPRISM_GAMETEST_PASSED all 25 scenarios`.** New scenario 18:
  - 18a mob drill (1 NoAI husk, sword kit): "WON - 1 practice mob defeated ... Time 1.9 s. Health 20.0 -> 20.0.
    Technique counters: attacks x2, crit swings x2". The unnamed husk next to it kept 20/20 health, the target mode
    was restored and the practice mob was removed.
  - 18b edge drill (3x3 platform 30 blocks up, kit none + 16 cobblestone): the hit was applied and the block clutch
    fired ("block clutches x1, block clutch blocks x1") but **the catch failed: FELL**. Scenario 12c (4x3 platform,
    agent started 3 ticks before the hit) catches with 2 blocks, so the clutch is not yet reliable in every
    starting state. The scenario requires the clutch attempt and the cleanup, not a catch.
- Not tested in the client: the fall drill, armoured or moving mobs, more than one mob, the panel buttons themselves
  (the scenario drives `PracticeController` directly).

## 3k. 1.2.0-beta.4 (pre-release): fall saves, utility tactics, knockback cancel, 1v2

Published as a GitHub **pre-release**: <https://github.com/Waldas1981/MinePrismUlti/releases/tag/v1.2.0-beta.4>
(tag on `0a21dbe`). Build run green there: `JUnit: tests=264 failures=0 errors=0 skipped=0`,
`MINEPRISM_GAMETEST_PASSED all 27 scenarios`. Release workflow run 49853926719 succeeded. Asset
`mineprism-ulti-1.2.0-beta.4.jar`, 533,920 bytes, sha256
`a44e49dacebf5401b930bcc57e8d8b16a458be94cd32c5d79af21c1c4855b0ca`.

- **Unit tests: 264, 0 failures** (sandbox; CI for `62fbe74`: 250, `af31269`: 262, `3532d7a`: 263, all passing). Also new:
  `ImplementedTechniquesTest` (pre-fight buffs, crossbow, pearl escape, extinguish, strafing, re-totem after a pop,
  water at low health, shield + pearl) and the 1v2 cobweb split. New classes: `FallSaveTest` (16), `UtilityTacticsTest` (11),
  `KnockbackCancelTest` (6), `OutnumberedTest` (5). Duel simulation unchanged at 89-7-0 (96 matches).
- **Real client, new scenario 19 (fall saves, `MINEPRISM_GAMETEST_PASSED all 26 scenarios`, 27 with 19h).** 19a and 19b are
  asserted; 19c–h are report-only (they print a RESULT line and do not fail the run). Health is measured as the
  lowest value seen, so natural regeneration does not hide damage.

| Run | 19a hay | 19b slime | 19c ladder | 19d pearl down | 19e wind charge | 19f boat | 19g elytra |
|---|---|---|---|---|---|---|---|
| 1 (`0fe82f4`) | 20 → 20 | 20 → 20 | 20 → 9, not hung | 20 → 19 | 20 → 20 | 20 → 10, not boarded (18 blocks) | 20 → 20 |
| 2 (`4659b2a`) | 20 → 20 | 20 → 20 | **20 → 20, hung** | 20 → 15 (5 = expected) | 20 → 20 | 20 → 14, not boarded (9 blocks) | 20 → 20 |
| 3 (`62fbe74`) | 20 → 20 | 20 → 20 | 20 → 20, hung | 20 → 15 | 20 → 20 | **20 → 20** (9 blocks) | 20 → 20 |

- **Bugs these runs found and fixed:**
  - *Ladder never placed (run 1).* The agent aimed at the wall face beside the landing cell. At that grazing
    angle the crosshair never settled on it. It now looks straight down and clicks the top of the floor block;
    vanilla `LadderBlock.getStateForPlacement` hangs the ladder on the neighbouring wall. Run 2: hung, 0 damage.
  - *Boat placed too late (runs 1 and 2).* The boat entity reaches the client a tick after the use, so boarding
    needs about 3 ticks between placing (4.45 blocks away) and landing. The boat is now chosen only for falls
    that leave that time (`FallSave.boatInTime`, about 11 blocks or less). Run 2 showed that the save also started
    too late (at 5.7 blocks fallen, with the view still 46° above straight down at the ground). Saves now start
    as soon as the landing is predicted to cost 2 or more health, not only after 5 blocks. Run 3: 0 damage.
- **19h, pearl knockback save (report-only, added in `af31269`).** The 12c hit off a 4x3 sky platform with only
  ender pearls and 50 blocks of air below (Resistance V so a miss is harmless).
  - Run 1 (`af31269`): **not saved.** The pearl was thrown 1.9 blocks into the fall, at pitch 4, from a solution
    computed up to 2 ticks earlier. It clipped the platform's side, and the player was put back at the throw point
    beside the edge. This showed that vanilla teleports to the pearl's position at the start of the tick it hits,
    not to the hit point.
  - Fixed:
    - A shot only counts when that point has ground under the whole player box, preferring 0.8 blocks inside.
    - The solution is recomputed every tick of the save, from 0.1 below the eye (the vanilla spawn point).
    - The save starts as soon as the fall over the void starts.
    - Lobs up to -88 degrees are searched, with a 1-degree aim tolerance for steep lobs.
  - Unit test `agentKnockedIntoTheVoidPearlsBackOntoTheLand` now flies the pearl actually thrown and checks the
    teleport point.
  - Run 2 (`3532d7a`): **saved.** The pearl was decided 0.4 blocks into the fall: "19h RESULT pearl knock-off:
    knocked off yes, back on the platform yes (x=40.54 y=151.00), pearls left 3". `JUnit: tests=263 failures=0`,
    `MINEPRISM_GAMETEST_PASSED all 27 scenarios`.
- **Not tested in the client:** knockback cancel (cobweb/water in the knockback path), the 1v2 behaviour (focus,
  line-up, snowballs at the second, escape when critical), bed bombs, rod, snowballs, double-handing and crit spam.
  These are unit-tested only.

## 3l. 1.2.0-beta.5 (pre-release): risk gate, death autopsy

Published as a GitHub **pre-release**: <https://github.com/Waldas1981/MinePrismUlti/releases/tag/v1.2.0-beta.5>
(tag on `bec196b`). Build run 49861762855 was green there: `JUnit: tests=272 failures=0 errors=0 skipped=0`,
`MINEPRISM_GAMETEST_PASSED all 27 scenarios`. The first attempt of release workflow run 49862945911 failed in
`./gradlew build`. The raw log could not be downloaded from the sandbox. The same commit had just built and tested
green, and the release workflow has no retry for dependency downloads, so the likely cause is a Maven HTTP 429. A
re-run of the failed job succeeded. Asset `mineprism-ulti-1.2.0-beta.5.jar`, 550,138 bytes, sha256
`92e47ca5b7c7c0ec16abb4652be31ca895da5cda6f657ec540014d7578565d71`.

- **Unit tests: 272, 0 failures.** New: `RiskGateTest` (8). It covers even fights, holding off a lethal fight while
  there is an exit, preparing a totem or golden apple in time, enemy versus own crystals, stacked risks, death
  classification, death lessons, and an agent-level hold-off with an autopsy that survives a restart.
  Duel simulation unchanged at 89-7-0 (96 matches).
- **Real client:** there is no new scenario. The 27 existing scenarios pass with the gate on. Neither the risk gate
  nor the death autopsy has a real-client test, so both are **unit-tested only**.
- Source of the doctrine and its fact check: [research/immortal-prompt-review.md](research/immortal-prompt-review.md).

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
