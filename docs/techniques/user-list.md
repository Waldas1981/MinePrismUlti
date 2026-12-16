# The user's technique list — mapping and status

This file records the technique list the user gave in the chat (December 2026) and maps every named item to the
catalogue (`docs/techniques/catalogue.json`, the source of truth) or flags it. **A catalogue id is not a working
feature**: the status column says what is demonstrated (`tested-client` = real-client gametest, `tested-unit` = unit
test, `implemented` = code without a dedicated test, `mechanic-verified` = 26.3 code read, no behaviour,
`researched`/`catalogued` = information only). Items marked **new** have no catalogue entry and no code.

Only a condensed record of the original message was kept. The 18 category lists, the 50 gamesense items, the
per-category counters and the 15 mind games are listed below by heading; the 80 "missed techniques" are mapped item
by item. If a mapping looks wrong, or an item is missing, add it to the marked section at the end — it goes
through the same process (sources → catalogue entry → code → test → status).

## Categories in the list (counts as given)

Mace 28, Crystal/Anchor 24, Sword 22, Nethpot 14, Bow 15, Crossbow 8, Trident/Spear 5, Bed 5, TNT/Cart 8, Rod 4,
Elytra 7, Shield 12, Cobweb 10, Pearl 15, Wind Charge 4, Potions 17, Bridging 5, Clicking 5.

Category coverage today: Sword, Shield, Cobweb, Mace (smash, safety, stun-slam, anti-mace), Potions (splash
self-heal, pre-fight buffs) and fluids have tested behaviour. Crystal/Anchor have a damage model and tests, but
explosives are off by default (`allowExplosives=false`). Bow and crossbow have aim code. Trident/Spear, Bed, Rod,
Elytra flight, TNT/Cart, Bridging and Clicking have **no behaviour** (catalogue placeholders or researched only).

## Universal counters (from the list)

| Counter | Mapping | Status |
|---|---|---|
| Strafe the axe hit | `strafing`, `axe-shield-disable` (we lower the shield on a confirmed axe swing) | implemented / tested-unit |
| Low ground + shield | — | **new**, not implemented |
| S-tap + strafe | `s-tap`, `strafing` | tested-unit / implemented |
| Trident (spear) vs webs | `spear-through-webs` (spear hits through webs, probe-verified) | mechanic-verified, no behaviour |
| Close distance vs wind charge | — | **new**, not implemented |

## Missed techniques #1–80

