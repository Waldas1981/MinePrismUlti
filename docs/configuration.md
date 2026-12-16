# Configuration reference

Settings live in `config/mineprism-ulti.properties` (plain `key=value`). Everything here can also be changed
in the control panel (`[` by default, rebindable under *Options → Controls → Key Binds → MinePrism Ulti*).
Values are validated when they are loaded or changed: numbers outside their range are clamped, and an unknown
or unreadable value falls back to the default. Config files from older versions keep working; missing keys get
their defaults.

Most tactics need **two** switches: the tactic itself (Tactics tab) and the matching permission (Limits tab).
For example, offensive lava needs both `offensiveLava` and `allowLava`, and `allowLava` is **off by default**.

## Control tab

| Key | Default | Range / values | Meaning |
|---|---|---|---|
| `targetMode` | `NEAREST_PLAYER` | `NEAREST_PLAYER`, `LOWEST_HEALTH_PLAYER`, `CROSSHAIR_PLAYER`, `NAMED_PLAYER`, `NEAREST_LIVING`, `PRACTICE_DUMMY` (only mobs named "MinePrism Dummy"; the Practice tab sets it while a drill runs and restores your choice afterwards) | Who to fight |
| `targetName` | empty | max. 16 characters | Player name for `NAMED_PLAYER` |
| `respectTeams` | `true` | | Never target teammates |
| `maxEngageRange` | 32 | 3–128 blocks | Start fighting only within this distance |
| `maxChaseRange` | 48 | ≥ engage range, ≤ 256 | Give up beyond this distance |
| `kitMode` | `AUTO` | `AUTO`, `SWORD`, `AXE_SHIELD`, `MACE`, `CRYSTAL`, `ANCHOR`, `RANGED`, `POTION`, `SURVIVAL`, `MIXED` | Kit detection or manual choice |
| `strategy` | `BALANCED` | `AGGRESSIVE`, `BALANCED`, `DEFENSIVE` | Aggression bias of the planner |

## Practice tab (new after 1.2.0-beta.3)

A test mode, separate from **Start** (also reachable with *Test techniques (practice mode)...* on the Control tab).
Singleplayer only: it sets the drill up with server commands on the integrated server, so it also works with cheats
off. These settings are kept for the game session and are **not** written to the config file.

| Setting | Values | Meaning |
|---|---|---|
| Drill | Fight practice mobs, Fall clutch (25 blocks), Knockback off an edge | What to test |
| Kit | None (own items), Sword (diamond sword, shield, 8 golden apples, 16 steak), Clutch items (water bucket, 64 cobblestone, 8 cobwebs, 8 pearls), Everything (both, plus axe, mace, bow, 32 arrows, totem, 3 healing II splash potions) | **Added** to your inventory with `/give`; nothing is cleared. The fall drill always adds a water bucket and the edge drill 16 cobblestone when the kit has no clutch items |
| Mob | zombie, husk, skeleton, spider, vindicator, wither skeleton, piglin brute, iron golem | Mob drill only |
| Mob armour | none, iron, diamond, netherite | Full set on every practice mob |
| Mobs | 1–3 | Summoned side by side, 6 blocks in front of you |
| Mobs move and fight | on / off | Off = `NoAI` training dummies |
| Time limit | 10–600 s (default 120) | The drill ends after this |

How a drill works:

1. **Start practice** checks the space (the fall drill needs 27 blocks of open sky above you, the edge drill a
   13x8x13 box of air 30 blocks up), starts the AI if it is stopped (resumes it if paused), runs the commands and
   closes the panel.
2. In the mob drill the target mode is temporarily `PRACTICE_DUMMY`: the AI fights only mobs named
   "MinePrism Dummy" (never players, not even one with that name). Practice mobs get infinite Fire Resistance so
   daylight does not burn them.
3. The drill ends by itself: **WON** (every practice mob died), **SURVIVED** (landed / caught alive), **FELL** (edge
   drill: fell more than 6 blocks below the platform), **DIED**, **TIME_UP**, **SETUP_FAILED** (no mob appeared or
   the teleport did not happen within 3 s), or **ABORTED** (*End practice*, leaving the world, or the AI stopped).
4. Then the AI stops, your target mode is restored, practice mobs are removed (`kill @e[tag=mineprism_practice]`),
   the edge drill's platform and everything placed around it is cleared and you are teleported back down.
