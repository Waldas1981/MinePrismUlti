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
| 13 | Elytra after wind charge | `wind-charge-launch`, `elytra-placeholder` | implemented (launch) / no elytra |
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
| 45 | Double launch to ~14 blocks | `wind-charge-launch` (single launch) | implemented |
| 46 | WC fall cancel | — | **new**; needs verification |
| 47 | WC + elytra | `elytra-placeholder` | catalogued |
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

<!-- ===================================================================================================== -->
## ✍️ Additional techniques I will provide

*Reserved for the user. Add names (with a short description or a source link if the name is ambiguous). Each one
goes through the same process: find sources → catalogue entry with evidence level → code → test → status in the
table above. Ambiguous names are not guessed; they are asked about.*

- (empty)
<!-- ===================================================================================================== -->