| # | Item | Catalogue id / note | Status |
|---|---|---|---|
| 1 | Sprint-crit | `sprint-crit-state` (sprinting cancels the crit in 26.3; crit needs !sprinting) | mechanic-verified |
| 2 | Outspacing | `outspacing` | tested-unit |
| 3 | Hit-select | `hit-select` | tested-unit |
| 4 | Jump-reset | `jump-reset` | tested-unit |
| 5 | Hit-and-back | `s-tap` (closest) | tested-unit |
| 6 | Corner reset | — | **new**, not implemented |
| 7 | Bedrock first hit | Bedrock-only | out of scope (Java client) |
| 8 | Axe-crit KB chain | `critical-hit`, `axe-shield-disable` (no chain logic) | partial |
| 9 | 80 % cooldown bait | `half-swing` (0.848 threshold, kill/leaving-reach only) | tested-unit (different trigger) |
| 10 | Fake double strafe | — | **new**, not implemented |
| 11 | Spear-mace lunge | `spear-lunge` (lunge is on the spear, not the trident) | mechanic-verified, no behaviour |
| 12 | Spear double pop | — | **new**; needs sources |
| 13 | Elytra after wind charge | `wind-charge-launch`, `elytra-placeholder` (elytra save) | tested-unit each; not chained |
| 14 | Dive at 70–80° | `elytra-mace-dive` (the list also says 50–70° elsewhere; unresolved) | mechanic-verified, no behaviour |
| 15 | Double-WC pearl catch | — | **new**, not implemented |
| 16 | Mace ground game | `mace-smash` (smash needs fall > 1.5) | tested-unit |
| 17 | Breach crit without swap | `mace-density-breach` | tested-unit (damage model) |
| 18 | Defensive Wind Burst | `claim-wind-burst-heights` (heights unverified) | catalogued |
| 19 | Ground mace + shield | — | **new** |
| 20 | Attribute-swap lunge | `attribute-swapping` — exploit, out of scope | out of scope |
| 21 | Web head trap | `head-web` | catalogued |
| 22 | Weakness arrows | — | **new** |
| 23 | Slow-falling arrows | — | **new** |
| 24 | Piercing crossbow + slow falling | claim "piercing goes through shields" is **dubious** | flagged |
| 25 | Nether anchor | `claim-anchor-nether`: the anchor explodes when *used* outside the Nether, not on placement | flagged (claim wrong as stated) |
| 26 | Crystal on bedrock | `crystal-damage-simulation` (placement base rules) | tested-unit (model only) |
| 27 | Item blocks placement | — | **unknown name**; needs clarification |
| 28 | One-glowstone anchor | `respawn-anchor` | tested-unit (model) |
| 29 | KB2 hit crystal | `hit-crystal` | researched |
| 30 | Double crystal in i-frames | `crystal-damage-simulation` (hurt cooldown: only damage − lastHurt applies) | tested-unit (model) |
| 31 | Behind-cover crystal | `crystal-damage-simulation` (exposure) | tested-unit (model) |
| 32 | Hidden obsidian | — | **new** |
| 33 | Web on ice | — | **new** |
| 34 | Vertical web wall | — | **new** |
| 35 | Web + TNT | `tnt-cart-placeholder` | catalogued |
| 36 | Lava washes webs | `lava-washes-webs` | mechanic-verified |
| 37 | Web bridge | — | **new** |
| 38 | Pearl to the face | — | **new** |
| 39 | Double pearl | — | **new** |
| 40 | Pearl wall bounce | — | **new**; needs sources |
| 41 | Pearl drop | — | **new** |
| 42 | Pearl + water landing | `pearl-escape`, `water-clutch` (not combined) | implemented / tested-client |
| 43 | Pearl feint | — | **new** (mind game) |
| 44 | Wind charge at opponent | `alien-wind-charge` | catalogued |
| 45 | Double launch to ~14 blocks | `wind-charge-launch` (single launch) | tested-unit (single launch) |
| 46 | WC fall cancel | `useFallSaves` wind-charge save (`FallSaveTest#agentThrowsAWindChargeInTheWindow`) | tested-unit |
| 47 | WC + elytra | `elytra-placeholder` (elytra save) | tested-unit (elytra alone) |
| 48 | Arrow + web | — | **new** |
| 49 | Punch edge | — | **new** |
| 50 | Flame + punch | — | **new** |
| 51 | Crossbow + offhand shield | `crossbow-arrow`, `shield-block` | implemented / tested-unit |
| 52 | Arrow bounce | — | **new**; needs sources |
| 53 | 1.8 tap crossbow | 1.8-only | out of scope (26.3) |
| 54 | Sprint while blocking | dubious in 26.3 (using an item slows to 20 %) | flagged |
| 55 | Place while blocking | — | **new**; needs verification |
| 56 | Shield break timing | `axe-shield-disable`, `shield-bait` | tested-unit |
| 57 | Shield + pearl | — | **new** |
| 58 | Potion dancing | — | **new** |
| 59 | Gapple cancel | — | **new** (we now *finish* consumptions under way, audit F3) |
| 60 | Totem → gapple | `totem-offhand`, `gapple-timing` | tested-unit |
| 61 | Stealth pre-pot | `pre-fight-buffs` | implemented |
| 62 | XP between hits | — | **new** |
| 63 | Strafe rhythm | `strafing` | implemented |
| 64 | Backstep | `s-tap` (closest) | tested-unit |
| 65 | Jump strafe | — | **new** |
| 66 | Sneak strafe | — | **new** |
| 67 | Corner | — | **new** |
| 68 | Pillar strafe | — | **new** |
| 69 | Sneak ledge drop | — | **new** |
| 70 | Water walk | claim **false** as stated | flagged |
| 71 | Ladder drop | — | **new** |
| 72 | Pearl at jump peak | — | **new** |
| 73 | Timed pillar | — | **new** |
| 74 | Sprint jump | used inside chase/engage movement | implemented (no dedicated test) |
| 75 | Slime double jump | — | **new** |
| 76 | Attribute-swap reach | `attribute-swapping` — exploit | out of scope |
| 77 | KB on armour | no such enchantment exists | flagged (impossible) |
| 78 | Armour mix | — | **new** |
| 79 | Shield "stealth nerf" | `claim-shield-stealth-nerf` | researched (unconfirmed) |
| 80 | Sculk / terrain | `hazard-aware-pathing` (terrain), sculk not modelled | partial |

