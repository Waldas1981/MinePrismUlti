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
| `targetMode` | `NEAREST_PLAYER` | `NEAREST_PLAYER`, `LOWEST_HEALTH_PLAYER`, `CROSSHAIR_PLAYER`, `NAMED_PLAYER`, `NEAREST_LIVING` | Who to fight |
| `targetName` | empty | max. 16 characters | Player name for `NAMED_PLAYER` |
| `respectTeams` | `true` | | Never target teammates |
| `maxEngageRange` | 32 | 3–128 blocks | Start fighting only within this distance |
| `maxChaseRange` | 48 | ≥ engage range, ≤ 256 | Give up beyond this distance |
| `kitMode` | `AUTO` | `AUTO`, `SWORD`, `AXE_SHIELD`, `MACE`, `CRYSTAL`, `ANCHOR`, `RANGED`, `POTION`, `SURVIVAL`, `MIXED` | Kit detection or manual choice |
| `strategy` | `BALANCED` | `AGGRESSIVE`, `BALANCED`, `DEFENSIVE` | Aggression bias of the planner |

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

## Tactics tab (new in 1.1.0)

| Key | Default | Range | Meaning |
|---|---|---|---|
| `waterEscapesWebs` | `true` | | Try water against a cobweb you are stuck in, **but only where the live block state accepts fluids**. In vanilla 26.3 it does not (see below), so in practice the agent cuts the web with shears or a sword, or walks out |
| `recoverBuckets` | `true` | | Pick your own placed water/lava back up with an empty bucket once it is no longer needed. Only counted as recovered when the bucket is full again **and** the source block is gone |
| `offensiveWebs` | `true` | | Place cobwebs at the opponent's predicted feet (also needs `allowWebs` and `allowBlockPlacement`). At most two per 10 s, never while the opponent is still webbed, never into your own cells, the cell in front of you, or your planned path |
| `webCooldownTicks` | 40 | 10–400 | Minimum gap between offensive webs (halved to answer a combo) |
| `offensiveLava` | `true` | | Lava at the opponent's feet (also needs `allowLava`, off by default). 2.8–5.5 m horizontally, at least 3 blocks away in every direction, and farther than lava can flow (Manhattan distance > 3 in the Overworld/End, > 7 where water evaporates, e.g. the Nether), never on your own path |
| `lavaRetrieveTicks` | 60 | 10–400 | Pick the lava back up after this long; earlier if the opponent has left it or you come close to it |
| `preFightBuffs` | `true` | | Drink buff potions you don't already have while the opponent is 12–32 m away. Aborted if they come within 7 m |
| `shieldBreakMaxDelay` | 4 | 0–20 ticks | Random reaction delay before the axe hit on a raised shield (no fixed rhythm) |
| `shieldBaitGuard` | `true` | | Add extra delay when the opponent keeps flicking the shield up and down to bait the axe |
| `placementReach` | 4.2 | 2.0–4.5 blocks | How far the agent places and picks up blocks and fluids (vanilla block reach is 4.5) |
| `hotbarLayout` | `sword,axe,water,lava,web,heal,gapple,pearl,food` | 9 entries, max. 200 characters | Home slot per role for hotbar slots 1–9; `-` leaves a slot free. Roles: `sword axe mace spear melee bow crossbow arrow trident water lava bucket web heal potion buff gapple egapple pearl food wind crystal obsidian anchor glowstone blocks totem shield shears` |
| `sortHotbar` | `false` | | Move items to their layout slots when no opponent is within 12 blocks |

## Humanlike tab

| Key | Default | Range | Meaning |
|---|---|---|---|
| `aimMaxSpeed` | 28 | 2–180 °/tick | Angular speed limit of the view |
| `aimMaxAccel` | 9 | 0.5–180 °/tick² | Angular acceleration limit |
| `aimGain` | 0.45 | 0.05–1 | Fraction of the remaining error corrected per tick |
| `aimNoise` | 0.35 | 0–5 ° | Gaussian aim noise |
| `reactionTicksMin` / `reactionTicksMax` | 2 / 5 | 0–40 / min–60 | Reaction delay to new targets and events |
| `mistakeChance` | 0.03 | 0–0.5 | Chance of a deliberately sub-optimal (but safe) choice |
| `seed` | 0 | | 0 = new random seed every start; anything else makes a run reproducible |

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

## Diagnostics tab

| Key | Default | Meaning |
|---|---|---|
| `showHud` | `true` | Top-left status HUD |
| `showProfiler` | `false` | Adds two HUD lines: measured decision and perception time (p95), FPS, verified/failed/recovered placements, shields disabled |
| `explainInChat` | `false` | Echo decisions to chat (client-side only) |
| `verboseLog` | `false` | Write every decision to the log file |

The Diagnostics tab always shows a measured profile line (perception, decision and input-apply p95, client tick
interval p50/p95, FPS) and the counts of verified, failed and recovered placements.

## Why water does not clear cobwebs here

In Minecraft 26.3 the cobweb block is registered with `forceSolidOn()`, and vanilla
`BlockBehaviour.canBeReplaced(state, fluid)` returns `state.canBeReplaced() || !state.isSolid()`. A cobweb is
neither replaceable nor non-solid, so a bucket cannot put water into a web cell and flowing water cannot enter
one (read from the decompiled 26.3 code in CI, see `docs/research/api-notes-26.3.md`). The agent therefore
asks the client, for each web, whether the block state accepts fluids. It only tries water where it does (for
example a server or mod with different rules). Otherwise it uses shears (preferred, no sword durability lost),
then a sword, then walks out. The real-client game test checks that the water bucket is kept and the web is cut.
