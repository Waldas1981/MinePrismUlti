# Feature audit — "does the AI actually use its features?"

December 2026, branch `arena/acd14f6b-mineprismulti`, baseline commit **5ff306a** (v1.1.0 + unreleased 1.2.0 work).

## Method

1. **Read every feature from the code** (`core/agent/Agent.java` tick order, `UtilityPlanner`, `PlacementTactics`,
   `CobwebEscape`, `MeleeTactics`, `AntiMace`, `ShieldBreaker`, inventory): its entry point, prerequisites, trigger,
   priority, execution, confirmation and recovery.
2. **Play it in closed loop.** Unit tests check single decisions; they cannot show that a feature is *never
   selected* in a fight, or flip-flops with another. A headless duel simulator was added for this
   (`src/test/java/.../core/sim/DuelSim.java`): the real `Agent` plays 1v1 matches against six scripted opponents
   with two kits, in a small physics model built from the probe-verified 26.3 numbers (see the class comment).
   Per-tick traces (`trace`) and the agent's own decision log (`logSink`) show what it chose and why.
3. **Reproduce → test → fix → measure.** Every finding below has a unit test in
   `src/test/java/.../core/FeatureAuditTest.java` that failed before its fix (the failure was observed, not
   assumed), and its effect was measured with `scripts/sim-compare.sh`, which builds the decision core at any git
   ref and runs the *same* simulator against it (so the baseline is re-measured under identical conditions every
   time the simulator changes).

**Limits of the simulator** (read every number below with these in mind): flat arena, no block collision except
cobwebs, no latency, scripted opponents (not players), no projectiles or explosives, lava is placed but the bots
do not react to it, the opponent moves *then* attacks in its tick while the agent acts on the snapshot from before
the move. Results are **"in this model"**, not Minecraft results and not a claim about human opponents.

## Findings

| id | Symptom in matches | Root cause (code) | Fix | Test (failed before) |
|---|---|---|---|---|
| **F1** | With sword + axe + shield the agent always fought with the axe and was out-traded by opponents who never shield (UTILITY kit 23 dealt / 66 taken vs RUSHER) | `KitDetector` → `AXE_SHIELD` whenever axe + shield exist; `bestMeleeRole` then forced `AXE` as the main weapon (diamond: 9 × 1.0 = 9 vs 7 × 1.6 = 11.2 DPS) | Axe is the main weapon only without a sword; `meleeScore` already prefers the axe (×1.6) while the opponent blocks and `ShieldBreaker` handles the disable | `swordAxeShieldKitFightsWithTheSwordWhenTheOpponentDoesNotBlock`, `axeShieldKitWithoutSwordStillUsesTheAxe` |
| **F2** | Hits taken at 2.1–3.0 m while labelled "chase", no swing back | CHASE has a 10-tick minimum commitment and its branch never attacks; an opponent walking in during that window got free hits | `chase()` delegates to `engage()` when the target is visible and inside entity reach | `chaseAttacksWhenTheTargetWalksIntoReach` |
| **F3** | Golden apple 70 % eaten, abandoned when the opponent stepped into reach; the swap back reset the attack charge; HEAL restarted from zero — 4–5 times per match | HEAL (0.56 + 0.15 hysteresis in melee range) lost to ENGAGE (≈0.735); the score ignored that only the *remaining* use time is at stake | `Situation.consumeProgress` (client-visible use ticks / 32); HEAL keeps 0.62–0.78 while a consumption is under way, bounded so RECOVER (0.95, emergency) still pre-empts | `plannerFinishesAConsumptionThatIsWellUnderway`, `agentKeepsEatingWhenTheOpponentStepsIntoReach`, `eatingCommitmentDoesNotBlockEmergencies`, `plannerDoesNotStartEatingInMeleeRangeWhenNotCritical` |
| **A** | Webbed with the opponent at ~1 block: 90 ticks of "step out of cobweb", a hit taken every 12 ticks, never a swing back | The web fallback steered only; attacking is not restricted in a web | While stepping out, aim at and hit a target in reach; while cutting, hit back only when it costs (almost) no cutting progress | `webbedAgentHitsBackAtAnOpponentInReach` |
| **A2** | Inside a web the plan alternated "sword cut" ↔ "step out" every ~6 ticks; neither finished; step-out distance grew 0.43 → 0.57 | The choice was recomputed from scratch every tick; each hit lifts the player ~0.02 blocks (knockback × 0.05 in a web), "airborne" makes cutting 5× slower, so the ranking flipped and each switch restarted the cut | Commitment to the chosen option plus progress checks (step-out must gain ≥ 0.05 blocks per 12 t; a cut must finish within 2×ETA + 10 t); on failure the option is suppressed for 40 t, logged as FAILURE with the reason, and the rest is re-ranked (`CobwebEscape.choose(in, suppressed)`) | `webEscapeDoesNotFlipFlopAndReplacesAStepOutThatMakesNoProgress` |
| **W** | Offensive cobwebs placed whenever possible; the opponent cut them in 8 ticks | Two hotbar swaps reset the attack charge (probe 11: swap resets the ticker unless same item); no follow-up used the time | Plain offensive web only with a lava follow-up (lava allowed and held); the combo-break web is unchanged; the skip is logged | `plainOffensiveWebDoesNotThrowAwayAChargedHitInReach`, `plainOffensiveWebOnlyWithALavaFollowUp` |