## Timing and resource tactics (second list, numbered 56–70 in that request)

These numbers belong to the later "timing and resource tactics" request and are **not** the same as #56–#70 in the
table above. Each one detects, verifies the opening, acts and confirms (`core/tactics/Openings`,
`core/model/FightMemory`). An opening is never treated as guaranteed. Research: `docs/research/timing-tactics.md`.

| # | Name in the list | Catalogue id | Status |
|---|---|---|---|
| 56 | Punish their whiff | `whiff-punish` | tested-unit (sim + unit). Real-client swing capture is in gametest 17 |
| 57 | Land timing (crit/KB) | `land-timing` | tested-unit |
| 58 | Punish gapple | `gapple-punish` | tested-unit |
| 59 | Pearl follow | `pearl-follow` | tested-unit. The landing prediction ignores blocks |
| 60 | Block timing | `block-timing` | tested-unit |
| 61 | Strafe intercept | `strafe-intercept` | tested-unit (heuristic, low confidence) |
| 62 | Cooldown read | `cooldown-read` | tested-unit (estimate) |
| 63 | Shield-disable follow-up | `shield-disable-follow-up` | tested-unit |
| 64 | Totem follow-up | `totem-follow-up` | tested-unit + agent test. Event capture is in gametest 17 |
| 65 | Potion punish | `potion-punish` | tested-unit |
| 66 | Force pearl | `force-pearl` | tested-unit |
| 67 | Force crystal | `force-crystal` | **not implemented**: no detector (mechanic verified only) |
| 68 | Force gapple | `force-gapple` | tested-unit |
| 69 | Force totem | `force-totem` | tested-unit |
| 70 | Force their WC | `force-wc` | **unresolved by the user's choice** (asked 2026-12-14: wind charge or water clutch). Not implemented |

## Other sections of the list (headings only)

