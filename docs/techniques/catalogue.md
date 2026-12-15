# Technique catalogue

Generated from `catalogue.json` by `python3 scripts/techniques.py md`; do not edit by hand.

**Status ladder:** catalogued → researched → mechanic-verified → implemented → tested-unit → tested-client. Only *implemented* and above are features; the JUnit test `TechniqueCatalogTest` checks that the code, unit tests and game-test steps named for those entries exist.

**Sources:** `probe:N` = API probe round N against the 26.3 sources (see `docs/research/api-notes-26.3.md`); https links are pages read during research; `docs/...` points at this repository.

| Status | Entries |
|---|---|
| catalogued | 10 |
| researched | 15 |
| mechanic-verified | 7 |
| implemented | 6 |
| tested-unit | 27 |
| tested-client | 8 |
| **total** | **73** |

## sword-melee

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Full-charge hits (attack cooldown) | tested-client | code / high | Attack only when the attack-strength scale is high: damage is multiplied by 0.2 + 0.8*s^2, and crits and sprint-knockback need s > 0.9. |
| Critical hit (falling hit) | tested-unit | code / high | x1.5 damage when the attacker is falling (fall distance > 0), airborne, not climbing, not in water, not sprinting, with s > 0.9. — Sprinting blocks crits in 26.3; the agent stops sprinting before a crit (critPhase 1). |
| Sprint-crit state | mechanic-verified | code / medium | Keep the crit condition while moving fast: the sprint must be cancelled before the hit because sprinting players cannot crit. — Wiki glossary term; code confirms 'not sprinting' in Player#attack crit check. |
| W-tap (sprint reset) | tested-unit | code / high | Release and re-press forward right after a sprint hit so the next hit is a sprint hit again (extra knockback). — The attacker stops sprinting after a sprint hit (probe 10), so re-sprinting is required for the next knockback bonus. |
| S-tap | tested-unit | code / medium | Briefly walk backwards after hitting to reset sprint and create spacing. — Config: useSTap. Otherwise W-tap. |
| Hit-select | tested-unit | code / medium | Hit with sprint knockback right after the opponent hits you; your own horizontal velocity is cut to 60% when you attack, so the timing decides who wins the trade. — A full-strength sprint hit applies velocity x(0.6,1,0.6) and stops sprinting for the attacker (Player#attack, probe 10); that is the 40% horizontal cut. Config: useHitSelect. |
| Jump-reset | tested-unit | code / medium | Jump at the moment you are hit to reduce the horizontal knockback taken. — Knockback on ground gives up to 0.4 horizontal; a sprint jump adds 0.2 toward the view (LivingEntity#jumpFromGround, probe 11), leaving ~0.2 when facing. Whether the jump lands on the same tick as the knockback on a real server depends on latency; not verified in-game. |
| Combo (let them land) | researched | wiki / medium | Chain hits by letting the opponent land between hits so knockback keeps them in your reach. |
| Outspacing | tested-unit | code / medium | Hit from the edge of the 3-block entity reach so the opponent cannot hit back. — Their readiness is an estimate from their visible weapon attack speed and when they last hit us; missed swings are invisible, so unknown = assume ready. |
| Crit-spam | researched | wiki / medium | Continuous jumping crits. |
| P-crit | researched | wiki / low | Crit while the opponent's vertical knockback lifts them, so your falling hit lands. |
| Half-swing | tested-unit | code / medium | Attack at roughly 84.8-100% cooldown to trade a little damage for tempo. — Damage factor at 0.848 is 0.2+0.8*0.848^2 = 0.775. No crit and no sprint knockback below 0.9. Config: allowHalfSwing. |
| Sweep attack | tested-unit | code / high | Grounded, full-charge, non-sprinting sword hit that also damages nearby entities. |
| Item swap resets attack charge | tested-unit | code / high | Switching the main-hand item resets the attack-strength ticker, so swapping weapons right before a hit loses damage. — 26.3 resets the attack ticker on a main-hand change only if !ItemStack.isSameItem (probe 10). The agent keeps a charged weapon unless the other does > 1.35x. Attribute swapping (mixing attributes within one tick) is out of scope. |
| Attribute swapping *(out-of-scope)* | researched | wiki / medium | Same-tick item swap plus attack that mixes one item's attributes with another's enchantments (MC-28289). — Exploit of a known bug; catalogued only, never automated. |

## axe-shield

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Axe shield disable | tested-unit | code / high | Hit a raised shield with an axe to disable it (5.0 s x disable_cooldown_scale), then switch to the sword for damage. — Verifies the disable from the client-visible shield state before the follow-up. Not yet tested in the client. |
| Shield bait | tested-unit | code / medium | Raise and drop the shield to waste the opponent's axe hit. — Implemented as a counter: the agent ignores baited shields. |
| Shield blocking | tested-unit | code / high | Block frontal melee and projectiles with a raised shield. |
| Claim: shield 'stealth nerf' | researched | code / low | User-list claim of an unannounced shield nerf. 26.3 code shows disable 5.0 s x scale 1.0, block delay 0.25 s, damage threshold 3; nothing found that confirms a nerf. |

## mace

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Stun-slam | tested-unit | code / medium | Disable the shield with an axe, then hit with a mace smash during the stun. — Smash bonus is added after the strength scaling and is not reduced by the low charge after the swap (probe 10). Not tested in a real client. |
| Mace smash | tested-unit | code / high | Falling mace hit (fall distance > 1.5, not gliding): +4 per block up to 3, +2 per block to 8, +1 per block beyond; a hit cancels the fall damage. |
| Density / Breach mace | tested-unit | code / high | Density adds 0.5 x level per fallen block to the smash; Breach lowers armour effectiveness by 15% per level. — Density is in the smash model (MeleeRules.maceBonus with level). Breach is not modelled yet: the exact clamp of armour effectiveness was not verified. |
| Mace fall safety | tested-unit | code / high | While falling with a mace, predict landing time and the opponent's position: smash if it will connect (the hit cancels fall damage), otherwise water-clutch because a miss takes the full fall damage. — Fixes v1.1.0, where a dangerous fall always triggered the clutch and threw the smash away. Fall damage is estimated as ceil(fall - 3) before armour. |
| Claim: Wind Burst launch heights | catalogued | unresolved / none | Name from the user's technique list; meaning and 26.3 mechanics not yet researched. — Exact heights per level not measured. |
| Anti-mace (dodge or block a smash) | tested-client | in-game / medium | Predict an incoming smash from an opponent falling with a mace above us; run out of reach if there is time and a safe direction, otherwise raise the shield toward the attacker. — mace_smash is not in #bypasses_shield per the 26.3 tag provider read so far; which other tags hold MACE_SMASH is not fully confirmed (probe 11 returned nothing for that query). Config: antiMace. Real client (CI ee048e0, scenario 14): husk with a mace dropped 19 blocks, 2 blocks to the side; decision "smash in ~16 t (fall ~17.3, +31 dmg): dodge 2.9 blocks"; separation 3.13 blocks at landing, health 20/20. |

## crystal-anchor

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| D-tap *(ambiguous)* | researched | community / low | Ambiguous community term. Meanings: Crystal PvP: W-tap followed by two crystals placed and broken in quick succession; Generic: double-tapping a movement key (e.g. W to sprint) — Do not implement until the user confirms which meaning they mean. |
| Crystal placement with damage simulation | tested-unit | code / high | Place and break end crystals only where the simulated explosion (power 6) hurts the opponent more than yourself. — Explosion exposure is sampled with rays; only the strongest explosion per tick counts. |
| Respawn anchor explosion | tested-unit | code / high | Charge with glowstone and use outside the Nether: power-5 explosion with fire. |
| Claim: anchors explode when placed in the Nether | researched | code / high | False. Anchors work as spawn points where RESPAWN_ANCHOR_WORKS (the Nether) and explode when used elsewhere. |
| Air anchor | researched | wiki / low | Place a second anchor in the air while the first one explodes. |
| Hit crystal | researched | wiki / low | Sword hit followed by a crystal for combined damage. |
| Double-handing | researched | wiki / low | Hold totems in both hands. |

## potions-nethpot

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Splash healing at own feet | tested-client | code / high | Throw a healing splash potion at your own feet when low. |
| Golden apple timing | tested-unit | code / medium | Eat when low and out of the opponent's reach. |
| Pre-fight buffs | implemented | code / medium | Drink or splash Strength / Speed / Fire Resistance before engaging. — No dedicated test yet. |
| Deivi pop | catalogued | unresolved / none | Name from the user's technique list; meaning and 26.3 mechanics not yet researched. — Community nethpot term; meaning not confirmed from a source. |
| Claim: 2026 splash radius change | catalogued | unresolved / none | Name from the user's technique list; meaning and 26.3 mechanics not yet researched. — Check 26.x patch notes and ThrownSplashPotion before trusting. |

## bow

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Bow with lead prediction | tested-unit | code / high | Charge and aim ahead of a moving target using vanilla arrow physics. |

## crossbow

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Crossbow shot | implemented | code / medium | Loaded crossbow arrow with a fixed launch speed. — No crossbow-specific test. |

## trident-spear

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Spear Lunge | mechanic-verified | code / medium | Lunge-enchanted spear jab dashes 0.458 x level blocks per tick; costs hunger. — Needs hunger >= 7 (wiki) or 6 (minecraft.net); not usable in water, gliding or riding. |
| Spear hits through cobwebs | mechanic-verified | code / high | Spear attacks use the collider ray, so webs do not block them. — Counter to bubbling. |
| Claim: trident and spear are the same | researched | wiki / high | False: the spear (1.21.11+) is a separate melee item with jab and charge attacks; the trident is thrown or used with Riptide. |

## bed

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Bed explosion | mechanic-verified | code / high | Using a bed outside the Overworld explodes it with power 5. |

## tnt-cart

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| TNT minecart | catalogued | unresolved / none | Name from the user's technique list; meaning and 26.3 mechanics not yet researched. — Placeholder for the user's tnt-cart list items; names to be added. |

## rod

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Fishing rod pull | catalogued | unresolved / none | Name from the user's technique list; meaning and 26.3 mechanics not yet researched. — Placeholder for the user's rod list items; names to be added. |

## elytra

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Elytra mace dive | mechanic-verified | code / medium | Dive with an elytra, stop gliding, then smash. — Smash is impossible while fall-flying (MaceItem check). |
| Elytra escape | catalogued | unresolved / none | Name from the user's technique list; meaning and 26.3 mechanics not yet researched. — Placeholder for the user's elytra list items; names to be added. |

## cobweb

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Cobweb escape with water flow | tested-client | code / high | Place water above or beside the web; flowing water destroys blocks tagged washed_away_by_fluids (includes cobweb). Verify the web is gone, then pick the water up. — A bucket cannot put water INTO the web (forceSolidOn); the source must go in a neighbouring air cell. Client gametest '8 cobweb with water bucket and shears' added; tested-client only once CI passes. CI run 49414218373 (real client): web washed away 8 ticks after the water, water picked up again. |
| Cut cobweb (shears / sword) | tested-client | code / high | Break the web: shears or sword in 0.4 s; 5x slower in the air; the sword loses durability. — CI run 49414218373 (real client): shears cut the web after 11 ticks; the decision line lists the compared options. |
| Walk out of a cobweb | tested-unit | code / medium | Walk to the nearest free side at web speed (x0.25). |
| Cobweb at the opponent's feet | tested-unit | code / medium | Place a web at the opponent's predicted feet, also as a combo breaker. — Not yet tested in the client. |
| Bubbling | researched | wiki / medium | Place two webs on yourself (feet and head) as protection. |
| Web cancels fall damage | mechanic-verified | code / high | Entering a web resets fall distance (makeStuckInBlock; cobweb is in fall_damage_resetting). |
| Claim: crits from inside a web | researched | code / medium | A web resets fall distance every tick, and crits need fall distance > 0, so a player stuck in a web should not crit; not yet tested in game. |
| Lava destroys webs | mechanic-verified | code / medium | Flowing lava also destroys washed_away_by_fluids blocks, including webs. — Same FlowingFluid code path; not tested in game. |
| Head web | catalogued | unresolved / none | Name from the user's technique list; meaning and 26.3 mechanics not yet researched. — Community term from the user list. |

## ender-pearl

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Ender pearl away from a threat | implemented | code / medium | Throw a pearl away from a close threat onto safe ground. — No closed-loop test yet. |
| Claim: flash pearl '0.6 s' | catalogued | unresolved / none | Name from the user's technique list; meaning and 26.3 mechanics not yet researched. — Timing claim not checked. |
| Pearl combo *(out-of-scope)* | researched | wiki / low | Bedrock Edition technique. |

## wind-charge

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Wind-charge self-launch | implemented | code / medium | Use a wind charge at your own feet to launch upward (knockback x1.22 for the user), usually to set up a mace smash. — No dedicated test yet. |
| Alien wind charge | catalogued | unresolved / none | Name from the user's technique list; meaning and 26.3 mechanics not yet researched. — Only TikTok / Bedrock mentions found; low confidence. |

## fluids

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Drain hostile water / lava | tested-client | code / medium | Notice fluid sources someone else placed (cell seen empty, now a source, not ours, not a pool) and pick them up with an empty bucket: lava within 3 blocks first, water when we have none or it is next to the opponent. The stolen water is then used for the cobweb escape. — Pickup verified: source gone and filled bucket gained. Client gametest '13 stolen water washes a web' added; tested-client only once CI passes. CI run 49414218373 (real client): opponent water at 0,99,-2 drained and verified, then used to wash the web away, 36 ticks in total. |
| Water bucket clutch | tested-client | in-game / high | Place water just before landing to cancel fall damage, then pick it up. |
| Lava at the opponent's feet | tested-client | in-game / high | Lava at the predicted feet at a safe distance, retrieved later. |
| Extinguish with water | implemented | code / medium | Water at the feet while burning. — Not tested yet. |

## movement-bridging

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Hazard-aware pathing | tested-unit | code / high | A* with hazard costs, never through lava or fire. |
| Strafing | implemented | code / medium | Circle-strafe while fighting. |
| Speed bridging | catalogued | unresolved / none | Name from the user's technique list; meaning and 26.3 mechanics not yet researched. — Bridging techniques from the user list (names not preserved here). |

## clicking

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Clicking methods (butterfly, jitter, drag) *(out-of-scope)* | researched | wiki / medium | Physical clicking styles. Damage is capped by the attack cooldown, so higher CPS does not add damage. — Research only, as requested. |

## gamesense

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Totem in offhand | tested-unit | code / high | Keep a totem of undying in the offhand and replace it after it pops. |
| Combo detection and breaker | tested-unit | code / medium | Notice three unanswered hits and break the combo (web, retreat). |
| Goal commitment with hysteresis | tested-unit | code / high | Commit to a goal for a minimum time and switch only for a clear gain. |
| Opponent habit estimates | tested-unit | code / medium | Track how often the current opponent shields, jump-resets, closes in and pearls, with Wilson 95% intervals; estimate when their next full hit is ready from their visible weapon. — Estimates are uncertain by design; shown in the Diagnostics tab with intervals. |

