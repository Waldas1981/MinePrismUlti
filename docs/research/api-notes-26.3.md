# Minecraft 26.3 API & mechanics notes (verified from CI probe)

These notes summarise facts read from `javap` signatures and the Loom-decompiled
sources of `minecraft-merged-26.3` (Mojang names) produced by the
`api-probe` workflow (`.github/workflows/api-probe.yml`, commit `fcd3c3e`,
access date 2026-12-14). Decompiled Mojang code is **not** stored in this repository;
only paraphrased formulas and signatures are recorded here.

Status legend: **[code]** = read directly in 26.3 decompiled source / javap;
**[wiki]** = from minecraft.wiki, not re-verified in code; **[hyp]** = hypothesis.

## Client API names used by the mod

| Concept | 26.3 name | Status |
|---|---|---|
| Client singleton | `net.minecraft.client.Minecraft#getInstance()`, public fields `player`, `level`, `gameMode`, `options`, `gui`, `hitResult`, `crosshairPickEntity`, `missTime` | [code] |
| Current screen | `minecraft.gui.screen()` / `minecraft.gui.setScreen(Screen)` (screen moved from `Minecraft` to `Gui`) | [code] |
| Movement input | `LocalPlayer.input : ClientInput`; `ClientInput.keyPresses : Input` (record: forward, backward, left, right, jump, shift, sprint); protected `moveVector : Vec2`; `KeyboardInput.tick()` rebuilds both from `Options.keyUp…keySprint` | [code] |
| Sprint | `LocalPlayer.aiStep` sets sprinting when `input.keyPresses.sprint()` and sprint is possible; stops on no forward impulse / horizontal collision | [code] |
| Attack entity | `MultiPlayerGameMode.attack(Player, Entity)` then `player.swing(InteractionHand.MAIN_HAND)`; vanilla `startAttack` also checks `ATTACK_RANGE` component and `cannotAttackWithItem` | [code] |
| Miss | Vanilla miss sets `missTime = 10` (only when `gameMode.hasMissTime()`) and resets the attack ticker | [code] |
| Use item | `MultiPlayerGameMode.useItem(Player, InteractionHand)`, `useItemOn(LocalPlayer, InteractionHand, BlockHitResult)`, `releaseUsingItem(Player)`, `interact(Player, Entity, EntityHitResult, InteractionHand)`; vanilla right-click delay = 4 ticks | [code] |
| Inventory click | `MultiPlayerGameMode.handleContainerInput(containerId, slot, button, ContainerInput, Player)` — **`ClickType` was renamed `ContainerInput`** (`net.minecraft.world.inventory.ContainerInput`, values incl. `PICKUP`, `QUICK_MOVE`, `SWAP`, `QUICK_CRAFT`) | [code] |
| Hotbar selection | `Inventory#getSelectedSlot()/setSelectedSlot(int)`; `MultiPlayerGameMode.tick()` syncs the carried item to the server | [code] |
| Inventory indices | `Inventory`: 0–8 hotbar, 9–35 main, 36–39 armour (feet..head), 40 offhand (`SLOT_OFFHAND`) | [code] |
| `InventoryMenu` | container id 0; constants `ARMOR_SLOT_START`, `INV_SLOT_START`, `USE_ROW_SLOT_START`, `SHIELD_SLOT` (vanilla values 5, 9, 36, 45) | [code: names] [wiki: values] |
| Key mapping | `KeyMapping(String, InputConstants.Type, int, KeyMapping.Category)`; `KeyMapping.Category(Identifier)`; `InputConstants.KEY_LBRACKET` exists | [code] |
| Identifiers | `net.minecraft.resources.Identifier` (was `ResourceLocation`) | [code] |
| Respawn | `LocalPlayer#respawn()` | [code] |
| Close container | `LocalPlayer#closeContainer()` | [code] |
| Entity state | `LivingEntity.hurtTime`, `damageCooldownTime`, `deathTime` public fields; `Entity.fallDistance` (double), `horizontalCollision`, `tickCount`; `getKnownMovement()`, `getDeltaMovement()` | [code] |
| Item components | `DataComponents.BLOCKS_ATTACKS`, `WEAPON`, `DEATH_PROTECTION`, `FOOD`, `CONSUMABLE`, `POTION_CONTENTS` (`alchemy.PotionContents`), `ENCHANTMENTS`, `EQUIPPABLE`, `TOOL`, `CHARGED_PROJECTILES`, `ATTACK_RANGE`, `MINIMUM_ATTACK_CHARGE`, `PIERCING_WEAPON`, `KINETIC_WEAPON`, `DAMAGE`, `MAX_DAMAGE`, `GLIDER`, `USE_COOLDOWN` | [code] |
| Attributes | `Attributes.ATTACK_DAMAGE`, `ATTACK_SPEED`, `ARMOR`, `ARMOR_TOUGHNESS`, `KNOCKBACK_RESISTANCE`, `EXPLOSION_KNOCKBACK_RESISTANCE`, `ENTITY_INTERACTION_RANGE`, `SWEEPING_DAMAGE_RATIO`, `MOVEMENT_SPEED`, `GRAVITY`, `SAFE_FALL_DISTANCE`, `SCALE` | [code] |
| GUI render | `Screen#extractRenderState(GuiGraphicsExtractor, int, int, float)` | [code + fabric-docs] |