- **Specifics:** Density vs Breach split at 7 blocks (`mace-density-breach`, our model uses the probe-verified
  formulas, not a fixed split); elytra dive 50–70° (conflicts with #14's 70–80°); Wind Burst I/II/III ≈ 8/16/24
  blocks (`claim-wind-burst-heights`, unverified); nethpot keeps gapples in the offhand (not implemented).
- **50 gamesense items (easy → impossible):** not mapped individually.
- **Counters per category:** not mapped individually beyond the universal counters above.
- **Mind games 1–15:** feint pearl/axe/crystal, conditioning and anti-conditioning, shield-drop bait (`shield-bait`
  covers *detecting* it), low-HP bait, resource bait, punishing tilt, dead and full feints, stalling, rushing,
  "going left" lie. None of these is implemented as a behaviour of our own.
- **Skill tiers:** spacing, prediction, adaptability, resources, terrain, reaction, decisions, tempo,
  post-fight, hitbox.

## Claims flagged for verification (from the list)

Nether anchor "explodes on placement" (wrong: it explodes when used outside the Nether); "KB on armour" enchant
(does not exist); "water walk" (false as stated); piercing through shields; flash pearl 0.6 s / no knockback; god
bridge 4-tick delay; attribute swap (exploit, out of scope); shield "stealth nerf"; Wind Burst heights; web crit
(webs reset fall distance, so no crit from a web fall); 2026 splash radius; lunge belongs to the spear, not the
trident; 1.8- and Bedrock-only items.

## Third list: clutches (1–95)

*Numbered separately: these numbers clash with the first two lists. Status words: client-tested = unit + real-client game test; unit-tested = unit tests only; implemented, untested = code without a test; mechanic read, not built = the 26.3 source was read but the agent does not do it; not built = nothing yet; not possible = ruled out by the game itself. Counts: unit-tested 45, not built 24, client-tested 15, not possible 10, mechanic read, not built 1 (4 of the not built deliberately). "not possible" = vanilla physics rules it out (e.g. nothing to place on in the void).*

| # | Clutch | Status | Notes |
|---|---|---|---|
| 1 | Single block extension | unit-tested | `block-clutch`: one block outward from the edge (`smallKnockbackNeedsOneBlock`) |
| 2 | Double block extension | client-tested | `block-clutch`: chain of 2. In game test 12c the bot was hit off a sky platform and placed 42,150,0 and 43,150,0, then landed on them |
| 3 | Triple block extension | unit-tested | `block-clutch`: chains up to 4 are planned (`maxChainLimitsHowFarOutTheCatchMayReach`); misses happen in strong knockback right at the edge (catch matrix 34/48) |
| 4 | Quad block extension | unit-tested | `block-clutch`: 4 is the chain limit (`MAX_EDGE_CHAIN`) |
| 5 | Downward block clutch | unit-tested | `block-clutch`: catches below the edge level only where something supports the block (`fallingPastTheEdgeLevelCatchesLowerOnlyIfSomethingSupportsIt`); a block cannot be placed on thin air |
| 6 | Corner block clutch | unit-tested | `block-clutch`: diagonal knockback off a corner (`diagonalKnockbackOffTheCornerIsCaught`) |
| 7 | Block reset | unit-tested | `block-clutch`: still sliding on the floor towards the edge, one block in front stops it (`slidingKnockbackOnTheFloorGetsAWallBeforeTheEdge`) |
| 8 | Moving block clutch | client-tested | `block-clutch`: every catch is planned on the moving fall path, aiming from where the eye will be |
| 9 | Jump block clutch | not built | deliberately jumping off and catching is not built; ordinary jumps never place blocks (`ordinaryJumpsOnTheFloorNeverPlaceBlocks`) |
| 10 | Sneak block clutch | unit-tested | `block-clutch`: after the catch it sneak-bridges back to land (`strandedOnTheCatchBlockItBridgesBackSneaking`) |
| 11 | Water MLG | client-tested | `water-clutch`, game test 9 (and 12: skipped in the Nether) |
| 12 | Downward water | client-tested | same action as #11 (look down, place on the landing block) |
| 13 | Side water | not possible as asked | water placed on a wall side flows down but does not catch a fall that misses it; the downward water clutch (#11) is the working version |
| 14 | Void water | not possible | water needs a block to be placed on; over the void there is none (block clutch #66–69, pearl #70 or elytra #75 instead) |
| 15 | Water knockback cancel | unit-tested | `useKnockbackCancel`: knocked toward an edge with no blocks, empty a water bucket on the floor under the feet (x0.8 drag a tick, about half the distance) (`KnockbackCancelTest#agentEmptiesAWaterBucketInThePath`) |
| 16 | Water destroys web | client-tested | `web-escape-water`, game tests 8 and 13 |
| 17 | Water fire cancel | unit-tested | `extinguish`: on fire with a water bucket, water at the feet looking down (`ImplementedTechniquesTest#agentPutsOutFireWithWaterAtItsFeet`) |
| 18 | Water fall + reposition | not built | the clutch water is picked up again (game test 9); repositioning is not built |
| 19 | Cobweb fall clutch | client-tested | `web-fall-cancel` (new in beta.3), game test 12b (Nether: landed in the web, health 20 -> 20) |
| 20 | Cobweb void clutch | not possible | a web needs a block to be placed on; over the void there is none |
| 21 | Cobweb + block | not built |  |
| 22 | Cobweb + water | not built | water is preferred where it works, the web where it does not; not combined |
| 23 | Cobweb knockback cancel | unit-tested | `useKnockbackCancel`: knocked toward an edge with no blocks, look down and put a web in the cell the body is in (x0.25 motion a tick stops it) (`KnockbackCancelTest#agentStopsAHitTowardTheVoidWithACobweb`) |
| 24 | Boat fall save | client-tested (falls up to ~11 blocks) | `useFallSaves`: boat placed on the floor from 4.45 blocks, then right-clicked to board (riding resets the fall distance) (`FallSaveTest#agentPlacesABoatThenTriesToBoardIt`). Only used when the fall leaves 3 ticks between placing and landing (falls up to ~11 blocks, `boatOnlyWhenThereIsTimeToBoard`): the boat entity reaches the client a tick after the use. Real client, 18 blocks: placed, landed on it the next tick, 14 damage (game test 19f run 1). Run 3 (`62fbe74`, 9 blocks): boarded, 0 damage |
| 25 | Boat void save | not possible | a boat must be placed on a block or fluid (BoatItem ray-casts within 4.5); the void has neither |
| 26 | Boat + sword | not built |  |
| 27 | Boat escape | not built |  |
| 28 | Lava clutch without Fire Resistance | mechanic read, not built | lava halves fall distance each tick and deals 4 per hit; not built (would burn) |
| 29 | Lava clutch with Fire Resistance | not built | would need Fire Resistance and lava on purpose; `allowLava` is off by default and lava is never placed under ourselves |
| 30 | Lava void clutch | not possible | lava needs a block to be placed on |
| 31 | Pearl void save | unit-tested | `useFallSaves`: over the void, an ender pearl is thrown onto the nearest land it can reach (`FallSaveTest#pearlShotFindsAnIslandAcrossTheVoid`, `voidNeedsElytraOrAPearlOntoLand`) |
| 32 | Pearl fall save | client-tested | `useFallSaves`: with nothing better, a pearl straight down: 5 damage instead of 15 (`FallSaveTest#agentThrowsAPearlStraightDownWithNothingElse`; real client game test 19d: health lost 5) |
| 33 | Pearl knockback save | client-tested | knocked off over the void (falling, nothing within 40 blocks below) with pearls: one is thrown back onto the land as soon as the fall starts, lobbing up to -88 degrees once below the platform. The shot is accepted only if the point vanilla teleports to (the pearl's position at the start of the tick it hits) has ground under the whole player box (`FallSaveTest#agentKnockedIntoTheVoidPearlsBackOntoTheLand`, `voidPearlStartsAsSoonAsTheFallDoes`). Game test 19h run 1 (old model): the pearl clipped the platform's side and the player was put back beside the edge. Run 2 (`3532d7a`): back on the platform, one pearl used (game test 19h) |
| 34 | Pearl + block | not built |  |
| 35 | Pearl behind a wall | unit-tested (not wall-specific) | `pearl-escape` throws away from the threat onto safe ground within 6 blocks of height (`ImplementedTechniquesTest#agentPearlsAwayFromACloseThreat`); it does not look for a spot behind a wall |
| 36 | Flash pearl | not built | timing claim unverified (`claim-flash-pearl`) |
| 37 | Wind charge fall save | client-tested | `useFallSaves`: a wind charge at the floor in the narrow window where it explodes before the landing (`FallSaveTest#agentThrowsAWindChargeInTheWindow`); real client game test 19e, 21 blocks: 0 damage. The window is narrow: it is not hit on every fall height |
| 38 | Wind charge knockback save | not built | only possible while still over the floor: a wind charge on the floor ahead bursts and pushes back. Over the void there is nothing for it to burst on (it explodes only on a hit), and the only surfaces in reach are on the land side, so the burst pushes further out. Not built; onto ground below, the wind charge fall save (#37) applies |
| 39 | Wind charge void save | not possible | a wind charge explodes on a block or entity; over the void there is nothing in reach |
| 40 | Wind charge + elytra | not built |  |
| 41 | Totem at 1 HP | unit-tested | `totem-offhand` |
| 42 | Totem / gapple swap | unit-tested | after a pop the next totem is swapped to the offhand on the first tick, then a golden apple is eaten (tick 8) (`ImplementedTechniquesTest#afterATotemPopTheNextTotemGoesToTheOffhandThenAGapple`) |
| 43 | Gapple at 1 HP | unit-tested | `gapple-timing` |
| 44 | Splash heal at 1 HP | client-tested | `splash-heal-self`, game test 10 |
| 45 | Shield at 1 HP | unit-tested | `shield-block` |
| 46 | Shield + pearl | unit-tested | pearl escape with a shield in the offhand: shield up (sword in hand) while turning away, pearl selected and thrown once aimed; never holds use with the pearl in hand, which would throw it (`ImplementedTechniquesTest#shieldStaysUpWhileTurningThenThePearlIsThrown`) |
| 47 | Strafe at 1 HP | unit-tested | `strafing` (`useStrafing`): A/D in melee range, none when switched off (`ImplementedTechniquesTest#agentStrafesInMeleeRange`, `strafeCountDependsOnTheToggle`) |
| 48 | S-tap at 1 HP | unit-tested | `s-tap` |
| 49 | Axe disable at 1 HP | unit-tested | `axe-shield-disable` |
| 50 | Crystal at 1 HP | unit-tested | `crystal-damage-simulation` (crystal kit only) |
| 51 | Mace at 1 HP | unit-tested | `mace-smash` |
| 52 | Bow at 1 HP | unit-tested | `bow-lead` (ranged kit only) |
| 53 | TNT at 1 HP | not built |  |
| 54 | Bed at 1 HP | unit-tested | `useBedBombs`: bed bomb where beds explode, only when the explosion model says it is worth it (`UtilityTacticsTest#agentPlacesABedNextToTheFoeThenClicksItInTheNether`); not special-cased for 1 HP |
| 55 | Cobweb at 1 HP | unit-tested | `web-offence` (only with a lava follow-up, see feature audit W) |
| 56 | Water at 1 HP | unit-tested | `water-crit-denial` (`allowWater`): at 6 health or less with the opponent within 3.5 blocks, water at our feet; no crits while they stand in it (`ImplementedTechniquesTest#atLowHealthWaterGoesDownAtTheFeetWithTheOpponentClose`) |
| 57 | Pearl at 1 HP | unit-tested | `pearl-escape`: at 3 health with the opponent 3 blocks away, pearl thrown away from them (`ImplementedTechniquesTest#agentPearlsAwayFromACloseThreat`) |
| 58 | Elytra at 1 HP | unit-tested | the elytra save opens the glide when falling (`useFallSaves`, `FallSaveTest#agentOpensTheElytraWithAFreshJumpPress`); flying away to escape at 1 HP is not built |
| 59 | Boat at 1 HP | not built |  |
| 60 | Crafting table at 1 HP | not built | the list's claim that it interrupts attacks is unverified |
| 61 | TNT clutch | not built (deliberately) | TNT needs flint and steel and has an 80-tick (4 s) fuse; a power-4 blast next to you costs more health than the fall it would save. `allowExplosives` is off by default |
| 62 | Crystal clutch | not built (deliberately) | a crystal (power 6) bursting next to you deals more damage than nearly any fall without Blast Protection; the agent never detonates explosives at its own position |
| 63 | Bed clutch | not built (deliberately) | a bed (power 5) in the Nether/End next to you: same reason as #62. Bed bombs at the opponent are built (`bed-explosion`) |
| 64 | TNT cart clutch | not built (deliberately) | needs rails, a TNT minecart and a trigger; far too slow as a clutch |
| 65 | Explosion + pearl | unit-tested (via #33) | the void pearl save does not care what caused the fall: launched off by an explosion, it pearls back the same way (#33, `FallSaveTest#agentKnockedIntoTheVoidPearlsBackOntoTheLand`) |
| 66 | Void: 1 block | unit-tested | `block-clutch` (as #1) |
| 67 | Void: 2 blocks | client-tested | `block-clutch` (as #2; 12c is a deadly drop, not the void) |
| 68 | Void: 3 blocks | unit-tested | `block-clutch` (as #3) |
| 69 | Void: 4 blocks | unit-tested | `block-clutch` (as #4) |
| 70 | Void: pearl | unit-tested | as #31 |
| 71 | Void: water | not possible | as #14 |
| 72 | Void: cobweb | not possible | as #20 |
| 73 | Void: boat | not possible | as #25 |
| 74 | Void: wind charge | not possible | as #39 |
| 75 | Void: elytra | client-tested | `useFallSaves`: elytra opened with a fresh jump press while falling, also over the void (`FallSaveTest#agentOpensTheElytraWithAFreshJumpPress`); real client game test 19g: 0 damage (over a floor) |
| 76 | Void: hay bale | client-tested (not over the void) | hay bale / slime block placed on the floor under the fall (`FallSaveTest#agentPlacesAHayBaleWhereTheFallEnds`, `slimeIsNotSneakedOnceItIsThere`); real client game tests 19a (hay) and 19b (slime): asserted. Hay is x0.2 damage (`claim-hay-bale`), slime 0. Over the void a hay bale has nothing to sit on |
| 77 | Void: ladder | client-tested (needs a wall) | `useFallSaves`: looking down, click the floor under the landing cell with a ladder; the ladder hangs itself on the wall beside it (`FallSaveTest#agentHangsALadderOnTheWallBesideTheLandingCell`). It saves the fall when the last tick before landing starts inside that cell (`ladderCellY`). Real client run 1 aimed at the wall face and missed (11 damage); game test 19c measures the floor click. A pure void has no wall. Runs 2 and 3: ladder hung, 0 damage |
| 78 | KB: jump reset | unit-tested | `jump-reset` |
| 79 | KB: S-tap | unit-tested | `s-tap` |
| 80 | KB: sneak | not built | false as a knockback reducer (`claim-sneak-kb`) |
| 81 | KB: cobweb | unit-tested | as #23 |
| 82 | KB: water | unit-tested | as #15 |
| 83 | KB: block reset | unit-tested | `block-clutch`: the wall block (as #7) |
| 84 | KB: pearl | unit-tested | knocked out over the void, the pearl-onto-land save (#31) throws back to the nearest land |
| 85 | KB: wind charge | not built | only possible while still over the floor: a wind charge on the floor ahead bursts and pushes back. Over the void there is nothing for it to burst on (it explodes only on a hit), and the only surfaces in reach are on the land side, so the burst pushes further out. Not built; onto ground below, the wind charge fall save (#37) applies |
| 86 | KB: elytra | unit-tested | knocked out over the void, the elytra save (#75) opens the glide |
| 87 | 1v2: isolate | unit-tested | `outnumberedTactics`: with 2+ opponents near, the target is the one that dies first, kept with the usual stickiness (`OutnumberedTest#focusPicksTheOneThatDiesFirst`) |
| 88 | 1v2: pearl split | unit-tested | at critical health with more than one enemy near, ESCAPE (pearl away) beats healing in place (`OutnumberedTest#criticalAndOutnumberedEscapes`) |
| 89 | 1v2: cobweb split | unit-tested | `outnumberedTactics`: a cobweb at the feet of the second opponent as it closes in (1.6-4.2 blocks), same rate limit as offensive webs (`OutnumberedTest#agentWebsTheSecondAsItClosesIn`) |
| 90 | 1v2: TNT split | not built |  |
| 91 | 1v2: crystal split | not built |  |
| 92 | 1v2: elytra split | not built |  |
| 93 | 1v2: bridge pressure | not built |  |
| 94 | 1v2: snowball disrupt | unit-tested | `outnumberedTactics`: snowball the second opponent when it closes in while our hit recharges (`OutnumberedTest#agentSnowballsTheSecondWhileItsHitRecharges`) |
| 95 | 1v2: cornering | unit-tested | `outnumberedTactics`: strafe round the target so it stands between us and the second opponent (`OutnumberedTest#agentStrafesToLineThemUp`); walls/corners are not used |

<!-- ===================================================================================================== -->
## ✍️ Additional techniques I will provide

*Reserved for the user. Add names (with a short description or a source link if the name is ambiguous). Each one
goes through the same process: find sources → catalogue entry with evidence level → code → test → status in the
table above. Ambiguous names are not guessed; they are asked about.*

- (empty)
<!-- ===================================================================================================== -->