Variants of W that were measured and **rejected** (same 96 seeds): "skip only with a charged hit in reach"
(placed webs as the opponent closed in instead: 60-36), "also to buy time to heal" (78-18), "only with lava"
(82-14, equal to webs off) — the last one was kept.

**Investigated and rejected, A3 "swing before the weapon is in hand":** in the real client (gametest 15, axe in
another hotbar slot) the first hit from the web dealt 0.94 damage, i.e. a fist hit after 2 armour. The hotbar select
goes through the inventory executor with a 2–5 tick humanlike delay, and melee attacks are allowed meanwhile with the
item in hand. A rule "no melee swing until the wanted weapon is held" was implemented and tested
(it caught the case), but the measured result was worse: 77-19 vs 82-14, SWORD kit 30-18 vs 35-13. The early punch
costs no charge, because the swap a few ticks later resets the attack ticker anyway, and it adds knockback and hurt
time. The rule was reverted; the behaviour is kept on purpose.
Open question (not verified): when a select and an attack go out in the same tick, which attack ticker the 26.3
server uses. The simulator assumes it was reset.

Also added for diagnosis: goal switches now log the rejected alternatives with their scores, and the planner logs
when minimum commitment holds back a better-scoring goal (`goalSwitchTraceListsRejectedAlternatives`).

## Measurements (DuelSim, 96 matches per row: 2 kits × 6 opponents × 8 seeds)

`SEEDS=8 scripts/sim-compare.sh 5ff306a <ref>`; same simulator for both columns. W-L-D, total.

| Code | Total | SWORD kit | UTILITY kit |
|---|---|---|---|
| 5ff306a (baseline) | **12-84-0** | 2-46 | 10-38 |
| + F1 | — (measured on an earlier simulator revision: UTILITY 14-34 → 23-25) | | |
| + F1 F2 F3 (6e14f9f) | 73-23-0 | 32-16 | 41-7 |
| + A A2 (a31fdb6) | 76-20-0 | 35-13 | 41-7 |
| + W (5a3d209) | **82-14-0** | 35-13 | 47-1 |

A WIN means the opponent's health reached 0 before the 2400-tick cap (a DRAW is a match that reached the cap);
the "survival" column of the per-cell tables counts every non-lost match as the full 120 s.
Decision time per `agent.tick` in these runs: p95 0.04–0.31 ms per cell (single-threaded, no Minecraft).
The large baseline gap is mostly F3 (heal flip-flop): once eating slows movement to 20 % as in vanilla, the
abandoned apples cost the baseline almost every match. Remaining weak cells: SWORD vs WEBBER 3-5 (no water, no
webs of its own), SWORD vs KITER 6-2.

Per-cell tables (survival, damage dealt/taken, healing, hits/swings, verified failures, activations per technique
and verified outcomes) are printed by `SimMatchTest` and written to `build/mineprism-sim.txt` /
`build/sim/<ref>.txt`.

## Feature checklist

Status: **T-c** tested in the real client (gametest), **T-u** unit-tested decision, **T-s** exercised in the
duel simulator, **I** implemented without a dedicated test, **off** disabled by default (config), **—** not
implemented. "Audit" names the finding that changed it.