5. The report (chat, the Practice tab and the Diagnostics log) lists the outcome, time, health and the techniques
   used during the drill: the agent's counters (`attacks`, `crit swings`, `sprint hits`, `w-taps`, `s-taps`,
   `jump resets`, `hit selects`, `early swings`, `stun slams`, `mace dodges`, `mace blocks`, `combos taken`, cobweb
   and block clutches, `trident throws`, `shields disabled`, `goal switches`) and the decision log's actions grouped
   by technique.

## Combat tab

| Key | Default | Range | Meaning |
|---|---|---|---|
| `healThreshold` | 0.45 | 0.05–0.95 (fraction of max health, absorption counted) | Heal below this |
| `retreatThreshold` | 0.30 | 0 – `healThreshold` | Disengage/escape below this when healing is not possible |
| `totemPolicy` | `WHEN_LOW` | `ALWAYS_OFFHAND`, `WHEN_LOW`, `NEVER` | When to keep a totem in the off hand |
| `minAttackCharge` | 0.92 | 0.1–1.0 | Attack strength required before swinging |
| `maxAttacksPerSecond` | 8 | 1–20 | Hard cap on swings |
| `useCrits`, `useSprintHits`, `useStrafing` | `true` | | Melee techniques |
| `allowExplosives`, `allowPearls`, `allowPotions`, `allowInventoryMoves` | `false`, `true`, `true`, `true` | | Permissions |

## Technique tab (new in 1.2.0)

Melee techniques from the user's technique list, built on the 26.3 code read in API probes 10 and 11 (see `docs/research/api-notes-26.3.md`). Every row has JUnit tests (`MeleeTechniqueTest`). None of these has been checked yet in a real-client scenario against a live opponent.

| Key | Default | Range | Meaning |
|---|---|---|---|
| `useJumpReset` | `true` | | On the tick a knockback hit arrives (our hurt animation restarts) we jump forward while sprinting. Only when on the ground, facing the attacker within 45° and with the attacker within 6 blocks. The sprint jump adds 0.2 toward the view, so on-ground knockback of about 0.4 drops to about 0.2. It only works if the jump lands on the same server tick, which depends on latency |
| `useBlockClutch` | `true` | Technique tab | Block clutches: when the predicted path (vanilla air physics) ends in the void or in fall damage, place building blocks under it (chains of up to 4 from the nearest block), or a block on the floor in the path of a knockback slide; bridge back sneaking from a lone block. Needs `allowBlockPlacement` and a building block in the hotbar. At most one block every 2 ticks |
| `useTridentThrow` | `true` | Technique tab | While chasing at 8–30 blocks, throw a trident that has Loyalty and no Riptide: hold use for the 10-tick throw threshold, release on the ballistic lead. Tridents without Loyalty are never thrown (they would be lost until picked up) |
| `useFallSaves` | `true` | Technique tab | Fall saves when no water/web/block clutch is possible, in this order: a hay bale, slime block, honey block or powder snow placed on the floor under the fall (hay and honey x0.2 damage, slime and powder snow 0), a ladder hung on a wall beside the landing cell, a boat placed on the floor and boarded, an elytra opened with a fresh jump press (also over the void), a wind charge thrown at the floor in the narrow window where it explodes before the landing, an ender pearl onto land across the void, or a pearl straight down (5 damage instead of the fall) |
| `useBedBombs` | `true` | Technique tab | Bed bombs where beds explode (Nether/End): click a bed next to the target or place one beside them and click it, only when the explosion model says the trade is worth it. Also needs `allowExplosives` |
| `useRod` | `true` | Technique tab | Fishing rod: cast at 3.5–12 blocks while closing in and reel in when the hook should have landed (a hit pulls and interrupts the target's sprint) |
| `useSnowballs` | `true` | Technique tab | Throw snowballs/eggs at 5–20 blocks while closing in (0 damage, but knockback and a sprint reset on the target) |
| `critSpam` | `false` | Technique tab | Crit-spam: jump again as soon as you land so every charged hit is a falling crit, instead of only jumping when the charge is nearly full |
| `doubleHandTotems` | `true` | Technique tab | Double-handing: with 2+ totems, low health and an explosion threat (crystal, anchor, bed) or a big hit incoming, hold a totem in the main hand as well as the offhand |
| `useKnockbackCancel` | `true` | Technique tab | Knockback cancel without blocks: knocked toward an edge (void or a 2+ damage drop) while still over the floor, put a cobweb (stops the motion: x0.25 a tick) or water (x0.8 a tick instead of 0.91, about half the distance) on the floor in the body's path. Building blocks are preferred when there are any (`useBlockClutch`). Needs `allowBlockPlacement` and `allowWebs` / `allowWater` |
| `outnumberedTactics` | `true` | Technique tab | 1v2 play when two or more opponents are within 10 blocks: focus the one that dies first (lowest effective health, then distance; only replaces the "nearest" target modes), strafe round the target so it stands between us and the second opponent ("line up" / cornering), and while our hit recharges throw a snowball at the second one when they close in (needs `useSnowballs`). At critical health with more than one enemy near, the planner already prefers escaping (pearl away) |
| `jumpResetChance` | 0.6 | 0–1 | Chance of trying it on each hit; humans miss many |
| `useSTap` | `true` | | After a sprint hit, walk backward for 2–3 ticks if the target is rushing in (closing faster than 0.12 b/t or nearer than 2.2 blocks). Otherwise W-tap for 2–4 ticks. Never steps into a hazard |
| `useHitSelect` | `true` | | Right after taking knockback while sprinting, swing as soon as strength is above 0.9 and skip the crit wait. A full-strength sprint hit cuts our own horizontal velocity to 60 % |
| `allowHalfSwing` | `true` | | Swing at 84.8 % charge (damage factor 0.775) only when that hit already kills after a pessimistic armour estimate (netherite-like toughness, Protection IV), or when the target is predicted to leave reach next tick |
| `antiMace` | `true` | | An opponent visibly holding a mace and falling toward us is detected after a reaction delay. If there is time and a safe direction we run out of their reach; otherwise we raise the shield toward them, which needs 5 ticks of raising; otherwise we brace (logged). Their fall distance isn't visible, so it is estimated from vertical speed |
| `useStunSlam` | `true` | | When falling (fall > 1.5) with a mace onto a raised shield, and both an axe and a mace are in the hotbar: axe hit first, then the mace as soon as the attack-rate cap allows (3 ticks at 8/s), once per fall. The smash bonus isn't reduced by the low charge after the swap |

Always active, no toggle:
- **Outspacing:** spacing comes from our readiness and the opponent's estimated readiness (their visible weapon's attack speed and when they last hit us; unknown means we assume they are ready).
- **Swap cost:** a charged weapon is kept unless the other does more than 1.35× (a different item resets the attack charge).
- **Opponent habits:** shield, jump-reset and approach rates with 95 % Wilson intervals, shown in the Diagnostics tab. The axe is kept ready only when the *pessimistic* end of the shield-rate interval is at least 50 %.