## Melee (Player#attack) — [code]

* Attack delay (ticks) = `20 / ATTACK_SPEED`; strength `s = clamp((ticker + 0.5) / delay, 0, 1)`.
  Ticker increments every tick and resets on attack; switching to a *different* main-hand item resets it.
* Base damage = `ATTACK_DAMAGE × (0.2 + 0.8 s²)`; enchantment bonus scaled by `s`.
* "Full strength" = `s > 0.9`.
* Sprint-knockback hit: sprinting + full strength → +0.5 knockback; attacker horizontal velocity ×0.6; sprint cleared.
* Critical: full strength, `fallDistance > 0`, not on ground, not climbing, not in water,
  not blinded (`isMobilityRestricted` = BLINDNESS), not a passenger, target is living, **not sprinting** → ×1.5.
* Sweep: full strength, not crit, not sprint-knockback, on ground, slow horizontal movement
  (`< 2.5 × speed`), main hand in `#swords`; sweep damage `1 + SWEEPING_DAMAGE_RATIO × base`.
* Mace bonus (`MaceItem#getAttackDamageBonus`) when `fallDistance > 1.5` and not gliding:
  `4·d` (d ≤ 3), `12 + 2(d−3)` (d ≤ 8), `22 + (d−8)` beyond; Density adds per block.
* Axe disables blocking via `Weapon.disableBlockingForSeconds` (axe = 5 s), scaled by
  shield `BlocksAttacks.disableCooldownScale`.

## Damage pipeline (LivingEntity#hurtServer) — [code]

* Invulnerability: while `damageCooldownTime > 10`, a new hit only applies if larger than the
  previous (`lastHurt`) and only the difference is dealt; a fresh hit sets `damageCooldownTime = 20`, `hurtTime = 10`.
* Difficulty scaling for players (if source scales): Easy `min(d/2+1, d)`, Hard `×1.5`, Peaceful 0.
* Blocking: `BlocksAttacks.resolveBlockedDamage(source, dmg, angle)`; each `DamageReduction`
  blocks `clamp(base + factor·dmg, 0, dmg)` when the horizontal angle ≤ `horizontal_blocking_angle` (default 90°).
  Blocking only starts after `block_delay_seconds`.
* Armour (`CombatRules.getDamageAfterAbsorb`): `toughness = 2 + T/4`;
  `eff = clamp(A − dmg/toughness, 0.2·A, 20)`; `dmg × (1 − eff/25)`.
* Protection-type enchantments: `getDamageAfterMagicAbsorb`: `dmg × (1 − clamp(epf,0,20)/25)`.
* Knockback: `power × (1 − KB resistance)`; velocity `v/2 − dir·power`; vertical `min(0.4, vy/2 + power)` on ground.
* Totem (`DEATH_PROTECTION` component) in either hand prevents death unless the source bypasses invulnerability.

## Ranged — [code]

* Bow power `p = clamp(((t/20)² + 2(t/20)) / 3, 0, 1)`; arrow speed `3p`; shot fails if `p < 0.1`; crit when `p == 1`.
* Crossbow: arrow speed 3.15, firework 1.6; charge time from enchantments (Quick Charge).
* Arrows: inertia 0.99 in air, 0.6 in water; trident water inertia 0.99. Throwables inertia 0.99.

## Explosions (ServerExplosion) — [code]

