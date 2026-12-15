# Research log: timing and resource tactics (#56–#70), smooth aim

Each entry: question · sources · version · findings · confidence · conflicts · implication for the agent · test.
"probe:N" = the 26.3 sources read by `.github/workflows/api-probe.yml` round N (decompiled, Mojang names).
Nothing here is hidden information: every input is something vanilla already sends to every nearby client.

## What the client can observe (applies to every tactic)

- **Question:** which opponent actions reach a 26.3 client, and through which packet?
- **Sources:** probe:13, probe:14, probe:15 (`ClientPacketListener`, `LivingEntity`, `ClientboundSwingAnimationPacket`, `EntityEvent`, `SoundEvents`, `Items`).
- **Version:** 26.3.
- **Findings:**
  - Swings: `LivingEntity.swing` broadcasts `ClientboundSwingAnimationPacket(entityId, hand, animation)`. The client handles it in `handleSwingAnimation`. The old animate packet only carries wake-up (0), crit (1) and magic crit (2).
  - Totem: entity event 35 (`PROTECTED_FROM_DEATH`). `ClientPacketListener.handleEntityEvent` consumes it (particles plus `TOTEM_USE` sound) and does **not** forward it to the entity, so it can only be seen by hooking the packet listener.
  - Item breaks: entity events 47 and 48, forwarded to the entity.
  - Shield disable: `BlocksAttacks.disable` plays the shield's `disableSound` at the holder. For `Items.SHIELD` that is `SoundEvents.SHIELD_BREAK` (probe 15). The block sound is `SHIELD_BLOCK`.
  - Pearl landing: the owner is teleported and the `PLAYER_TELEPORT` sound plays at the landing spot (probe 12/14). Thrown pearls, potions and wind charges are ordinary entities (`ThrownEnderpearl`, `AbstractThrownPotion`, `WindCharge`).
  - Eating/drinking: the using flag (`DATA_LIVING_ENTITY_FLAGS` bit 1) and the held item are synced.
- **Confidence:** high (read from code). The swing, entity-event and sound paths still need confirmation in a running client (game test 17).
- **Conflicts:** a swing does not say whether it was an attack, a miss, a block placement or an item use. A positioned sound has no source entity, so the client attributes it by distance (2 blocks).
- **Implication:** `client/perception/CombatEvents` + `mixin/ClientPacketListenerMixin` capture these events. `core/model/FightMemory` keeps observed facts separate from estimates, each with confidence and expiry.
- **Test:** `OpeningsTest#factsSeparateObservationsFromEstimates`, `#swingFromAnotherEntityIsIgnored`; gametest "17 combat events from packets".

## #56 Whiff punish
- **Question:** when has the opponent missed, and what can we do about it?
- **Sources:** probe:12 (client `missTime = 10` after a miss; attack strength resets on swing), https://minecraft.wiki/w/Melee_attack
- **Findings:** the server does not tell other players that a swing missed. What we can see is a swing, plus no hurt animation on us afterwards.
- **Confidence:** medium.
- **Conflicts:** an in-reach swing that did not hurt us could have been blocked, or we were invulnerable. Those are not judged as misses.
- **Implication:** a miss is judged only for a swing that started beyond 3.0 blocks with no hurt on us for 3 ticks. The opening lasts 10 ticks, with confidence ≤ 0.85.
- **Test:** `OpeningsTest#whiffIsJudgedOnlyAfterTheSwingMissed`, `#aSwingThatHurtUsIsNotAWhiff`.
- **Observed false positives (DuelSim):** throwing a pearl or potion from beyond 3 blocks swings the arm, so it is judged a miss. Each such whiff is labelled an estimate, and its opening only presses for 10 t.

## #57 Hit on landing
- **Sources:** https://minecraft.wiki/w/Melee_attack
- **Findings:** knockback is applied when the hit lands. A target that just landed cannot have jumped yet in that tick.
- **Confidence:** medium.
- **Conflicts:** crits need the *attacker* falling. This is not a crit rule.
- **Implication:** the opening is valid only on the landing tick and the next, and only when we are fully charged and in reach. It acts as STRIKE_READY (no hit-select hold).
- **Test:** `OpeningsTest#landTimingNeedsLandingChargeAndReach`.