## Tactics tab (new in 1.1.0)

| Key | Default | Range | Meaning |
|---|---|---|---|
| `waterEscapesWebs` | `true` | | Escape a cobweb by placing water next to or above it so the flow washes it away (see below). A bucket cannot place water *into* the web cell itself |
| `drainHostileFluids` | `true` | | Pick up water/lava an opponent placed near you (within reach, the cell was seen empty first, not a pool) with an empty bucket, when it is safe. Counted only when the source is gone **and** a filled bucket appeared. Stolen water is then used for a web escape if needed |
| `recoverBuckets` | `true` | | Pick your own placed water/lava back up with an empty bucket once it is no longer needed. Only counted as recovered when the bucket is full again **and** the source block is gone |
| `offensiveWebs` | `true` | | Place cobwebs at the opponent's predicted feet (also needs `allowWebs` and `allowBlockPlacement`). At most two per 10 s, never while the opponent is still webbed, never into your own cells, the cell in front of you, or your planned path |
| `webCooldownTicks` | 40 | 10–400 | Minimum gap between offensive webs (halved to answer a combo) |
| `offensiveLava` | `true` | | Lava at the opponent's feet (also needs `allowLava`, off by default). 2.8–5.5 m horizontally, at least 3 blocks away in every direction, and farther than lava can flow (Manhattan distance > 3 in the Overworld/End, > 7 where water evaporates, e.g. the Nether), never on your own path |
| `lavaRetrieveTicks` | 60 | 10–400 | Pick the lava back up after this long; earlier if the opponent has left it or you come close to it |
| `preFightBuffs` | `true` | | Drink buff potions you don't already have while the opponent is 12–32 m away. Aborted if they come within 7 m |
| `riskGate` | `true` | | Before closing in, estimate the worst 3 s of damage (every enemy within 12 m hitting full-charge crits at its weapon's rate, after your armour, plus a crystal/TNT blast at your feet) and compare it with health + absorption. Margin ×1.5 or a won damage race: go. Short of it with the opponent still ≥ 8 m away: put a totem in hand / eat a golden apple first. Lethal (no totem in hand) or short with two stacked risks (2+ enemies, food ≤ 6, armour under 20 %): hold off (disengage) for at least 2 s. Never holds off when there is no way out |
| `deathLessons` | `true` | | After each death, classify the cause (void, lava/fire, explosion, fall, outnumbered, melee) from the last living tick and make the risk gate stricter for that cause for the rest of the session: melee +0.25 margin per death (max +1), explosions count 1.5×/2×, outnumbered → hold off whenever short of the margin against 2+ |
| `shieldBreakMaxDelay` | 4 | 0–20 ticks | Random reaction delay before the axe hit on a raised shield (no fixed rhythm) |
| `shieldBaitGuard` | `true` | | Add extra delay when the opponent keeps flicking the shield up and down to bait the axe |
| `placementReach` | 4.2 | 2.0–4.5 blocks | How far the agent places and picks up blocks and fluids (vanilla block reach is 4.5) |
| `hotbarLayout` | `sword,axe,water,lava,web,heal,gapple,pearl,food` | 9 entries, max. 200 characters | Home slot per role for hotbar slots 1–9; `-` leaves a slot free. Roles: `sword axe mace spear melee bow crossbow arrow trident water lava bucket web heal potion buff gapple egapple pearl food wind crystal obsidian anchor glowstone blocks totem shield shears` |
| `sortHotbar` | `false` | | Move items to their layout slots when no opponent is within 12 blocks |

## Humanlike tab

| Key | Default | Range | Meaning |
|---|---|---|---|
| `aimMaxSpeed` | 28 | 2–180 °/tick | Top angular speed of the view (28 °/tick = 560 °/s) |
| `aimMaxAccel` | 9 | 0.5–180 °/tick² | Angular acceleration limit; also sets the braking distance, so the view stops on the target without overshooting. Survival actions (escape, water/web reflexes, mace defence) may use 2× this, still bounded |
| `aimGain` | 0.5 | 0.05–1 | How quickly the last part of the error is closed (ease-in near the target) |
| `aimNoise` | 0 | 0–5 ° | Optional artificial, smooth, bounded aim noise. Off by default |
| `aimOvershoot` | 0 | 0–1 | Optional chance of a small overshoot on flicks over 45°. Off by default |
| `frameAim` | `true` | | Move the camera every rendered frame along a smooth curve toward each tick's aim, instead of setting it once per tick (which jumps at high FPS). Attacks and placements are then checked against the rotation the camera has actually reached, which adds about one tick of action latency |
| `reactionTicksMin` / `reactionTicksMax` | 2 / 5 | 0–40 / min–60 | Reaction delay to new targets and events |
| `mistakeChance` | 0.03 | 0–0.5 | Chance of a deliberately sub-optimal (but safe) choice |
| `seed` | 0 | | 0 = new random seed every start; anything else makes a run reproducible |

Config files written before 1.2.0-beta.2 have no `aimModel` key; when such a file is loaded, the old defaults
`aimNoise=0.35` and `aimGain=0.45` are changed to the new defaults. Any other value counts as your own choice and is
kept. Smooth aim is about how the camera looks and keeps actions consistent. It is not a way around server rules or
anti-cheat, and nothing here makes the agent look like a human.

## Limits tab

| Key | Default | Meaning |
|---|---|---|
| `allowBlockPlacement`, `allowBlockBreaking`, `allowWebs`, `allowWater` | `true` | Permissions |
| `allowLava` | **`false`** | Lava use of any kind |
| `pathNodeBudget` | 3000 (200–20000) | Max. A* nodes per search; the search returns a partial path when the budget runs out |
| `pauseOnManualInput` | `true` | Your movement/jump/attack/use keys pause the agent. The **current** bindings are read (a rebound key works) |
| `pauseOnMouseLook` | `false` | Sustained mouse movement pauses too |
| `autoResumeSeconds` | 5 (0–60) | Take over again after this long without manual input; 0 = never |
| `stopOnDeath` | `true` | |
| `autoRespawn` | `false` | |
| `multiplayerPermissionConfirmed` | `false` | Must be ticked before the agent runs outside singleplayer |

## Techniques tab (new in 1.2.0-beta.2)

The tab lists the bundled technique catalogue (`docs/techniques/catalogue.json`, 88 entries), six per page. A
**Show** filter offers all / implemented and tested / implemented but untested / unavailable / blocked. Selecting
an entry shows:
- its description, conditions (prerequisites) and timing;
- compatible combos, or the reason none applies;
- its honest status.

What each status means:
- **Implemented and tested:** catalogue status tested-unit or tested-client.
- **Implemented but untested:** status implemented.
- **Unavailable:** not implemented.
- **Blocked:** out of scope or ambiguous.

The on/off switch is offered only for entries that have code behind them and a config key.

| Key | Default | Meaning |
|---|---|---|
| `useOpenings` | `true` | Master switch for the timing/resource openings #56–#69: detect → verify → act → confirm, re-evaluated every tick, never assumed guaranteed. Survival, escape, healing and defence still come first. Off = the agent fights as before 1.2.0-beta.2 |
| `disabledTechniques` | (empty) | Comma-separated catalogue ids switched off individually, e.g. `whiff-punish,force-pearl`. A disabled opening is still detected and shown in the decision trace as "disabled", but never acted on. Turning a technique on in the tab also turns `useOpenings` on |

Switches whose `toggle` is an existing setting (e.g. `offensiveWebs`) change that setting directly. Changes are
saved with the other settings and covered by **Roll back settings**.

The Diagnostics tab adds three lines:
- **Openings:** detected/acted/confirmed episodes per id.
- **Fight memory:** observed facts kept separate from estimates, which are marked "(est.)" and expire.
- **Events seen:** swing, totem, shield, pearl and potion events captured from packets.

## Diagnostics tab

| Key | Default | Meaning |
|---|---|---|
| `showHud` | `true` | Top-left status HUD |
| `showProfiler` | `false` | Adds two HUD lines: measured decision and perception time (p95), FPS, verified/failed/recovered placements, shields disabled |
| `explainInChat` | `false` | Echo decisions to chat (client-side only) |
| `verboseLog` | `false` | Write every decision to the log file |
| `recordMatchLogs` | `false` | **Opt-in.** When the agent stops, append one JSON line to `logs/mineprism-matches.jsonl` in the game directory: mod/game version, session length, stop reason, kit, a hash of the settings, action and failure counts, decision-log counts per kind, and reaction-time medians. It contains no world contents and no player names. Written on a background thread; rotated to `mineprism-matches.1.jsonl` above 4 MB. `python3 scripts/match_report.py <file>` summarises sessions per settings hash. Nothing reads this file back to change behaviour automatically |

**Roll back settings** (button): the first time settings are saved in a game session, the file as it was on disk
is kept as `config/mineprism-ulti.properties.prev`. The button restores it, and the settings it replaced become the
new backup, so pressing it again undoes the rollback. **Reset to defaults** is separate and also leaves the backup
in place.

The Diagnostics tab always shows a measured profile line (perception, decision and input-apply p95, client tick
interval p50/p95, FPS) and the counts of verified, failed and recovered placements. Since 1.2.0 it also shows the
**failed-action rate** (failed verifications / actions issued since start) and **reaction latency** in ticks from a
trigger to the agent's first answering action. Triggers: `web` (stuck in a web), `dangerous-fall` (a fall that
would hurt), `hostile-fluid` (an opponent's source appeared within reach). Each latency includes the configured
humanlike reaction delay, so it is not raw compute time.

## How water clears cobwebs (corrected in 1.2.0)

Version 1.1.0 of this page said water cannot clear cobwebs. That was wrong for *flowing* water. From the decompiled
26.3 code read in CI (probes 6–9, see `docs/research/api-notes-26.3.md`):

* A bucket **cannot place water into a web cell**: `BucketItem` only replaces blocks that are replaceable or
  non-solid, and the cobweb is registered with `forceSolidOn()`.
* **Flowing water (or lava) does wash a web away**: `FlowingFluid` may flow into a block tagged
  `WASHED_AWAY_BY_FLUIDS`, and the cobweb carries that tag. The web drops as an item.

So the agent places water in a free cell **next to or above** the web (with standable ground, line of sight, a
valid face within `placementReach`, and no lava next to the target) and waits for the flow. It counts the escape
only when the web block is gone (within 2.5 s), then picks the water back up. Where water is not possible (no
bucket, the Nether, no valid cell) it compares shears, a sword (2 durability per web), stepping out and, under
threat, a pearl. It picks the cheapest and logs the reason with the cost of each option. Unit tests cover this.
The real-client game tests 8, 8b and 13 check it in a running client; see `docs/test-report.md` for the latest
CI result.