* Entities within `2r` of centre are affected; `dist = |eye − centre| / 2r`.
* Exposure = fraction of rays from a grid over the entity AABB to the centre not blocked by colliders.
* Knockback = `(1 − dist) × exposure × multiplier × (1 − EXPLOSION_KNOCKBACK_RESISTANCE)`.
* Damage (`ExplosionDamageCalculator#getEntityDamageAmount`): `i = (1 − dist)·exposure`;
  `damage = (i² + i)/2 · 7 · (2r) + 1`, then armour/Blast Protection/difficulty apply as usual. [code]
* End crystal: any non-explosion damage removes it and causes a power-6 explosion at its feet
  position (no fire). Placement needs obsidian or bedrock below, an empty block above and no entity in
  the 1×2×1 box above. [code]
* Respawn anchor: power 5 explosion with fire when `RESPAWN_ANCHOR_WORKS` environment attribute is false
  (vanilla: everywhere except the Nether); max 4 charges, charged with glowstone. [code]
* Beds: power 5 explosion with fire when the `BED_RULE` environment attribute forbids sleeping (vanilla:
  Nether/End). [code]

## Projectile physics — [code] unless marked

* `Projectile#shoot`: velocity = normalised direction + triangular noise (σ-like width `0.0172275 × uncertainty`)
  per axis, scaled by power. `shootFromRotation` adds the shooter's known movement (vertical only when airborne).
* Arrow / trident tick: `pos += v`; then `v ×= 0.99` (air) or water inertia (arrow 0.6, trident 0.99); then
  `v.y −= 0.05` (`getDefaultGravity`).
* Powers: bow `3·p`, crossbow arrow 3.15 / firework 1.6, trident 2.5 (≥10 ticks of use), ender pearl 1.5,
  snowball/egg 1.5, splash/lingering potion **0.5 with a −20° pitch offset** [code, probe round 4:
  `spawnProjectileFromRotation(..., -20F, 0.5F, 1.0F)`]. Thrown potion gravity 0.05, splash radius 4.0 [code, probe round 3].
* Thrown items (`ThrowableProjectile`): inertia 0.99; gravity 0.03 [hyp: source not found in probe].
* Arrow base damage 2.0 (Power modifies it); impact damage `ceil(speed × baseDamage)`; crit arrows add `rand(0 .. damage/2 + 1)`. [code]

## Movement — [code]

* Jump power 0.42; sprint modifier +30 % movement speed (ADD_MULTIPLIED_TOTAL); horizontal air drag 0.91,
  vertical 0.98; ground friction `slipperiness × 0.91`; ground acceleration scaled by `0.21600002 / f³`.
* Cobweb: `makeStuckInBlock` with multiplier (0.25, 0.05, 0.25), Weaving (0.5, 0.25, 0.5).
* Cobweb block properties: `forceSolidOn`, not replaceable, so a **bucket cannot place a fluid into a cobweb**
  (`canBeReplaced(state, fluid)` = `replaceable || !isSolid()`) [code, probe round 4].
* **Correction (probe rounds 7 and 9):** v1.0/1.1 concluded from the above that water cannot clear webs. That
  was wrong. *Flowing* fluid uses a different check: `FlowingFluid#canHoldAnyFluid(state)` =
  `block instanceof LiquidBlockContainer || state.is(BlockTags.WASHED_AWAY_BY_FLUIDS)`, and the flow enters a cell
  when that holds and `canPassThroughWall` (collision shapes) allows it. `VanillaBlockTagsProvider` puts
  **`COBWEB` (and snow, fire, torches, rails, buttons, carpets, …) in `WASHED_AWAY_BY_FLUIDS`**;
  `WaterFluid#beforeDestroyingBlock` drops the block's resources. So water placed in the air cell above a web
  (or beside it on the ground) flows in and destroys it. 1.2 escapes webs this way (see the cobweb section).
* Entering a web calls `makeStuckInBlock`, which resets fall distance; `cobweb` is also in
  `FALL_DAMAGE_RESETTING` [code, probe round 8].

## Fluids and buckets (1.1.0) — [code, probe rounds 3–4]

* Empty bucket: view raycast with `ClipContext.Fluid.SOURCE_ONLY`, so it only picks up sources.
  Filled bucket: block raycast (fluids ignored). It places into `hit.relative(face)` unless the hit block is
  a liquid container, and doesn't override `useOn`, so the item is used through `useItem`.