## #58 Gapple punish
- **Sources:** probe:14 (Consumables: default 1.6 s = 32 t; GOLDEN_APPLE uses the default food consumable). https://minecraft.wiki/w/Totem_of_Undying is the comparison for absorption.
- **Findings:** the use duration is server data and can be changed per item. The synced using flag plus the visible apple show that someone is eating, not when they will finish.
- **Confidence:** high for the default, medium for any given server.
- **Implication:** require ≥ 3 ticks of observed use and end at the default consume time or when the flag drops. Count a gapple only when eating ends with a visible absorption rise.
- **Test:** `OpeningsTest#gapplePunishUsesObservedUseDurationAndEnds`.

## #59 Pearl follow
- **Sources:** probe:12, probe:14 (ThrownEnderpearl: teleport + 5 damage, sound at the spot). https://minecraft.wiki/w/Ender_Pearl (1 s cooldown, stack of 16).
- **Findings:** the landing spot is only known when the teleport sound arrives. Before that, a ballistic estimate (gravity 0.03, drag 0.99) ignores blocks.
- **Confidence:** observed landing high; prediction low.
- **Implication:** INTERCEPT toward the estimate (0.45), then toward the observed spot (0.8).
  - There is no fixed window: the opening expires 60 t after the throw, or 10 t after the observed landing. After that they are visible and the normal chase applies.
  - The intercept point steers CHASE as well as ENGAGE.
  - Confirmed = back in melee reach within 60 t of the landing.
  - DuelSim (PEARLER): 10–13 confirmed out of 43–47 detected.
- **Test:** `OpeningsTest#pearlFollowPrefersObservedLandingOverPrediction`.

## #60 Block timing
- **Sources:** probe:12 (BlocksAttacks `blockDelayTicks = round(blockDelaySeconds·20)`), probe:15 (shield 0.25 s), https://minecraft.wiki/w/Shield
- **Findings:** a shield protects only after its block delay (5 t for the vanilla shield).
- **Confidence:** medium (the server can change the component).
- **Implication:** freshly raised → strike; held → bait (do not swing a non-axe into it); lowered → press.
- **Test:** `OpeningsTest#raisedShieldIsBaitedNotHit`.

## #61 Strafe intercept
- **Sources:** our own geometry. No external source.
- **Confidence:** low (heuristic).
- **Implication:** when sideways speed share ≥ 0.5, aim movement at a lead point. Our own strafing pauses while intercepting.
- **Test:** `OpeningsTest#strafeInterceptAndCooldownAndForcePearl`.

## #62 Cooldown read
- **Sources:** https://minecraft.wiki/w/Melee_attack (delay = 20 / attack speed), probe:12.
- **Findings:** the opponent's attack timer is not synced. We only see their swings and their hits on us.
- **Confidence:** low.
- **Implication:** estimate their ready time from the last observed discharge. It is labelled as an estimate.
- **Test:** `OpeningsTest#strafeInterceptAndCooldownAndForcePearl`.

## #63 Shield-disable follow-up
- **Sources:** probe:13 (BlocksAttacks.disable: cooldown = round(base·scale·20), stopUsingItem, disableSound), probe:15 (`SHIELD_BREAK`), probe:16 (when a disable happens), https://minecraft.wiki/w/Shield (5 s).
- **Question 2:** does an under-charged axe hit still disable a shield?
  - **Answer (probe 16, code, high confidence): yes.** Any blocked, non-projectile hit that deals damage disables the shield, provided the attacker is living and its active weapon has `disable_blocking_for_seconds > 0`. Charge does not matter.
  - **Conflict:** none found. The wiki does not discuss charge.
  - **Implication:** the agent no longer waits for a full axe charge. Before, it waited about 18 t after the swap, which missed most shield windows: 0 disables in DuelSim. The swing now happens inside ENGAGE, because the COUNTER goal rarely won against ENGAGE's hysteresis.
  - **Test:** `OpeningsAgentTest#justSwappedAxeStillSwingsAtARaisedShield` (failed before the fix); `SimMatchTest#openingsMatrix` (BLOCKER).
