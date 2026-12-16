# Architecture

MinePrism Ulti has two layers:

```
src/main/java/io/github/waldas1981/mineprism/
├── core/      pure Java 25, no Minecraft or Fabric imports (enforced by scripts/local-core-test.sh)
│   ├── math/        Vec3d, Box, angles, SeededRandom (all randomness is seeded and replayable)
│   ├── model/       Snapshot, SelfView, EntityView, WorldView, ItemDescriptor, TargetTracker
│   ├── blocks/      BlockTraits, BlockKnowledge (curated table + conservative fallback)
│   ├── combat/      MeleeRules, DamageModel, ExplosionModel, Ballistics (26.3 formulas)
│   ├── nav/         PathWorld, AStarPathfinder (budgeted), PathFollower
│   ├── aim/         AimController (bounded, noisy, reaction-delayed rotation)
│   ├── inventory/   ItemRole, ItemClassifier, KitDetector, InventoryPlanner, InventoryExecutor, InventoryOp
│   ├── planner/     Goal, Situation, UtilityPlanner (utility + hysteresis + timeouts)
│   ├── agent/       Agent (tick → ControlIntent), TargetSelector, Movement, ExplosiveTactics
│   ├── config/      AgentConfig (validated, Properties round-trip)
│   └── diag/        DecisionLog (bounded, structured, privacy-safe)
└── client/    Minecraft 26.3 + Fabric API adapter
    ├── MinePrismClient     entrypoint: key mapping, tick/connection/lifecycle events, HUD element
    ├── AgentController     owns the Agent; lifecycle, safety pauses, error → stop
    ├── ConfigStore         config/mineprism-ulti.properties (atomic write)
    ├── perception/         Perception, ClientWorldView, ItemDescriptors, BlockRegistryScan
    ├── control/            AgentInput (ClientInput subclass), ActionApplier
    └── ui/                 ControlScreen (5 tabs), ConfigSlider, StatusHud
```

**Why the split?** All decision logic runs in plain JVM unit tests with fixed seeds, without a
Minecraft runtime. The client layer is a thin, replaceable adapter: when Minecraft renames
something (26.3 renamed `ClickType` to `ContainerInput` and `ResourceLocation` to `Identifier`),
only `client/` changes.

## Tick pipeline

Each client tick, from `ClientTickEvents.START_CLIENT_TICK`, the controller does this:

1. **Safety gate** (`AgentController.onClientTick`):
   - Stopped: make sure inputs are released.
   - No player or world: stop.
   - Singleplayer pause menu: release inputs.
   - Manual movement, attack or mouse input: pause.
   - Multiplayer without confirmation: stop.
   - World identity changed: pause, clear caches, run the block registry scan again.
2. **Perception** (`Perception.capture`): reads only client-visible state into an immutable
   `Snapshot`:
   - **Self:** health, absorption, food and saturation; armour and toughness; effects; inventory
     (each stack as an `ItemDescriptor` built from data components); selected slot; attack ticker;
     item cooldowns; using-item state.
   - **Physics:** position, velocity, on-ground / in-water / in-lava / in-web, fall distance.
   - **Context:** open screen, dimension, creative/spectator, hurt time.
   - **Entities:** within 64 blocks, with kind, box, velocity, health if visible, hurt time,
     equipment and blocking state.
   - **World:** `ClientWorldView` gives cached block traits, line of sight and explosion exposure
     (budgeted to 24 rays per tick), plus respawn-anchor and bed rules for the current dimension.
3. **Decision** (`Agent.tick`), which returns one `ControlIntent`:
   1. If stopped, paused, dead or a screen is open, return `NEUTRAL` (no keys, no actions).
   2. **Target selection** (`TargetSelector`): by configured mode; respects teams; never targets
      itself or (by default) non-player entities.
   3. **Opponent model** (`TargetTracker`): smoothed velocity and acceleration, plus an
      *uncertainty* value from recent prediction error. These are estimates; the UI labels them so.
   4. **Situation** to **utility scores** for 11 goals: IDLE, ENGAGE, CHASE, DISENGAGE, HEAL,
      REPOSITION, ESCAPE, DEFEND, COUNTER, RESTOCK, RECOVER.
      - The current goal gets a hysteresis bonus (0.15) and a minimum commitment time.
      - ESCAPE and RECOVER are emergencies and can pre-empt that commitment.
      - A goal that makes no progress before its timeout is down-weighted (×0.25) for 60 ticks.
      - `mistakeChance` occasionally picks the second-best *safe* goal.
   5. **Goal behaviour.** Each produces movement, an aim point and at most one action:
      - **ENGAGE:** melee with charge gating (`minAttackCharge`, invulnerability frames), crit
        timing, sprint hits and w-tap, strafing, and hitbox aim. Or ranged with gravity- and
        drag-correct lead. With the mace kit, an occasional wind-charge launch. Or explosives when allowed and `ExplosiveTactics` judges the trade worth it.
      - **CHASE:** budgeted A* (`pathNodeBudget`) with partial paths and replanning.
      - **HEAL:** golden or enchanted golden apple, food, healing potions, splash potions thrown down.
      - **DEFEND / COUNTER:** raise the shield; switch to an axe against a raised shield.
      - **ESCAPE:** throw a pearl away from the threat if allowed and off cooldown, otherwise flee by path.
      - **RECOVER:** water clutch when falling, leave lava or fire, cut cobwebs, pick the water back up.
      - **RESTOCK:** an inventory operation through `InventoryPlanner`.
   6. **Aim** (`AimController`): bounded turn speed and acceleration, a target-motion
      feed-forward, reaction delay on target change, and smooth seeded noise that shrinks as the aim
      settles.
   7. **Logging:** every goal switch, attack, inventory operation and abort goes to `DecisionLog`
      with the facts, the plan and the expected value.