* `FluidState.isSource()`, `BlockState.canBeReplaced(Fluid)` exist. `Minecraft.getFps()` exists.
* Water evaporates where the environment attribute `EnvironmentAttributes.WATER_EVAPORATES` is true (the
  Nether): the bucket is emptied without placing water.
* Shield disable: the attacking weapon's `disable_blocking_for_seconds` component (default 0) sets the duration;
  ticks = round(seconds × scale × 20). The axe's value was **not** read from code (wiki: 5 s); the agent
  verifies the disable by observation instead of assuming it.
* **When** a shield is disabled (probe 16): `LivingEntity.applyItemBlocking` calls `blockUsingItem` if
  `damageBlocked > 0`, the source is not a projectile and the direct entity is a `LivingEntity`. `Player.blockUsingItem`
  then calls `BlocksAttacks.disable(...)` if `attacker.getSecondsToDisableBlocking() > 0`. That value is the
  weapon's `Weapon.disableBlockingForSeconds`, and only when the weapon item is the attacker's active item
  (`record Weapon(int itemDamagePerAttack, float disableBlockingForSeconds)`; only the Warden overrides it).
  **Attack charge plays no part.** Shields only block after `blockDelayTicks` of use (`getItemBlockingWith`).
  Piercing arrows bypass blocking.
* Key bindings: `KeyMapping.setKey` + `KeyMapping.resetMapping()` is how vanilla's Controls screen rebinds;
  `KeyMapping.click(key)` increments the click count that `consumeClick()` reads.
* Powder snow: multiplier (0.9, 1.5, 0.9); solid only for entities wearing leather boots (from above, not
  descending) or after a fall > 2.5 blocks.

## Mace, melee details, pearls, wind charges, spear (1.2) — [code, probe rounds 6–9]

* **Mace** (`MaceItem`): smash needs fall distance > 1.5 and not fall-flying. Bonus: fd ≤ 3 → 4·fd; ≤ 8 →
  12 + 2·(fd − 3); else 22 + (fd − 8). **Density** adds 0.5 × level × fd (enchantment
  `smash_damage_per_fallen_block`). Nearby-entity knockback (3.5 − d) × 0.7 × (fd > 5 ? 2 : 1) × (1 − KB
  resistance), y 0.7. **Breach**: −0.15 armour effectiveness per level (the exact clamp in the armour formula
  was not read, so the agent does not model Breach yet). A successful smash resets the attacker's fall distance
  (minecraft.wiki/w/Mace), so it lands without fall damage; a miss takes it all. Lunge max level 3.
* **Melee:** switching the main-hand item resets the attack-strength ticker. Delay = 20 / attackSpeed ticks;
  scale = clamp((ticker + 0.5) / delay); damage × (0.2 + 0.8·s²). s > 0.9 is needed for sprint knockback and
  crits. Crit: fall distance > 0, airborne, not climbing, not in water, **not sprinting**, × 1.5.
  `minimum_attack_charge` component gates attacks. `LivingEntity` hurt cooldown 20 ticks (HURT 10).
* **Shields:** axe disable 5.0 s × `disable_cooldown_scale` (1.0 default); block delay 0.25 s; item damage
  threshold 3; damage types tagged `BYPASSES_SHIELD` ignore it.
* **Ender pearl:** shoot power 1.5. The owner is teleported with zero velocity and fall distance reset and takes
  5.0 damage of a type in `IS_FALL`; a hit entity takes 0. **Use cooldowns** (`use_cooldown` component):
  pearl 1.0 s, wind charge 0.5 s, chorus fruit 1.0 s.
* **Wind charge:** power 1.5, spawns at eye height, explosion radius 1.2, knockback × 1.22 for the user.
* **Explosives:** respawn anchor max 4 charges, power 5 with fire, works as a spawn point iff the environment
  attribute `RESPAWN_ANCHOR_WORKS` (Nether) — elsewhere using it explodes; bed explosion power 5. End crystal:
  obsidian or bedrock base, air above, clear 1×2×1 space.
* **Spear:** `PiercingWeapon` traces with `COLLIDER`, so cobwebs (no collision) do not stop it — it hits through
  webs. Kinetic contact cooldown 10 ticks.

## Falls, landing blocks, knockback, trident, spear, client input (1.2.0-beta.3) — [code, probe round 17]