- **Findings:** disabled, lowered and broken are different observable states: a sound, no sound, or entity event 48.
- **Confidence:** medium. The disable time depends on the attacker's weapon, so 100 t is an estimate at 0.7 confidence.
- **Implication:** SWITCH_DPS (axe → sword) and press until they are seen blocking again or the estimate runs out.
- **Test:** `OpeningsTest#shieldDisabledIsDistinctFromLoweredAndBroken`.

## #64 Totem follow-up
- **Sources:** probe:13 (`checkTotemDeathProtection` broadcasts event 35), https://minecraft.wiki/w/Totem_of_Undying (Absorption II 5 s, Regeneration II 45 s, Fire Resistance 40 s).
- **Findings:** after a pop they have absorption and regeneration. Their remaining totems are unknown.
- **Confidence:** medium.
- **Implication:** no assumed 1 HP. Reassess from visible health/absorption and our own health: PRESS or RESET.
- **Test:** `OpeningsTest#totemPopIsReassessedFromVisibleHealth`, `OpeningsAgentTest#totemPopIsObservedAndActedOnWithinOneTick`.

## #65 Potion punish
- **Sources:** https://minecraft.wiki/w/Tutorial:PvP_(Java_Edition)
- **Findings:** there is no universal punish window: a splash heal applies on impact.
- **Confidence:** low.
- **Implication:** while they are drinking, re-check every tick. A splash next to them gives a 6-tick press at confidence 0.45.
- **Test:** `OpeningsTest#potionPunishOnlyNearThemAndBriefly`.

## #66–#69 Resource pressure
- **Findings:** none of the opponent's inventory is visible. A resource counts as spent only when its use is observed (a pearl entity, a totem event, eating that ends with absorption).
- **#67 force crystal:** EndCrystalItem fails if any entity is in the 1×2×1 box above the base (probe 14). Crystals go only on obsidian or bedrock (https://minecraft.wiki/w/End_Crystal). We found no observable condition that makes an opponent likely to spend a crystal, so **there is no detector**. Status: mechanic-verified, not implemented.
- **Confidence:** low (heuristics).
- **Tests:** `OpeningsTest#strafeInterceptAndCooldownAndForcePearl`, `#forceGappleNeedsMidHealthAndOurSafety`, `#forceTotemOnlyWhenTotemVisibleAndHitWouldBeLethal`, `#forceCrystalHasNoDetector`.

## #70 "Force their WC"
- **Status:** unresolved. "WC" could mean *wind charge* or *water clutch / water bucket*. This was not guessed. The user is asked to confirm.
- **If it means a water bucket:** forcing a clutch usually does **not** consume a limited resource, because a placed water source can be picked back up (our own agent does this, gametest 9). Only a missed or unrecoverable placement costs anything.

## Smooth aim
- **Sources:** probe:12/13 (MouseHandler `handleAccumulatedMovement` → `turnPlayer` each frame; Camera uses `getViewYRot(partial)`).
- **Findings:** vanilla turns the view per frame, but the agent decides per tick. Applying the rotation once per tick shows as a jump at 20 Hz.
- **Implication:** `CameraDriver` moves the view every frame along a time-based curve (`FrameAim`), after vanilla's mouse turning. Rotation the driver did not make itself is reported as manual input.
  - Fixed in this round: rotation was not reported while the agent had no look target, which made gametest 5c flaky.
- **Test:** `AimControllerTest`, `AimBenchTest` (no single-frame snap at 30/60/144/240 fps), gametest 5c.
- **Not claimed:** smoothness is not a way around anti-cheat detection, and no claim is made about how it looks to other players.
