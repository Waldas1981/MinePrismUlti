# Technique catalogue

Generated from `catalogue.json` by `python3 scripts/techniques.py md`; do not edit by hand.

**Status ladder:** catalogued → researched → mechanic-verified → implemented → tested-unit → tested-client. Only *implemented* and above are features; the JUnit test `TechniqueCatalogTest` checks that the code, unit tests and game-test steps named for those entries exist.

**Sources:** `probe:N` = API probe round N against the 26.3 sources (see `docs/research/api-notes-26.3.md`); https links are pages read during research; `docs/...` points at this repository.

| Status | Entries |
|---|---|
| catalogued | 8 |
| researched | 18 |
| mechanic-verified | 5 |
| implemented | 0 |
| tested-unit | 57 |
| tested-client | 12 |
| **total** | **100** |

## sword-melee

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Full-charge hits (attack cooldown) | tested-client | code / high | Attack only when the attack-strength scale is high: damage is multiplied by 0.2 + 0.8*s^2, and crits and sprint-knockback need s > 0.9. <br>Combos: charged -> strike -> w-tap/s-tap -> strafe while recharging |
| Critical hit (falling hit) | tested-unit | code / high | x1.5 damage when the attacker is falling (fall distance > 0), airborne, not climbing, not in water, not sprinting, with s > 0.9. — Sprinting blocks crits in 26.3; the agent stops sprinting before a crit (critPhase 1). <br>Combos: charged and in reach -> jump -> strike while falling (crit) -> land -> strafe <br>Switch: `useCrits` |
| Sprint-crit state | tested-unit | code / medium | Keep the crit condition while moving fast: the sprint must be cancelled before the hit because sprinting players cannot crit. — Wiki glossary term; code confirms 'not sprinting' in Player#attack crit check. <br>Combos: sprint in -> release forward -> sprint stops -> jump -> falling crit <br>Switch: `useCrits` |
| W-tap (sprint reset) | tested-unit | code / high | Release and re-press forward right after a sprint hit so the next hit is a sprint hit again (extra knockback). — The attacker stops sprinting after a sprint hit (probe 10), so re-sprinting is required for the next knockback bonus. <br>Combos: sprint hit -> release sprint (w-tap) -> re-sprint -> next charged hit <br>Switch: `useSprintHits` |
| S-tap | tested-unit | code / medium | Briefly walk backwards after hitting to reset sprint and create spacing. — Config: useSTap. Otherwise W-tap. <br>Combos: sprint hit -> step back (s-tap) to keep spacing -> re-approach when charged <br>Switch: `useSTap` |
| Hit-select | tested-unit | code / medium | Hit with sprint knockback right after the opponent hits you; your own horizontal velocity is cut to 60% when you attack, so the timing decides who wins the trade. — A full-strength sprint hit applies velocity x(0.6,1,0.6) and stops sprinting for the attacker (Player#attack, probe 10); that is the 40% horizontal cut. Config: useHitSelect. <br>Combos: they approach -> hold the swing until they enter reach -> strike first <br>Switch: `useHitSelect` |
| Jump-reset | tested-unit | code / medium | Jump at the moment you are hit to reduce the horizontal knockback taken. — Knockback on ground gives up to 0.4 horizontal; a sprint jump adds 0.2 toward the view (LivingEntity#jumpFromGround, probe 11), leaving ~0.2 when facing. Whether the jump lands on the same tick as the knockback on a real server depends on latency; not verified in-game. <br>Combos: we are hit -> jump on the hurt tick to reduce knockback -> counter-hit <br>Switch: `useJumpReset` |
| Combo (let them land) | researched | wiki / medium | Chain hits by letting the opponent land between hits so knockback keeps them in your reach. |
| Outspacing | tested-unit | code / medium | Hit from the edge of the 3-block entity reach so the opponent cannot hit back. — Their readiness is an estimate from their visible weapon attack speed and when they last hit us; missed swings are invisible, so unknown = assume ready. <br>Combos: their weapon recharging (estimate) -> step in -> strike -> step out |
| Crit-spam | tested-unit | code / high | Jump again as soon as you land so each charged hit lands while falling (crit x1.5); the attack cooldown still caps the damage rate. — Off by default: jumping slows the approach and makes you easier to hit-select. <br>Combos: crit-spam -> hit at full charge while falling <br>Switch: `critSpam` |
| P-crit | researched | wiki / low | Crit while the opponent's vertical knockback lifts them, so your falling hit lands. |
| Half-swing | tested-unit | code / medium | Attack at roughly 84.8-100% cooldown to trade a little damage for tempo. — Damage factor at 0.848 is 0.2+0.8*0.848^2 = 0.775. No crit and no sprint knockback below 0.9. Config: allowHalfSwing. <br>Combos: low on time in the trade -> partial-charge swing only when allowed -> back to full charge <br>Switch: `allowHalfSwing` |
| Sweep attack | tested-unit | code / high | Grounded, full-charge, non-sprinting sword hit that also damages nearby entities. <br>Combos: several enemies within 3 blocks -> grounded charged sword hit sweeps |
| Item swap resets attack charge | tested-unit | code / high | Switching the main-hand item resets the attack-strength ticker, so swapping weapons right before a hit loses damage. — 26.3 resets the attack ticker on a main-hand change only if !ItemStack.isSameItem (probe 10). The agent keeps a charged weapon unless the other does > 1.35x. Attribute swapping (mixing attributes within one tick) is out of scope. <br>Combos: shield up -> swap to axe -> disable -> swap to sword (cooldown resets on swap) <br>Switch: `allowInventoryMoves` |
| Attribute swapping *(out-of-scope)* | researched | wiki / medium | Same-tick item swap plus attack that mixes one item's attributes with another's enchantments (MC-28289). — Exploit of a known bug; catalogued only, never automated. |
| Hit on landing (#57) | tested-unit | code / medium | When the opponent touches down and we are fully charged and in reach, strike that tick; knockback then lands before a jump reset of theirs. — Crits need the attacker falling; this opening is about the target landing (knockback timing), not a crit guarantee. <br>Combos: they land -> STRIKE_READY (swing on the normal charge threshold instead of hit-selecting) -> w-tap/s-tap after the sprint hit <br>Switch: `technique:land-timing` |
| Opponent cooldown read (#62) | tested-unit | code / low | Estimates when the opponent's next full-strength hit can come from their last observed hit on us or swing and the weapon speed, and presses during the estimated recharge. <br>Combos: their weapon recharging (estimate) -> PRESS -> full-charge hit -> back off when they are ready <br>Switch: `technique:cooldown-read` |

## axe-shield

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Axe shield disable | tested-unit | code / high | Hit a raised shield with an axe to disable it (5.0 s x disable_cooldown_scale), then switch to the sword for damage. — 26.3 code (probe 16): LivingEntity.applyItemBlocking -> Player.blockUsingItem disables the shield whenever a living attacker's blocked, non-projectile hit dealt damage and its weapon has disable_blocking_for_seconds > 0; attack charge does not matter. Fixed 2026-12-14: the agent waited for a full axe charge (about 18 t after the swap) and COUNTER rarely won against ENGAGE's hysteresis, so in DuelSim it disabled 0 shields; it now swings the axe at once inside ENGAGE. Verifies the disable from the client-visible shield state. Not yet tested in the client. <br>Combos: shield held -> axe hit disables it -> shield-disable follow-up with sword |
| Shield bait | tested-unit | code / medium | Raise and drop the shield to waste the opponent's axe hit. — Implemented as a counter: the agent ignores baited shields. <br>Combos: they hold a shield -> stay outside their reach -> they lower it -> press <br>Switch: `shieldBaitGuard` |
| Shield blocking | tested-unit | code / high | Block frontal melee and projectiles with a raised shield. <br>Combos: their charged hit incoming -> raise shield -> lower when they recharge -> counter-hit |
| Claim: shield 'stealth nerf' *(fact check: false)* | researched | code / low | User-list claim of an unannounced shield nerf. 26.3 code shows disable 5.0 s x scale 1.0, block delay 0.25 s, damage threshold 3; nothing found that confirms a nerf. |
| Shield block timing (#60) | tested-unit | code / medium | Reads the opponent's shield: freshly raised (< 5 t, the 0.25 s block delay) -> strike before it protects; held -> bait (stay just outside their reach); just lowered -> press. <br>Combos: shield held -> BAIT (no non-axe swing into it) -> they lower it -> PRESS -> retreat if low (survival goals still win) <br>Switch: `technique:block-timing` |
| Shield-disable follow-up (#63) | tested-unit | code / medium | After the shield-disable sound at their position (BlocksAttacks.disable), switch from axe to the sword and press until they block again or the estimate runs out. — Disabled (sound) vs lowered (no sound) vs broken (off-hand break event 48) are tracked separately. The disable sound is SoundEvents.SHIELD_BREAK (Items.SHIELD BlocksAttacks disableSound, probe 15). Rare in play until the axe fix (probe 16): any damaging axe hit on a raised shield disables it, so the agent no longer waits for a full charge. DuelSim openings matrix (BLOCKER, axe kit, 16 seeds): 16 detected, 16 acted, 12 confirmed. <br>Combos: axe disables shield -> SWITCH_DPS to sword -> PRESS -> back to axe when the shield is up again <br>Switch: `technique:shield-disable-follow-up` |

## mace

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Stun-slam | tested-unit | code / medium | Disable the shield with an axe, then hit with a mace smash during the stun. — Smash bonus is added after the strength scaling and is not reduced by the low charge after the swap (probe 10). Not tested in a real client. <br>Combos: axe disables shield -> mace smash while falling <br>Switch: `useStunSlam` |
| Mace smash | tested-unit | code / high | Falling mace hit (fall distance > 1.5, not gliding): +4 per block up to 3, +2 per block to 8, +1 per block beyond; a hit cancels the fall damage. <br>Combos: wind charge launch -> fall > 1.5 blocks -> mace smash |
| Density / Breach mace | tested-unit | code / high | Density adds 0.5 x level per fallen block to the smash; Breach lowers armour effectiveness by 15% per level. — Density is in the smash model (MeleeRules.maceBonus with level). Breach is not modelled yet: the exact clamp of armour effectiveness was not verified. <br>Combos: high fall -> density/breach mace hit (chosen by damage model) |
| Mace fall safety | tested-unit | code / high | While falling with a mace, predict landing time and the opponent's position: smash if it will connect (the hit cancels fall damage), otherwise water-clutch because a miss takes the full fall damage. — Fixes v1.1.0, where a dangerous fall always triggered the clutch and threw the smash away. Fall damage is estimated as ceil(fall - 3) before armour. <br>Combos: falling with mace -> smash only if it cancels the fall safely, else water clutch |
| Claim: Wind Burst launch heights *(fact check: unverified)* | catalogued | unresolved / none | Name from the user's technique list; meaning and 26.3 mechanics not yet researched. — Exact heights per level not measured. |
| Anti-mace (dodge or block a smash) | tested-client | in-game / medium | Predict an incoming smash from an opponent falling with a mace above us; run out of reach if there is time and a safe direction, otherwise raise the shield toward the attacker. — mace_smash is not in #bypasses_shield per the 26.3 tag provider read so far; which other tags hold MACE_SMASH is not fully confirmed (probe 11 returned nothing for that query). Config: antiMace. Real client (CI ee048e0, scenario 14): husk with a mace dropped 19 blocks, 2 blocks to the side; decision "smash in ~16 t (fall ~17.3, +31 dmg): dodge 2.9 blocks"; separation 3.13 blocks at landing, health 20/20. <br>Combos: opponent airborne with mace above us -> shield or move out -> counter-hit on landing <br>Switch: `antiMace` |

## crystal-anchor

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| D-tap *(ambiguous)* | researched | community / low | Ambiguous community term. Meanings: Crystal PvP: W-tap followed by two crystals placed and broken in quick succession; Generic: double-tapping a movement key (e.g. W to sprint) — Do not implement until the user confirms which meaning they mean. |
| Crystal placement with damage simulation | tested-unit | code / high | Place and break end crystals only where the simulated explosion (power 6) hurts the opponent more than yourself. — Explosion exposure is sampled with rays; only the strongest explosion per tick counts. <br>Combos: valid base near them -> place crystal -> detonate if self-damage acceptable <br>Switch: `allowExplosives` |
| Respawn anchor explosion | tested-unit | code / high | Charge with glowstone and use outside the Nether: power-5 explosion with fire. <br>Combos: outside the Nether -> anchor + glowstone -> detonate when they are closer than us <br>Switch: `allowExplosives` |
| Claim: anchors explode when placed in the Nether *(fact check: false)* | researched | code / high | False. Anchors work as spawn points where RESPAWN_ANCHOR_WORKS (the Nether) and explode when used elsewhere. |
| Air anchor | researched | wiki / low | Place a second anchor in the air while the first one explodes. |
| Hit crystal | researched | wiki / low | Sword hit followed by a crystal for combined damage. |
| Double-handing | tested-unit | code / high | Crystal PvP: with two or more totems hold a totem in the main hand as well as the offhand when an explosion could pop the first one, so the second pops on the next hit. <br>Combos: totem pops -> second totem already in hand -> re-totem offhand <br>Switch: `doubleHandTotems` |
| Force a crystal (#67) | mechanic-verified | code / low | Pressure so the opponent spends an end crystal. Only valid bases (obsidian/bedrock with clear space above) matter. — No detector: the client can see crystals appear but not reliably attribute or count them, and we found no condition under which pressure makes spending one likely. EndCrystalItem fails if any entity is in the 1x2x1 box above the base (probe 14). |

## potions-nethpot

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Splash healing at own feet | tested-client | code / high | Throw a healing splash potion at your own feet when low. <br>Combos: low health -> look down -> splash heal -> re-engage <br>Switch: `allowPotions` |
| Golden apple timing | tested-unit | code / medium | Eat when low and out of the opponent's reach. <br>Combos: mid-low health and safe distance -> eat gapple -> re-engage |
| Pre-fight buffs | tested-unit | code / medium | Drink or splash Strength / Speed / Fire Resistance before engaging. — No dedicated test yet. <br>Combos: no target yet -> drink buffs -> engage <br>Switch: `preFightBuffs` |
| Deivi pop | catalogued | unresolved / none | Name from the user's technique list; meaning and 26.3 mechanics not yet researched. — Community nethpot term; meaning not confirmed from a source. |
| Claim: 2026 splash radius change *(fact check: unverified)* | researched | code / medium | 26.3 code: ThrownSplashPotion takes entities in the potion's box inflated by (4, 2, 4), the long-documented splash area. A 2026 change was not found, but older sources were not compared, so this stays unverified. |
| Gapple punish (#58) | tested-unit | code / high | While the opponent is seen eating a golden apple (synced use flag + apple in hand) for >= 3 ticks, press: they are slowed and not blocking. — A gapple is counted only when eating ends with a visible absorption rise. <br>Combos: they eat -> PRESS -> scan hazards (normal hazard checks keep running) -> respond to their escape (pearl follow if a pearl appears) <br>Switch: `technique:gapple-punish` |
| Potion punish (#65) | tested-unit | code / low | While they drink a potion (use flag + potion visible) or a splash potion appears next to them, press briefly. <br>Combos: potion near them -> PRESS -> reassess health next tick <br>Switch: `technique:potion-punish` |
| Force a gapple (#68) | tested-unit | code / low | At mid health (30-60 % visible) and not eating, press so they spend a golden apple; apples are counted only when observed. <br>Combos: mid health -> PRESS -> they eat (observed) -> gapple punish <br>Switch: `technique:force-gapple` |

## bow

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Bow with lead prediction | tested-unit | code / high | Charge and aim ahead of a moving target using vanilla arrow physics. <br>Combos: target out of melee range -> draw -> lead the shot -> close in |

## crossbow

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Crossbow shot | tested-unit | code / medium | Loaded crossbow arrow with a fixed launch speed. — No crossbow-specific test. <br>Combos: loaded crossbow -> shoot -> switch to melee |

## trident-spear

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Spear Lunge | mechanic-verified | code / medium | Lunge-enchanted spear jab dashes 0.458 x level blocks per tick; costs hunger. — Needs hunger >= 7 (wiki) or 6 (minecraft.net); not usable in water, gliding or riding. |
| Spear hits through cobwebs | mechanic-verified | code / high | Spear attacks use the collider ray, so webs do not block them. — Counter to bubbling. |
| Claim: trident and spear are the same *(fact check: false)* | researched | wiki / high | False: the spear (1.21.11+) is a separate melee item with jab and charge attacks; the trident is thrown or used with Riptide. |
| Trident throw (Loyalty) | tested-unit | code / high | At 8-30 blocks with a Loyalty trident (no Riptide): hold use for the 10-tick throw threshold, aim with the ballistic lead (power 2.5, gravity 0.05, drag 0.99) and release. — Tridents without Loyalty are never thrown (the item would be lost until picked up). Riptide (only works in water/rain, launches the user) is not used. Melee with the trident (8 damage, speed 1.1) goes through normal melee weapon scoring. <br>Combos: chase -> throw -> close in while it returns <br>Switch: `useTridentThrow` |

## bed

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Bed explosion | tested-unit | code / high | Where beds do not work (Nether/End) clicking a bed explodes it with power 5: place a bed beside the target and click it, or click an existing one. — Needs allowExplosives; used only when ExplosiveTactics says the trade is worth it (enemy damage over self damage). <br>Combos: bed placed beside the foe -> click -> follow up while they are knocked back <br>Switch: `useBedBombs` |

## tnt-cart

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| TNT minecart | catalogued | unresolved / none | Name from the user's technique list; meaning and 26.3 mechanics not yet researched. — Placeholder for the user's tnt-cart list items; names to be added. |

## rod

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Fishing rod pull | tested-unit | code / medium | Cast a fishing rod at a target 3-9 blocks away and reel in after the hook lands: the hit gives knockback towards you and resets their sprint, the classic rod-combo opener. — Snowballs/eggs use the same path (useSnowballs, test UtilityTacticsTest#agentThrowsSnowballsWhileClosingIn). <br>Combos: rod -> close in -> first hit while they are slowed <br>Switch: `useRod` |

## elytra

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Elytra mace dive | mechanic-verified | code / medium | Dive with an elytra, stop gliding, then smash. — Smash is impossible while fall-flying (MaceItem check). |
| Elytra save | tested-client | in-game / medium | Open an elytra in the air (fresh jump press while falling) to glide instead of taking fall damage or falling into the void. — Firework boosting is modelled in the physics but not used for travel. Real client (game test 19g, 18-block fall): glide opened, 0 damage. <br>Combos: knocked off -> elytra -> glide back <br>Switch: `useFallSaves` |

## cobweb

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Cobweb escape with water flow | tested-client | code / high | Place water above or beside the web; flowing water destroys blocks tagged washed_away_by_fluids (includes cobweb). Verify the web is gone, then pick the water up. — A bucket cannot put water INTO the web (forceSolidOn); the source must go in a neighbouring air cell. Client gametest '8 cobweb with water bucket and shears' added; tested-client only once CI passes. CI run 49414218373 (real client): web washed away 8 ticks after the water, water picked up again. <br>Combos: stuck in web -> place water -> wait for wash -> pick water up <br>Switch: `waterEscapesWebs` |
| Cut cobweb (shears / sword) | tested-client | code / high | Break the web: shears or sword in 0.4 s; 5x slower in the air; the sword loses durability. — CI run 49414218373 (real client): shears cut the web after 11 ticks; the decision line lists the compared options. <br>Combos: stuck in web without water -> cut with sword/shears -> continue <br>Switch: `allowBlockBreaking` |
| Walk out of a cobweb | tested-unit | code / medium | Walk to the nearest free side at web speed (x0.25). <br>Combos: partly in web -> step out toward free cell |
| Cobweb at the opponent's feet | tested-unit | code / medium | Place a web at the opponent's predicted feet, also as a combo breaker. — Not yet tested in the client. <br>Combos: they approach on the ground -> web at their feet -> hit while slowed <br>Switch: `offensiveWebs` |
| Bubbling | researched | wiki / medium | Place two webs on yourself (feet and head) as protection. |
| Cobweb fall clutch | tested-client | in-game / high | Falling with cobwebs and no usable water (or in the Nether, where water evaporates): look down and place a web on the landing block; entering the web resets fall distance, so the landing does no damage. — Water stays first where it works (it is picked up again; a web leaves you stuck). A real-client game test (12b, Nether) was added; status rises to tested-client only once it passes in CI. <br>Combos: water-clutch (water first where it works); web-escape-cut / web-escape-water after landing |
| Knockback cancel (web / water) | tested-unit | code / medium | Knocked toward an edge with no blocks: look down and put a cobweb in the cell the body is in (motion x0.25 a tick, it stops) or empty a water bucket there (x0.8 a tick, about half the distance). — Building blocks are preferred (block clutch: a wall in the path). User clutch list #15, #23, #81, #82. <br>Combos: hit toward the void -> web at the feet -> step out away from the edge <br>Switch: `useKnockbackCancel` |
| Claim: crits from inside a web *(fact check: false)* | researched | code / medium | A web resets fall distance every tick, and crits need fall distance > 0, so a player stuck in a web should not crit; not yet tested in game. |
| Lava destroys webs | mechanic-verified | code / medium | Flowing lava also destroys washed_away_by_fluids blocks, including webs. — Same FlowingFluid code path; not tested in game. |
| Head web | catalogued | unresolved / none | Name from the user's technique list; meaning and 26.3 mechanics not yet researched. — Community term from the user list. |

## ender-pearl

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Ender pearl away from a threat | tested-unit | code / medium | Throw a pearl away from a close threat onto safe ground. — No closed-loop test yet. With a shield in the offhand it blocks while turning and only then selects and throws the pearl. <br>Combos: low and losing -> pearl away -> heal -> re-engage <br>Switch: `allowPearls` |
| Claim: flash pearl '0.6 s' *(fact check: unverified)* | catalogued | unresolved / none | Name from the user's technique list; meaning and 26.3 mechanics not yet researched. — Timing claim not checked. |
| Pearl combo *(out-of-scope)* | researched | wiki / low | Bedrock Edition technique. |
| Pearl follow (#59) | tested-unit | code / medium | When an ender pearl appears next to the opponent, move toward where it landed (teleport sound) or, until then, a ballistic landing estimate. — The intercept point also steers CHASE (it used to apply only in ENGAGE). The flight prediction ignores blocks; once the landing is observed the opening lasts 10 t, then the normal chase applies. Confirmed = back in reach within 60 t of the landing. DuelSim (PEARLER, 16 seeds): 43/42/13 and 47/44/10 detected/acted/confirmed. <br>Combos: pearl appears near them -> INTERCEPT toward the predicted spot -> switch to the observed landing when the teleport sound arrives -> re-engage <br>Switch: `technique:pearl-follow` |
| Force a pearl (#66) | tested-unit | code / low | When they are low and running and we are healthy, press so they spend a pearl to escape; a pearl is counted only when one is observed. — Confirmation in statistics is a landed hit while pressing, not a pearl (pearls are counted separately when observed). <br>Combos: they flee low -> PRESS -> they pearl (observed) -> pearl follow <br>Switch: `technique:force-pearl` |

## wind-charge

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Wind-charge self-launch | tested-unit | code / high | Use a wind charge at your own feet to launch upward (knockback x1.22 for the user), usually to set up a mace smash. — The charge is selected and the view pitched down first, then used with a jump (a one-tick launch with the mace in hand throws nothing). <br>Combos: wind charge under us -> launch -> mace smash on the way down |
| Alien wind charge | catalogued | unresolved / none | Name from the user's technique list; meaning and 26.3 mechanics not yet researched. — Only TikTok / Bedrock mentions found; low confidence. |

## fluids

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Drain hostile water / lava | tested-client | code / medium | Notice fluid sources someone else placed (cell seen empty, now a source, not ours, not a pool) and pick them up with an empty bucket: lava within 3 blocks first, water when we have none or it is next to the opponent. The stolen water is then used for the cobweb escape. — Pickup verified: source gone and filled bucket gained. Client gametest '13 stolen water washes a web' added; tested-client only once CI passes. CI run 49414218373 (real client): opponent water at 0,99,-2 drained and verified, then used to wash the web away, 36 ticks in total. <br>Combos: enemy water near us -> pick it up -> keep fighting <br>Switch: `drainHostileFluids` |
| Water bucket clutch | tested-client | in-game / high | Place water just before landing to cancel fall damage, then pick it up. <br>Combos: falling dangerously -> water below -> pick up <br>Switch: `allowWater` |
| Lava at the opponent's feet | tested-client | in-game / high | Lava at the predicted feet at a safe distance, retrieved later. <br>Combos: they are slowed -> lava near them -> retrieve bucket later <br>Switch: `offensiveLava` |
| Extinguish with water | tested-unit | code / medium | Water at the feet while burning. — Not tested yet. <br>Combos: on fire -> water -> pick up |
| Water at low health (deny crits) | tested-unit | code / medium | At critical health with the opponent close, empty a water bucket at your feet: a player standing in water cannot land critical hits, and the flow pushes and slows them, buying time to heal or escape. — The no-crit-in-water rule is the critical-hit entry's condition (Player#canCriticalAttack checks isInWater). <br>Combos: water at feet -> golden apple / splash heal; water at feet -> pearl-escape <br>Switch: `allowWater` |
| Claim: lava deals 4 damage per tick *(fact check: partly)* | researched | code / high | Partly. Entity.lavaHurt deals 4.0 lava damage per hit and sets fire for 15 s, but LivingEntity's hurt cooldown limits how often a hit lands, so it is not 4 per tick. Lava also halves fall distance each tick. |

## movement-bridging

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Fall saves (slime/hay, ladder, boat, elytra, wind charge, pearl down, pearl back onto land) | tested-client | in-game / high | The other MLG saves players use when water and webs are not an option: place slime (no damage) or hay (x0.2) on the landing block, hang a ladder on a wall beside the landing cell, place a boat and board it, open an elytra, burst a wind charge at the ground just before landing, or throw a pearl straight down (5 damage instead of the fall). — Real client (CI for 62fbe74): hay, slime, ladder, boat (9 blocks), wind charge and elytra 0 damage; pearl down 5. 19c-g print results and do not fail CI. Pearl back onto land after a knock-off over the void: game test 19h run 2 saved (run 1 missed, see test report 3k). <br>Combos: water-clutch and web-fall-cancel come first where they work <br>Switch: `useFallSaves` |
| Block clutch (edge catch, wall and bridge back) | tested-client | in-game / medium | Knocked off an edge over the void or a deadly drop, place a chain of 1-4 hotbar blocks outward from the edge so the predicted fall path lands on them (or, still sliding on the floor, one block in front as a wall); then sneak-bridge back from the catch island to real land. — Only hotbar blocks are used. Not built: the jump block clutch (deliberately jumping off and placing). <br>Combos: knocked over the edge -> block chain catch -> sneak-bridge back -> re-engage <br>Switch: `useBlockClutch` |
| Hazard-aware pathing | tested-unit | code / high | A* with hazard costs, never through lava or fire. <br>Combos: chase -> path avoiding lava/void/webs |
| Strafing | tested-unit | code / medium | Circle-strafe while fighting. <br>Combos: in melee range -> strafe -> strike when charged <br>Switch: `useStrafing` |
| Speed bridging | catalogued | unresolved / none | Name from the user's technique list; meaning and 26.3 mechanics not yet researched. — Bridging techniques from the user list (names not preserved here). |
| Strafe intercept (#61) | tested-unit | code / low | When the opponent is strafing (sideways speed share >= 0.5), move toward where they will be instead of where they are. <br>Combos: they strafe -> INTERCEPT (our own strafing paused) -> strike in reach -> resume strafing <br>Switch: `technique:strafe-intercept` |
| Claim: hay bale = 1 block less fall *(fact check: false)* | researched | code / high | False. HayBlock.fallOn calls causeFallDamage(fd, 0.2F): fall damage is multiplied by 0.2 (80 % less), not reduced by one block. Honey block is the same (x0.2); slime block x0 unless sneaking; powder snow does no fall damage. — Used by fall-saves; real client game test 19a (18-block fall onto a placed hay bale): lowest health seen 20 -> 20. |
| Claim: sneaking/jumping halves knockback *(fact check: false)* | researched | code / high | False for sneaking: LivingEntity.knockback has no sneak term (power x (1 - knockback resistance); horizontal v/2 - dir x power). Jumping matters only through being airborne: no vertical knockback is added in the air, and your own velocity is halved, which is what jump-reset exploits. |

## clicking

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Clicking methods (butterfly, jitter, drag) *(out-of-scope)* | researched | wiki / medium | Physical clicking styles. Damage is capped by the attack cooldown, so higher CPS does not add damage. — Research only, as requested. |
| Claim: you cannot attack while eating / blocking / drawing *(fact check: true)* | researched | code / high | True for the vanilla client: Minecraft.handleKeybinds discards attack clicks (keyAttack.consumeClick in a loop) while the player is using an item, and continueAttack also needs !isUsingItem. — Client-side input rule; a modified client could differ. |

## gamesense

| Technique | Status | Evidence / confidence | Summary |
|---|---|---|---|
| Totem in offhand | tested-unit | code / high | Keep a totem of undying in the offhand and replace it after it pops. <br>Combos: totem popped -> re-totem off-hand when not in immediate danger <br>Switch: `allowInventoryMoves` |
| Combo detection and breaker | tested-unit | code / medium | Notice three unanswered hits and break the combo (web, retreat). <br>Combos: we land consecutive hits -> keep pressure (combo) -> reset when the combo breaks |
| Goal commitment with hysteresis | tested-unit | code / high | Commit to a goal for a minimum time and switch only for a clear gain. <br>Combos: goal switch only when the new goal clearly wins -> avoids heal/engage loops |
| Opponent habit estimates | tested-unit | code / medium | Track how often the current opponent shields, jump-resets, closes in and pearls, with Wilson 95% intervals; estimate when their next full hit is ready from their visible weapon. — Estimates are uncertain by design; shown in the Diagnostics tab with intervals. <br>Combos: observed shield/jump-reset rates -> adjust baiting and hit timing |
| Whiff punish (#56) | tested-unit | code / medium | After an observed swing of theirs that started beyond reach and did not hurt us within 3 ticks, close in and strike while their weapon recharges. — Other players' swings reach the client as ClientboundSwingAnimationPacket (probe 15); the client hook records main-hand swings only. A swing may be a block placement or item use, so a whiff is only judged for swings that started beyond 3 blocks and did not hurt us. Known false positives: item uses swing the arm too, so in DuelSim a pearl or potion thrown from beyond 3 blocks is also judged a miss (est.). Gametest 17 confirms swing capture in the real 26.3 client. <br>Combos: their swing misses -> close (PRESS) -> strike when charged -> reposition (normal strafing) <br>Switch: `technique:whiff-punish` |
| Totem follow-up (#64) | tested-unit | code / medium | After entity event 35 (totem used) on the opponent, reassess from visible health/absorption and our own health: follow up or reset. <br>Combos: totem pop -> assess -> PRESS if we are healthy and they show little absorption, else RESET (back off) <br>Switch: `technique:totem-follow-up` |
| Force a totem (#69) | tested-unit | code / medium | When a totem is visible in their hand and our expected hit would exceed their visible health, strike as soon as charged: the hit pops a totem rather than kills. <br>Combos: lethal hit with totem visible -> STRIKE_READY -> totem pop (observed) -> totem follow-up <br>Switch: `technique:force-totem` |
| Force their WC (#70) *(ambiguous)* | catalogued | unresolved / none | User-supplied name; 'WC' is ambiguous. Not implemented until the meaning is confirmed. Meanings: wind charge (make them spend a wind charge, 0.5 s cooldown, finite stack); water clutch / water bucket (make them spend their water; a placed water can usually be picked back up, so it may not consume a limited resource) — Asked the user on 2026-12-14; they chose to leave it unresolved. Not implemented and not guessed; status stays catalogued/ambiguous. |
| 1v2 play (focus, line up, disrupt, split) | tested-unit | code / medium | Two or more opponents within 10 blocks: focus the one that dies first, strafe so the target stands between us and the second one, snowball the second while our hit recharges, and at critical health escape (pearl away) before healing; a cobweb at the feet of the second as it closes in (cobweb split). — User clutch list #87, #88, #94, #95. Webbing, TNT, crystal and elytra splits (#89-#93) are not built. <br>Combos: line up -> hit the target -> snowball the second -> back to the target <br>Switch: `outnumberedTactics` |
| Risk gate before engaging | tested-unit | code / medium | Before closing in on an opponent, estimate the worst 3 s of damage (the target and nearby enemies landing full-charge crits at their weapon's rate, after our armour, plus a crystal or primed TNT blast at our feet) and compare it with health + absorption. Go with a 1.5x margin or a won damage race; otherwise put a totem in hand / eat a golden apple first, or hold off when the worst case kills. — From the 'MASTER PROMPT v5.0' doctrine (risk gate, EHP thinking), built deterministically: no remote LLM. See docs/research/immortal-prompt-review.md. <br>Combos: risk gate (prepare) -> pre-fight golden apple; risk gate (prepare) -> totem to offhand <br>Switch: `riskGate` |
| Death autopsy (don't die the same way twice) | tested-unit | code / medium | On death, classify the cause from the last living tick (void, lava/fire, explosion, fall, outnumbered, melee) and remember it for the session; the risk gate becomes stricter for that cause: +0.25 margin per melee death, explosions weigh 1.5x/2x, and after an outnumbered death being short of the margin against two or more enemies is a hold on its own. — From the 'MASTER PROMPT v5.0' doctrine (death autopsy), built deterministically. <br>Combos: death lessons -> risk gate <br>Switch: `deathLessons` |