* **Fall damage** (`LivingEntity.calculateFallDamage`): `floor((fd + 1e-6 − safe_fall_distance) × modifier ×
  fall_damage_multiplier)`, safe fall distance 3 by default. `Player.causeFallDamage` returns early when
  `abilities.mayfly`. After an impulse (wind charge etc.) the effective fall distance is capped at
  `currentImpulseImpactPos.y − y` (`isIgnoringFallDamageFromCurrentImpulse`); the impulse methods themselves were not read.
* **Landing blocks** (`fallOn`): hay bale `causeFallDamage(fd, 0.2)`, honey block `(fd, 0.2)` (so honey **reduces**
  by 80 %, it does not negate — `BlockKnowledge` had it wrong before beta.3), slime block `(fd, 0)` unless
  `isSuppressingBounce` (sneaking), powder snow: no fall damage (and solid for entities with fall distance > 2.5),
  bed: the probe query (`fallOn|bounceUp` in `BedBlock`) returned no lines, so the bed's effect is unchecked.
* **Fall-distance resets:** water (`updateFluidInteraction`), entering a cobweb / powder snow (`makeStuckInBlock`),
  climbables while on them (`handleOnClimbable`), riding (`rideTick`), Slow Falling / Levitation. Lava halves fall distance
  each tick. `FALL_DAMAGE_RESETTING` = `#climbable` + sweet berry bush + cobweb; `Entity.move` clips up to 8 blocks
  ahead of fast movement against that tag and water and resets fall distance on a hit, so a fast fall does not
  tunnel past a web or water.
* **Lava:** `lavaHurt` = 4.0 damage per hit and 15 s of fire, subject to the hurt cooldown (so not 4 per tick).
* **Knockback** (`LivingEntity.knockback`): no sneak term. Airborne victims get no added vertical knockback.
* **Trident:** base damage 8, attack speed −2.9 (1.1/s), use duration 72000, throw needs ≥ 10 ticks of use
  (`THROW_THRESHOLD_TIME`), thrown with `spawnProjectileFromRotation(..., 0, 2.5, 1.0)`; it is not thrown when the next
  damage would break it. Riptide only works in water or rain (`use` fails otherwise) and launches the user.
* **Spear:** seven spears (wood … netherite) built with `Item.Properties.spear(material, …)`. Jab = `PiercingWeapon.attack`
  (`getHitEntitiesAlong` with `ClipContext.Block.COLLIDER`, then `swingAndResetAttackStrength`). Charge =
  `KineticWeapon.damageEntities`: damage = base + `floor(relativeSpeed × damage_multiplier)`, where relative speed
  is the attacker's speed along the look direction minus the target's; dismount/knockback/damage each need their own
  `Condition(max_duration_ticks, min_speed, min_relative_speed)`; contact cooldown 10 ticks. The meaning of the nine
  numbers passed to `spear(...)` was not read, so the agent does not model the charge yet.
* **AttackRange** component: min/max reach (default 0/3), hitbox margin 0.3, used by `isInRange`.
* **Splash potion:** effect box = potion box inflated by (4, 2, 4) (`ThrownSplashPotion.onHitAsPotion`).
* **Vanilla client input:** while the player is using an item, `Minecraft.handleKeybinds` drains attack clicks without
  attacking, and `continueAttack` requires `!isUsingItem()`. Hold-attack does not repeat for items with
  `PIERCING_WEAPON` (spears).

## Wind charges, explosions, boats, pearls, rods, elytra, TNT, beds, ladders, crystals (1.2.0-beta.3) — [code, probe round 18]

All read from the deobfuscated 26.3 sources (genSources) in the *API probe* run on commit `8e1c1bd`.
Two requests returned "source not found": `SpearItem` and `PowderSnowBucketItem` (wrong class names; not used).

* **Wind charge (player):** `WindChargeItem.PROJECTILE_SHOOT_POWER = 1.5`. The charge spawns at the player's
  feet x/z and eye y. On hitting an entity it deals 1.0 damage, then explodes. On hitting a block it explodes
  0.25 blocks out from the face it hit. `WindCharge.explode` uses radius **1.2** with a
  `SimpleExplosionDamageCalculator(explodesBlocks=true, damagesEntities=false, knockback 1.22)` and
  `ExplosionInteraction.TRIGGER`. Wind charges cannot hit end crystals or other wind charges.
  `AbstractWindCharge.JUMP_SCALE = 0.25`.