4. **Actuation** (`ActionApplier.apply`):
   - Movement goes through an `AgentInput` installed as `LocalPlayer.input`, so vanilla physics
     (sprint rules, sneaking, collisions) apply unchanged.
   - Rotation is set on the player.
   - Held use goes through `keyUse`.
   - Attacks go through `MultiPlayerGameMode.attack` and swing.
   - Inventory goes through `handleContainerInput` on `InventoryMenu`.
   - **Every attack and block interaction is re-checked against the real crosshair ray** (reach,
     blocks in the way) before sending. An intent that would be impossible for a player is dropped.
5. **Failure handling:** any exception stops the agent and releases all inputs in the same tick.

## Inventory transactions

- `InventoryPlanner` computes **one** next operation from a fresh snapshot: select a hotbar slot,
  swap into the hotbar or offhand, quick-move, or a three-click exchange.
- `InventoryExecutor` sends it at human pacing. It *predicts* the resulting inventory and confirms
  the prediction against later snapshots.
- An operation unconfirmed after 12 ticks counts as a failure. After 3 failures there is a
  100-tick back-off (covers desync, plugins blocking clicks and pickups).
- Movement freezes while a click is in flight. Because planning is repeated from real state, a lost
  click causes a re-plan instead of a cascade.

## Block knowledge

`BlockRegistryScan` measures the default state of every registered block once per world join:
collision, full cube, blast resistance, friction, speed and jump factor, fluid, replaceable,
hardness, and the climbable and fire tags. `BlockKnowledge` merges this with a curated table for
blocks whose combat effect isn't visible from those numbers (cobweb, powder snow, sweet berry bush,
magma, etc.; see [research/blocks-and-items.md](research/blocks-and-items.md)). Unknown blocks with
suspicious properties get a **conservative** path cost, so the pathfinder avoids rather than trusts them.

## Lifecycle and safety

| Event | Behaviour |
|---|---|
| Stop button / error / disconnect / client stopping | `stop` → `ActionApplier.release` (keys up, keyboard input restored, using-item released, block breaking stopped) |
| Any screen open (inventory, chat, pause, our panel) | Agent stays RUNNING but outputs `NEUTRAL` |
| Manual movement/jump/attack key | PAUSED (if `pauseOnManualInput`); reason names the key |
| Idle after a manual-input pause | RUNNING again after `autoResumeSeconds` (default 5, 0 = off) without keys, mouse buttons, hotbar change, open screen or > 2°/tick view turning. Sprint/sneak are ignored because toggle mode keeps them down. A user Pause never auto-resumes |
| Sustained mouse look | PAUSED only if `pauseOnMouseLook` (off by default): 20-tick grace after start/resume/screens/respawn, decaying sum of un-commanded rotation must exceed 20° |
| Death | STOPPED (if `stopOnDeath`), otherwise optional auto-respawn |
| World or dimension change | PAUSED, caches cleared, block scan repeated |
| Multiplayer without confirmation | refuses to start / stops |

## Decisions and alternatives considered

- **Utility AI with hysteresis instead of a pure FSM or behaviour tree.** PvP needs continuous
  re-weighing (health, distance, cooldown, resources). Hysteresis and commitment stop the dithering
  that utility systems are known for.
- **Own A* instead of embedding Baritone.** Baritone has a 26.3 branch but is LGPL-3.0, much larger
  than needed, and drives inputs itself. Combat needs short, frequently replanned paths with hazard
  costs from our own block knowledge.
- **No remote LLM.** All decisions are local and deterministic for a given seed. A network model
  could not meet a 50 ms tick budget and would leak game state.
  Doctrine written for LLM prompts is turned into tested code instead. For example, the risk gate
  (`RiskGate`) and the death autopsy (`DeathMemory`) come from the "IMMORTAL" prompt; see
  [research/immortal-prompt-review.md](research/immortal-prompt-review.md).
- **Input injection instead of packets.** The mod drives the same client paths a player uses, so
  vanilla validation (cooldowns, reach, `missTime`, `cannotAttackWithItem`) still applies.
