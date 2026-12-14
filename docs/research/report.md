# Research report

All accesses were on **2026-12-14** unless noted. Evidence levels used here and in
[api-notes-26.3.md](api-notes-26.3.md):

- **[tested]** observed when running code: CI build, unit tests or the client game test.
- **[code]** read in Minecraft 26.3's decompiled sources or `javap`, or in Fabric API source.
- **[doc]** official documentation or announcement.
- **[wiki]** community wiki, not re-checked in code.
- **[hyp]** hypothesis or assumption; not verified.

## 1. Target platform and toolchain

| Finding | Evidence | Source | Applicability / uncertainty |
|---|---|---|---|
| Minecraft Java 26.3 was released 2026-09-15. Additions: poplar, bouncy shelf mushroom, collision-less cushions, straw bed (breaks in Nether/End), wool/concrete stairs and slabs. An ender pearl teleport now resets momentum. A shield raise takes precedence over hoe/shovel use. Key bindings use physical keys. | [doc] | <https://www.minecraft.net/en-us/article/minecraft-java-edition-26-3> | The pearl-momentum and shield-priority changes are relevant to combat. The new blocks are in `BlockKnowledge` only as hypotheses (`bouncy_shelf_mushroom`) and were not measured in game. |
| Fabric for 26.3 needs Loom ≥ 1.17, Gradle ≥ 9.6.0 and Loader 0.19.5. It uses Mojang names. Fuel/Composting/Strippable and similar registries were removed. GLFW was replaced by SDL3 (use `InputConstants`). Text widgets must call `Minecraft#onTextInputFocusChange`. | [doc] | <https://fabricmc.net/2026/09/15/263.html> | Pins in [../VERSIONS.md](../VERSIONS.md). The mod has no custom text widget; it uses only the vanilla `EditBox`. |
| Fabric API 0.169.4+26.3 builds with Loom 1.19.4, Gradle 9.9.2 and Loader 0.19.3. It provides `KeyMappingHelper`, `ClientTickEvents`, `ClientPlayConnectionEvents`, `ClientLevelEvents`, `HudElementRegistry`/`VanillaHudElements` and the client game-test API. | [code] [tested] | <https://github.com/FabricMC/fabric-api> (tag `0.169.4+26.3`) | All of these compiled. The client game test ran with them. |
| Key mapping: `KeyMapping.Category.register(Identifier)`; `new KeyMapping(name, InputConstants.Type.KEYBOARD, key, category)`; register with `KeyMappingHelper.registerKeyMapping`. The category label key is `key.category.<ns>.<path>`. Screens render in `extractRenderState(GuiGraphicsExtractor, …)`. The HUD uses `HudElementRegistry.attachElementBefore`. | [doc] [code] [tested] | <https://github.com/FabricMC/fabric-docs> (develop/key-mappings, rendering, automatic-testing) | The game test confirmed: key registered, listed in `options.keyMappings`, default `[`, and pressing it opens the panel. |
| 26.3 renames: `ClickType` → `ContainerInput`, `ResourceLocation` → `Identifier`, `Minecraft.screen` → `Minecraft.gui.screen()`. | [code] [tested] | CI probe of `minecraft-merged-26.3` (workflow `api-probe.yml`) | Older Yarn-based examples do not apply. |
| Client game tests on CI: Mesa Vulkan, `eula=true`. OpenGL under Xvfb failed ("Couldn't find matching GLX visual"), and the game fell back to Vulkan on llvmpipe. | [tested] | Build run logs (gametest-report check run) | Rendering on headless CI is software-only, so screenshots are slow but valid. |
| Loom's `ClientProductionRunTask` loads only the main jar plus `productionRuntimeMods`, **not** the gametest source set. So a production-run "client game test" passes without running any test. | [tested] | Build run 49348552761: `mineprism-gametest` was absent from the mod list; the client stopped after 3 s | This repo uses `runClientGameTest` instead and requires a PASSED marker in the log. |

## 2. Combat mechanics (26.3)

The detailed formulas, with [code] tags, are in [api-notes-26.3.md](api-notes-26.3.md). Summary:

