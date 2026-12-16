# Review: "MASTER PROMPT v5.0 — THE IMMORTAL"

The prompt was written as the system prompt for an LLM "brain" (OpenAI-compatible endpoint, temperature 0.7–0.8,
strict JSON output). This page covers three things:

1. Which of the prompt's mechanics claims hold in **Minecraft 26.3**, the version this mod targets.
2. What the mod took from the prompt.
3. Why the prompt is not wired to an LLM.

Sources: [`api-notes-26.3.md`](api-notes-26.3.md) (read from the 26.3 code and probe rounds) and the
[Minecraft Wiki](https://minecraft.wiki).

## 1. Fact check

| Prompt claim | 26.3 | Verdict |
|---|---|---|
| A swing at 84.8 % charge or more counts as full strength, and "half swings" (84.8–99 %) still crit | Damage × (0.2 + 0.8·s²). Crits and sprint knockback need **s > 0.9** (`Player.attack`). | **Wrong for 26.3.** Use > 90 %. The agent's default `minAttackCharge` is 0.92. |
| Mace smash needs a fall of more than 2 blocks | Smash needs fall distance **> 1.5**, and not while fall-flying. Bonus: 4·fd up to 3, then +2 per block up to 8, then +1 per block. Density adds 0.5 × level per block. | **Wrong threshold.** Use 1.5. |
| Crit conditions: falling, airborne, not sprinting, not in water, not climbing | Fall distance > 0, airborne, not climbing, not in water, not sprinting, × 1.5 | Correct. |
| A pearl teleport costs 2.5 hearts | 5.0 damage of an `IS_FALL` type. Fall distance resets. 5 % endermite chance. 1 s cooldown. | Correct. |
| A totem does not save you from the void | `checkTotemDeathProtection` fails for `BYPASSES_INVULNERABILITY` sources. It checks the main hand first, then the off hand. | Correct. |
| Hay bales cut fall damage by 80 % | `causeFallDamage(fd, 0.2)`. Honey blocks are the same. | Correct. |
| Powder snow catches falls (solid with leather boots) | No fall damage. It is solid for entities with fall distance > 2.5 and for leather boots. | Correct. |
| Elytra wall damage = speed lost × 10 − 3 | Horizontal speed lost × 10 − 3 | Correct. |
| A shield blocks after 0.25 s, and an axe disables it for 5 s | Block delay 0.25 s. Axe disable 5.0 s × `disable_cooldown_scale` (default 1.0). | Correct. |
| Spear jabs hit through cobwebs | `PiercingWeapon` traces with `COLLIDER`, and cobwebs have no collider | Correct (read in the code). |
| Spear charge numbers (blocks/s thresholds, multipliers) and the "1.21.11, Dec 2025" history | Charge damage = base + floor(relative speed × multiplier), with per-effect speed conditions. The nine numbers passed to `spear(...)` were not read, and release history is not in the code. | **Unverified.** The agent does not model the charge. |
| Turtle Master = Resistance IV + Slowness VI | Turtle Master I: Resistance III + Slowness IV. Turtle Master II (strong): Resistance IV + Slowness VI. | **Ambiguous.** Name the level. |
| The prompt's own "?" lines (milk vs fire, lightning and metal armour, ravager roar, dragon egg) | Not read in the 26.3 code. According to the wiki, milk clears effects but does not put out fire, and armour material has no effect on lightning. The other two do not matter in PvP. | Resolve them or remove them. Do not leave open questions in a system prompt. |

The rest of the prompt is doctrine rather than mechanics: "think in EHP", "never fight without a margin", the
escape matrix and the attack ladder. Doctrine cannot be true or false. The useful parts are covered in §2.

## 2. What was built from it (deterministic, no LLM)

| Prompt section | In the mod |
|---|---|
| **Risk gate** (7 steps) and **EHP thinking** | **New:** `core.agent.RiskGate`, wired into `Agent#riskGate` (config `riskGate`, default on). The check runs while the opponent is farther than reach + 2 blocks. It estimates the worst 3 s of incoming damage and compares it with health + absorption. The estimate counts the target, plus other enemies within 12 blocks (at half weight beyond 6 blocks). Each enemy is assumed to land full-charge crits at its weapon's rate, capped by the 10-tick hurt cooldown, after our armour, toughness and Resistance. A crystal or TNT blast at our feet is added. The verdict is one of three: **go** (margin × 1.5 met, the damage race is won, or there is no way out), **prepare** (put a totem in hand or eat a golden apple while the opponent is still ≥ 8 blocks away), or **hold off** (disengage for at least 2 s when the worst case kills, or when two risks stack: 2+ enemies, food ≤ 6, armour under 20 %). |
| **Death autopsy / "don't die the same way twice"** | **New:** `core.agent.DeathMemory` (config `deathLessons`). The cause is classified from the last living tick (void, lava/fire, explosion, fall, outnumbered, melee) and remembered for the session, surviving stop/start. Each remembered cause makes the risk gate stricter for that cause: +0.25 margin per melee death, explosions weighted 1.5× then 2×, and after an outnumbered death any shortfall against 2+ enemies means hold off. The log line is `death autopsy: <cause>`. |
| **Damage-source encyclopedia** | `core.combat.DamageModel`, `ExplosionModel`, `MaceSafety`, `FallSave` and `BlockKnowledge`, using the 26.3 numbers above |
| **Immortal loadout** | `Agent#needs` (totem policy, shield). The risk gate's *prepare* verdict now forces the totem into the off hand. |
| **Buff uptime** | `Agent#preFightBuff` (golden apple, missing buff potions). *Prepare* lets it eat from 8 blocks instead of 12. |
| **Escape matrix** | Already implemented: `escape`, `pearlAway` (with the shield up while turning), cobweb escape, water at the feet at low health, fall saves (water / cobweb / block / ladder / boat / wind charge / pearl / elytra), knockback cancel, and 1v2 splits |
| **Attack ladder T1–T5** | `core.planner.UtilityPlanner` goals and `Openings` |
| **Grimoire A–T** | The technique catalogue (`docs/techniques/catalogue.json`, now 100 entries) |
| **Strict JSON output, temperature 0.7–0.8** | Not applicable. The agent emits a `ControlIntent` every tick. |

Tests: `src/test/.../core/RiskGateTest.java` has 8 tests:

- even fights go;
- a lethal fight is held off, unless there is no exit;
- a totem or golden apple is prepared when there is time;
- a crystal placed by the enemy counts, and our own does not;
- stacked risks lead to a hold;
- death classification;
- lessons tighten the gate;
- an agent-level run: hold off, autopsy, lessons kept across a restart, and the gate switched off.

DuelSim result: **89-7-0 before and after**. In the simulator's mirrored kits the gate always says go, because the
margin or the damage race is met.

## 3. Why not an LLM brain

The project rules out a remote LLM on purpose (`docs/architecture.md`, `docs/research/report.md`). This prompt does
not change the reasons:

- **Latency.** The agent decides 20 times a second. A chat-completion round trip takes 0.5–5 s, which is 10–100 ticks.
  That is long enough to take a full combo or fall into the void. Reflexes such as a water clutch, a pearl or a block
  catch have windows of 1–3 ticks.
- **Determinism and tests.** Every behaviour here has a unit test or a real-client game test. At temperature 0.7 the
  same situation gives different answers, so nothing could be regression-tested.
- **Fact errors.** §1 found wrong thresholds, such as the 84.8 % charge and the > 2 mace fall, plus unverified
  spear numbers. An LLM that follows the prompt would act on them with confidence. The code uses the numbers
  checked against 26.3.
- **Network, cost and server rules.** These are a hard dependency, with per-token cost, and a remote bot controller
  is often against server rules.

If you still want a language model in the loop, the safe place is **outside the tick loop**. For example, it could
pick a `KitMode` or strategy preset before a match, or explain the decision log afterwards. The per-tick control
should stay in this deterministic core.