| Feature | Entry (code) | Default | Status | Audit |
|---|---|---|---|---|
| Target selection | `TargetSelector` | on | T-u, T-s | |
| Goal planner (utility, hysteresis, commitment, timeouts) | `UtilityPlanner` | on | T-u, T-s | F3, trace |
| Melee: charge gating, crits, sprint hits | `Agent.engage`, `MeleeTactics` | on | T-u, T-s | |
| Hit-select / half-swing / S-tap / W-tap / jump-reset | `MeleeTactics`, `Agent` | on | T-u, T-s | |
| Outspacing | `MeleeTactics` | on | T-u, T-s | |
| CHASE (path, direct, ranged hand-off) | `Agent.chase` | on | T-u, T-s | F2 |
| Weapon choice (sword / axe / mace) | `Agent.bestMeleeRole`, `ItemClassifier.meleeScore` | on | T-u, T-s | F1 |
| Shield block / axe disable / shield-bait guard | `ShieldBreaker`, `Agent.defend/counter` | on | T-u, T-s (SHIELDER) | |
| Stun-slam (axe → mace) | `Agent` | on | T-u (no mace kit in the simulator) | |
| Anti-mace dodge / block | `AntiMace`, `MotionTracker` | on | T-c (scenario 14), T-u | |
| Mace smash / fall safety | `MaceSafety` | on | T-u | |
| Heal: golden apple, food, splash self-heal | `Agent.heal`, `consume`, `verifyHealing` | on | T-c (splash), T-u, T-s | F3 |
| Pre-fight buffs | `Agent.preFightBuff` | on | I, T-s (ablation: off 73-23 vs on 76-20) | |
| Cobweb escape: water / cut / step out / pearl | `PlacementTactics.webEscape`, `Agent.webFallback`, `CobwebEscape` | on | T-c (water, cut), T-u, T-s | A, A2 |
| Hit back from a web | `Agent.webFallback` | on | T-u, T-s | A |
| Offensive cobweb (plain) | `PlacementTactics.webOffence` | on, needs lava follow-up | T-u | W |
| Combo-break cobweb | `PlacementTactics.webOffence(comboBreak)` | on | T-s (activations logged) | |
| Offensive lava (web → lava) | `PlacementTactics.lavaOffence` | **off** (`allowLava=false`) | T-c (scenario 11), T-u; not measured in the simulator | |
| Bucket/source recovery | `PlacementTactics.retrieve` | on | T-c, T-u, T-s | |
| Hostile fluid draining | `drainHostile`, `FluidWatch` | on | T-c (scenario 13), T-s | |
| Water clutch | `Agent.recover` | on | T-c | |
| Block clutch: edge catch, wall, bridge back | `EdgeClutch`, `Agent.edgeRecover` | on (`useBlockClutch`) | T-c (scenario 12c: 2-block catch), T-u (catch matrices 38/40 standing, 34/48 airborne); the simulator arena has no edges | |
| Extinguish | `PlacementTactics.extinguish` | on | I | |
| Pearl escape | `Agent.pearlAway` | on | I, T-s (activations) | |
| Hazard-aware pathing | `AStarPathfinder`, `safeStep` | on | T-u, T-c | |
| Ranged (bow / crossbow) | `Agent.ranged`, `Ballistics` | on (MIXED/RANGED kits) | T-u (aim maths), not in the simulator | |
| Crystals / anchors / beds | `ExplosiveTactics`, `ExplosionModel` | **off** (`allowExplosives=false`) | T-u (model) | |
| Inventory planner / executor (verified ops) | `InventoryPlanner`, `InventoryExecutor` | on | T-u, T-s | |
| Hotbar sort keybind | `HotbarLayout` | `sortHotbar=false` | T-u | |
| Opponent habit model | `OpponentModel` | on | T-u | |
| Decision log / match log / profiler | `DecisionLog`, `MatchRecord`, `LatencyProfiler` | log on; match logs **off** (`recordMatchLogs=false`) | T-u, T-c (profile) | trace |
| Practice mode (drills against named mobs, fall, edge knockback; report) | `client/PracticeController`, `core/practice/PracticeSetup`, `PracticeSession`, target mode `PRACTICE_DUMMY` | button / tab, singleplayer only | T-c (scenario 18: husk drill won with an unnamed husk untouched; edge drill hit and clutch attempt), T-u (`PracticeTest`, 14 tests) | |
| Multiplayer gate | `client/AgentController` | **off** until `multiplayerPermissionConfirmed=true` | T-c | |
| Spear, elytra flight, rod, TNT, speed bridging | — | — | **—** (not implemented; trident throw: `useTridentThrow`, T-u) | |

## Not done / open

- The combos requested in the task beyond web → lava (water-web escape → recover source → reposition → heal →
  re-engage as one sequence; confirmed axe disable → sword switch; predicted approach → counter) exist only as the
  separate behaviours listed above; there is no combo sequencer with per-step metrics yet.
- The simulator has no mace, ranged, explosive or lava-reactive opponents; those features are measured only by unit
  tests and the gametests.
- No measurement against human players exists.