| Topic | Key facts | Evidence | Where used |
|---|---|---|---|
| Attack cooldown | Strength scale = clamp((ticker + 0.5) / delay); delay = 20 / attackSpeed. Damage is scaled by 0.2 + 0.8·s². A crit needs scale > 0.9, falling, not on ground or climbing, not in water, not blind, not a passenger. Crit ×1.5. | [code] | `MeleeRules`, `CombatFormulaTest` |
| Base weapon damage | Swords: wood/gold 4, stone/copper 5, iron 6, diamond 7, netherite 8. Axes: wood/gold 7, others 9. | [wiki] <https://minecraft.wiki/w/Melee_attack> | Fallback when components are missing. The live value comes from attributes. |
| Sprint knockback, sweep | Sprint hit adds knockback and stops sprinting; sweep needs a sword, full charge, on ground, not sprinting. | [code] | Agent (w-tap, crit/sprint choice) |
| Shield and axe | A shield blocks only from the front. An axe hit disables it (`WEAPON.disableBlockingForSeconds`); the shield's use cooldown is 5 s (100 ticks). | [code] [wiki] <https://minecraft.wiki/w/Shield> | `DamageModel.shieldBlocks`, COUNTER goal |
| Mace | Smash bonus is piecewise by fall distance (> 1.5 blocks). | [code] | `MeleeRules.maceBonus`, mace kit |
| Damage reduction | Armour/toughness formula, Protection EPF, invulnerability frames (`hurtTime`), absorption. | [code] | `DamageModel`, invulnerability gating |
| Explosions | Exposure-weighted damage, power: crystal 6, anchor/bed 5. Respawn anchors explode outside the Nether; beds explode outside the Overworld. | [code] | `ExplosionModel`, `ExplosiveTactics` self-damage gate |
| Projectiles | Arrow: gravity 0.05 and drag 0.99 per tick, in vanilla tick order. Bow power curve (t² + 2t)/3. Thrown items use gravity 0.03 **[hyp]**. | [code] / [hyp] | `Ballistics`, `BallisticsTest` |
| Cobweb | Drastic slowdown. Sword or shears break it in 0.4 s (the sword loses 2 durability). | [wiki] <https://minecraft.wiki/w/Cobweb> | RECOVER "cut cobweb", path cost |

## 3. Agent architecture

| Option | Assessment | Source | Decision |
|---|---|---|---|
| Utility AI | Score every action on one normalised scale and pick the best. Factors are curves combined multiplicatively. **Inertia/commitment** is needed to stop oscillation. Good at "best guess under incomplete information". | Graham, *An Introduction to Utility Theory*, Game AI Pro ch. 9 — <https://www.gameaipro.com/GameAIPro/GameAIPro_Chapter09_An_Introduction_to_Utility_Theory.pdf> | **Chosen** for goal selection: 11 goals, normalised scores, hysteresis bonus, minimum commitment, timeouts. |
| Finite-state machine | Simple, but transitions multiply as goals and resources are added. | General background, not fetched | Used only for the lifecycle (STOPPED/RUNNING/PAUSED). |
| Behaviour tree | Good for scripted sequences; poor at continuous trade-offs (health vs. damage vs. resources). | General background, not fetched | Each goal behaviour is a small hand-written routine instead. |
| Remote LLM | Excluded by requirement; also far too slow for a 50 ms tick. | — | Not used. |
| Pathfinding | A* over block positions with hazard and fall costs, a node budget and partial paths. | Baritone (LGPL-3.0, studied, no code copied): <https://github.com/cabaletta/baritone> | Own `AStarPathfinder`. Baritone has a `26.3` branch (checked via GitHub API) but was not embedded (see api-notes). |
| Opponent prediction | Constant-velocity / acceleration extrapolation with error-based uncertainty. | General background (alpha-beta style smoothing), not fetched | `TargetTracker`. Outputs are labelled as *estimates*. |
| Humanlike aim | Bounded turn speed and acceleration, reaction delay, low-passed noise. | General background (motor-control style models), not fetched; parameters were not fitted to human data | `AimController`. **It is not claimed to be indistinguishable from a human.** |
| Mineflayer | Node.js protocol bot (MIT, v4.39.1). | <https://github.com/PrismarineJS/mineflayer> | Not a drop-in: it is a separate client, not a Fabric mod. |

## 4. What remains uncertain

- InventoryMenu slot numbers (armour 5–8, main 9–35, hotbar 36–44, offhand 45) are from vanilla
  knowledge **[wiki]**. A unit test checks the mapping, but no real inventory click was exercised
  in the game test.
- Thrown-item gravity 0.03 **[hyp]**. Ranged, pearl and potion behaviour was never run in a game.
- Resolved: `ExplosionModel` measures from the explosion to the entity's **position** (feet).
  This matches 26.3 `ServerExplosion`, which uses `entity.distanceToSqr(this.center)` **[code]**,
  so it is not an open issue.
- The return values of `ThrowableProjectile`/`AbstractThrownPotion.getDefaultGravity()` were not
  captured by the probe (only signatures), so the pearl gravity of 0.03 and potion gravity of 0.05
  remain **[hyp]**.
- Behaviour against real players (latency, server anti-cheat, knockback in multiplayer) is untested.
- 26.3 blocks (bouncy shelf mushroom, cushions, straw bed) are only partially modelled.