* **Explosion knockback (`ServerExplosion.hurtEntities`):** `dist = |eye − centre| / (2·radius)` (for TNT the
  entity position is used, not the eye). Entities with `dist > 1` are skipped. Knockback =
  `normalize(eye − centre) · (1 − dist) · exposure · multiplier · (1 − EXPLOSION_KNOCKBACK_RESISTANCE)`, applied
  with `pushFromExplosion`. For a wind charge (radius 1.2) the reach is 2.4 blocks from the centre to the
  **eye**, and the multiplier is 1.22. So a charge exploding at the feet (eye 1.62 away) gives at most
  `(1 − 1.62/2.4) · 1.22 ≈ 0.40` blocks/tick. This is a model value, not a measured jump height. The often-quoted
  "~7 blocks" does not follow from this formula and remains unverified.
* **Wind-charge fall damage:** `ServerPlayer` calls `setIgnoreFallDamageFromCurrentImpulse(true, …)` when the
  explosion came from a wind charge. A mace smash does the same (`MaceItem` line 55). An ender-pearl teleport
  calls `resetCurrentImpulseContext()`, so a pearl clears the wind-charge fall protection.
* **Alien wind charge (pearl then wind charge):** the teleport uses `Vec3.ZERO` delta and `Relative.ROTATION`,
  so a pearl sets the player's velocity to zero on landing. Nothing in the pearl code adds height. Any
  extra height can only come from where the pearl lands (it teleports to the pearl's **old position**, the
  tick before impact) followed by the normal wind-charge impulse. The user's "~1.5× height" is **not**
  supported by the code read so far. It is treated as unverified, and the agent sequence is built only as
  "pearl up, then wind charge at the feet once teleported".
* **Ender pearl:** on hitting an entity it deals 0 damage (`hurt(thrown, 0)`). On teleport it calls
  `resetFallDistance()`, then `resetCurrentImpulseContext()`, then `hurtServer(enderPearl, 5.0)`.
  `EnderpearlItem.PROJECTILE_SHOOT_POWER = 1.5`. There is a 5 % endermite chance.
* **Boats:** `AbstractBoat.checkFallDamage` resets the boat's fall distance on the ground. A passenger is
  handled by `rideTick`, which resets the player's fall distance (probe 17). `canAddPassenger`: at most 2, and not
  while the boat's eye is in water. `interact` mounts unless the player is sneaking (`isSecondaryUseActive`) or
  `outOfControlTicks ≥ 60`. `BoatItem.use` ray-casts with `ClipContext.Fluid.ANY` and fails if the boat box
  collides (`noCollision`). It is placed with the player's yaw.
* **Fishing rod:** the hook has gravity 0.03 and inertia 0.92. On hitting an entity it hooks that entity, and
  `retrieve` then pulls by `(owner − hook) · 0.1`. Rod damage is 5 for an entity and 3 for an item. The hook
  stops if the rod is not in either hand or the owner is more than 32 blocks away (`distanceToSqr > 1024`).
* **Snowball:** `hurt(thrown, 0)` on a player (3 on a blaze). Whether a 0-damage hit knocks a player back
  depends on `LivingEntity.hurtServer`; not yet read.
* **Elytra:** `Player.tryToStartFallFlying` requires not already gliding, `canGlide()` and not in a liquid.
  `canGlide` requires: not on the ground, not a passenger, no Levitation, and a `GLIDER` item in its
  `Equippable` slot whose next damage will not break it. `LocalPlayer` starts gliding on a **fresh** jump
  press in the air (`!wasJumping`, not on a climbable). Glide physics: lift `cos²(pitch)`, gravity
  `g·(−1 + 0.75·lift)`, drag `(0.99, 0.98, 0.99)`. Wall collision damage = `Δhorizontal·10 − 3`. Durability
  costs 1 every 20 ticks of gliding.
* **Firework rocket:** `use` while gliding attaches the rocket. Each tick it sets velocity
  `v + look·0.1 + (look·1.5 − v)·0.5`. Its lifetime is `10·flight + rand(6) + rand(7)` ticks. Rockets with
  explosions deal `5 + 2·n` to the holder. `useOn` (clicking a block) is **refused while gliding**.
* **TNT:** a primed fuse lasts 80 ticks with power 4.0. Clicking TNT with flint and steel or a fire charge
  primes it (`TntBlock.useItemOn`). A fire arrow or projectile on fire also primes it.
* **TNT minecart:** power `4 + rand·1.5·min(speed, 5)`. It explodes on a horizontal collision when
  `speed² ≥ 0.01`, on a fall of 3 or more, or when hit by a burning arrow. On an activator rail it primes an
  80-tick fuse. When destroyed by fire or explosion damage it gets a random fuse of 0–38 ticks.
