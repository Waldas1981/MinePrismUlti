# Test report

Date: 2026-12-14. Everything below was actually run; nothing is extrapolated. Where something
was **not** tested, this report says so.

## Environments

| Where | What could run | Why |
|---|---|---|
| Development sandbox (2 CPUs, 3 GB, no access to Maven Central, Fabric Maven or Mojang) | Core unit tests only, compiled with ECJ 3.45 on a Java 25 runtime (`jdk4py 25.0.5.1`) | Loom cannot download Minecraft or Fabric there, so no Gradle build and no game |
| GitHub Actions, `ubuntu-24.04`, Temurin 25, workflow `.github/workflows/build.yml` | Full `./gradlew build` (compile + JUnit + remap + jar) and a real Minecraft 26.3 client game test under Xvfb (Mesa Vulkan, llvmpipe) | Authoritative environment |

## 1. Unit tests: pure-Java core (54 tests)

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

## 4. Not tested (blocked or out of scope)

- Fights against real or moving opponents, including other players. The only live target was a
  stationary NoAI husk.
- Multiplayer servers: latency, anti-cheat, the permission gate in a real multiplayer session.
- Real inventory clicks (`handleContainerInput`): totem/shield/armour moves were not run in game.
  `InventoryMenu` slot numbers are covered only by a unit test of the mapping.
- Ranged combat, pearls, potions, eating, water clutch, cobweb cutting, block placement and
  explosives (crystals and anchors) in game. These are covered only by core unit tests at the
  decision level, or not at all.
- Pathfinding across real terrain (unit-tested only on synthetic grids).
- Performance: per-tick cost is shown in the Diagnostics tab but was **not measured**.
  No performance claims are made.
- Humanlikeness: never evaluated with people. **No claim** that the agent is indistinguishable
  from a human.
- The OpenGL backend under Xvfb failed ("Couldn't find matching GLX visual"); the tests ran on
  Vulkan (llvmpipe). Real GPUs were not tested.
- The release workflow has not run, because no tag has been pushed.
