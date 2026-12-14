# Combat-relevant blocks and items

## Blocks

At every world join, `BlockRegistryScan` measures the default state of **every** registered block
(vanilla and modded): collision shape, full cube, blast resistance, friction, speed and jump
factor, water/lava, replaceable, hardness, and the climbable and fire tags. `BlockKnowledge` then
adds a curated table for effects the numbers don't reveal. Columns: slowdown factor (`slow`, < 1 =
slower), damage per tick (`dmg`), negates fall damage (`negFall`), bouncy, climbable.

| Block | Curated values | How the agent treats it | Evidence |
|---|---|---|---|
| `cobweb` | slow 0.25, negFall | Path cost (1/0.25 − 1)·2 = 6, or impassable if *Allow webs* is off. RECOVER cuts webs with a sword or shears. Breaks in 0.4 s with a sword or shears; the sword loses 2 durability. | [wiki] Cobweb |
| `powder_snow` | slow 0.9, dmg 0.05, negFall | Small damage cost (6) in pathing. Freezing damage once fully frozen. | [wiki]/[hyp] |
| `sweet_berry_bush` | slow 0.8, dmg 0.5 | Avoided (damage cost 6) | [wiki] |
| `honey_block`, `soul_sand` | slow 0.4 | Higher path cost. Honey negates fall damage. | [wiki] |
| `slime_block` | bouncy, negFall | Landing spot for fall recovery | [wiki] |
| `hay_block` | — (not negFall) | Note: hay **reduces** fall damage by 80%; it does not negate it | [wiki] |
| `scaffolding`, `ladder`, `vine`, `twisting_vines`, `weeping_vines` | climbable (scaffolding negFall) | Climbable; cancels fall | [code: tag] |
| `water`, `bubble_column` | negFall | Path cost 2, or impassable if *Allow water* is off. Water clutch with a bucket in RECOVER. | [code] |
| `magma_block`, `cactus`, `fire`, `campfire`, `wither_rose` | dmg 1.0 | Impassable (damage ≥ 1/tick) | [wiki] |
| `soul_fire`, `soul_campfire` | dmg 2.0 | Impassable | [wiki] |
| `pointed_dripstone` | dmg 0.5 | Avoided | [wiki] |
| `lava` | dmg 4.0 | Impassable. *Allow lava* (off by default) controls lava-bucket use only. | [code] |
| `obsidian`, `crying_obsidian` | measured: blast resistance 1200 | Crystal base; explosion cover | [code] |
| `respawn_anchor` | measured | Explodes (power 5) outside the Nether when charged and used. The agent places and charges it only if *Allow explosives* is on and the self-damage check passes. | [code] |
| beds | measured | Explode (power 5) outside the Overworld. Tracked by `WorldView.bedWorks`; not actively used as a weapon. | [code] |
| `bouncy_shelf_mushroom` (26.3) | bouncy | Included from the 26.3 changelog; **not measured in game** | [doc]/[hyp] |
| Any other block whose measured properties look relevant | `unknown` | Conservative +4 path cost; never trusted as safe | — |

## Items (classified by `ItemClassifier`)

Classification uses the **item id, data components (`WEAPON`, `BLOCKS_ATTACKS`,
`DEATH_PROTECTION`, `FOOD`, `CONSUMABLE`, `POTION_CONTENTS`, `EQUIPPABLE`, `GLIDER`,
`USE_COOLDOWN`, `DAMAGE`/`MAX_DAMAGE`), enchantments and tags**, never the display name. Renamed
decoys are therefore not trusted.

| Role(s) | Used for |
|---|---|
| SWORD, AXE, MACE, SPEAR, MELEE | Weapon choice. The melee score counts damage, attack speed, enchantments and remaining durability, and penalises nearly broken items. Axe for COUNTER against shields. |
| SHIELD | DEFEND: raise the offhand shield and back off when the threat is within 2.5 blocks. Moved to the offhand for the sword, axe+shield and mixed kits when the totem policy doesn't claim the offhand. |
| TOTEM | Offhand per *Totem policy* (always / when low / never) |
| FOOD, GOLDEN_APPLE, ENCHANTED_GOLDEN_APPLE | HEAL when out of reach; hunger management |
| HEAL_POTION, SPLASH_HEAL_POTION, BUFF_POTION, SPLASH_BUFF_POTION, HARMFUL_SPLASH_POTION | Healing (splash potions thrown down at your own feet) and buffs, from `POTION_CONTENTS` effects |
| BOW, CROSSBOW, TRIDENT, ARROW | Ranged ENGAGE with gravity- and drag-correct lead (`Ballistics`) |
| ENDER_PEARL | ESCAPE (if *Allow pearls*) |
| WIND_CHARGE | Mace-kit launch |
| END_CRYSTAL, OBSIDIAN, RESPAWN_ANCHOR, GLOWSTONE | Explosive tactics (if *Allow explosives*), always behind the self-damage check |
| WATER_BUCKET, EMPTY_BUCKET, LAVA_BUCKET | Water clutch and pickup. Lava only if *Allow lava*. |
| COBWEB, BUILDING_BLOCK | Classified, plus block placement for crystal support. Offensive web placement is **not implemented**. |
| ARMOR_*, ELYTRA | Armour upgrades through the inventory planner; elytra is classified only |
| TNT, FLINT_AND_STEEL | Classified only; **no TNT tactics** |