* **Bed:** using a bed where the bed rule forbids sleep explodes it at the bed's centre with power 5 and
  fire (`ExplosionInteraction.BLOCK`). This is `destroyOnUse`, decided by the `BED_RULE` environment attribute.
* **Respawn anchor:** it explodes when used with charge > 0 where `RESPAWN_ANCHOR_WORKS` is false: power 5,
  with fire. Water next to it or above it suppresses block damage (custom resistance), but not the entity
  damage.
* **End crystal:** any non-explosion damage removes it and explodes it with power 6. The item only places
  on obsidian or bedrock and needs the block above to be empty.
* **Ladder:** it survives only on a face that is sturdy in its direction. Placement picks the first horizontal
  look direction that can survive. Clicking the side of a wall while looking at it works.
* **Scaffolding:** survives while its distance is under 7. Its collision is empty for placement checks.
* **Block placing:** `BlockItem.place` fails unless `canPlace` holds (the clicked block can be replaced, or
  the cell beyond it can) **and** `isUnobstructed(state, pos, placementContext(player))`. So a block cannot
  be placed into a cell that the player's own box overlaps. `EdgeClutch.intersectsBox` models this.
* **Client right-click cadence:** `startUseItem` sets `rightClickDelay = 4`, and holding the use key repeats
  only when `rightClickDelay == 0`. Separate fresh clicks (`consumeClick`) are each processed in the same
  tick. While an item is in use, attack, use and pick clicks are drained.
* **Totem:** `checkTotemDeathProtection` returns false for `BYPASSES_INVULNERABILITY` sources (void).
  Otherwise it consumes the first `DEATH_PROTECTION` item, checking the **main hand first, then the off
  hand**, and sets health to 1.0.

## Compile-time verification of the Minecraft-facing layer — [compile]

Every class in `src/main/java/io/github/waldas1981/mineprism/client/` and the game test in
`src/gametest/java/` **compiled against `minecraft-merged-26.3` and Fabric API 0.169.4+26.3**
in GitHub Actions (first green run: *Build* run 49348552761 at commit `c8ad9d1`, 2026-12-14). The
only diagnostics were deprecation warnings (`Block#builtInRegistryHolder()`, `Holder#is(Holder)`).
So each method or field the mod uses exists with the signature the mod assumes. Some examples:
`LocalPlayer.input` (assignable), `KeyboardInput(Options)`, `Minecraft.missTime`,
`Player#cannotAttackWithItem(ItemStack,int)`, `Inventory#setSelectedSlot`,
`MultiPlayerGameMode#handleContainerInput`, `CycleButton.builder/onOffBuilder`,
`Screen(Component)`, `HudElementRegistry.attachElementBefore`, `KeyMappingHelper.getBoundKeyOf`
and `LocalPlayer#respawn()`.

Compiling does **not** check behaviour or constant values. These were also exercised at runtime in
the client game test (see `docs/test-report.md`): key registration with the `[` default; the screen
opening; installing and releasing the input; a real melee hit through
`MultiPlayerGameMode#attack`; holding still while the inventory screen is open; death; and leaving
the world. These were **not** exercised at runtime: inventory clicks (`InventoryMenu` slot
numbers 5/9/36/45), ranged weapons, explosives, block placing and breaking, pearls, and potions.

## Projects studied (not used as dependencies)

| Project | License | 26.3 status (checked 2026-12-14 via GitHub API) | Used? |
|---|---|---|---|
| [cabaletta/baritone](https://github.com/cabaletta/baritone) | LGPL-3.0 | Has a `26.3` branch (`gradle.properties`: `minecraft_version=26.3`, `java_version=25`, `fabric_version=0.19.5`, `mod_version=1.20.0`); latest release v1.20.0 (2026-09-23) | No. It is a large pathing and automation framework. Embedding it would bring LGPL obligations and its own input control, which would fight this mod's per-tick intents. Its A* over block costs informed `AStarPathfinder`, but no code was copied. |
| [PrismarineJS/mineflayer](https://github.com/PrismarineJS/mineflayer) | MIT | v4.39.1, a Node.js protocol bot using `minecraft-data` | No. It is a separate headless client, not a Fabric mod, so it cannot drive the player's own 26.3 client. It is a useful reference for bot architecture only. |
