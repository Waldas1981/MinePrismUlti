package io.github.waldas1981.mineprism.core.blocks;

import java.util.HashMap;
import java.util.Map;

/**
 * Curated knowledge about combat-relevant blocks plus a conservative fallback for anything else.
 *
 * <p>The Minecraft layer scans the block registry at runtime and calls {@link #classify} with the measured
 * properties of every block state it encounters. Curated entries override or refine those measurements where
 * the raw properties are not enough to know the effect (e.g. that cobweb slows, magma burns, or that the
 * 26.3 cushion blocks have no collision). Unknown blocks with unusual properties are flagged {@code unknown}
 * and given a pathing penalty instead of being trusted.
 */
public final class BlockKnowledge {
	/** Properties measured from the live game for one block state. */
	public record Measured(String id, boolean hasCollision, boolean fullCube, double blastResistance, double friction,
			double speedFactor, double jumpFactor, boolean water, boolean lava, boolean replaceable, double hardness,
			boolean climbableTag, boolean fireTag) {
	}

	private record Override(Double slow, Double damage, Boolean negateFall, Boolean bouncy, Boolean climbable,
			Integer collision) {
	}

	private static final Map<String, Override> CURATED = new HashMap<>();

	static {
		// Movement impairing blocks (WebBlock / PowderSnowBlock source, 26.3).
		put("minecraft:cobweb", 0.25, 0.0, true, null, null, 0);
		put("minecraft:powder_snow", 0.9, 0.05, true, null, null, 0); // freezing damage when fully frozen
		put("minecraft:sweet_berry_bush", 0.8, 0.5, false, null, null, 0);
		// HoneyBlock.fallOn: causeFallDamage(fd, 0.2F) -> 80 % less fall damage, not none (probe round 17).
		put("minecraft:honey_block", 0.4, 0.0, false, null, null, null);
		put("minecraft:soul_sand", 0.4, 0.0, false, null, null, null);
		put("minecraft:slime_block", null, 0.0, true, true, null, null);
		put("minecraft:hay_block", null, 0.0, false, null, null, null); // reduces fall damage by 80%, not negates
		put("minecraft:scaffolding", null, 0.0, true, null, true, null);
		put("minecraft:water", null, 0.0, true, null, null, 0);
		put("minecraft:bubble_column", null, 0.0, true, null, null, 0);
		// Damaging blocks.
		put("minecraft:magma_block", null, 1.0, false, null, null, null);
		put("minecraft:cactus", null, 1.0, false, null, null, null);
		put("minecraft:fire", null, 1.0, false, null, null, 0);
		put("minecraft:soul_fire", null, 2.0, false, null, null, 0);
		put("minecraft:campfire", null, 1.0, false, null, null, null);
		put("minecraft:soul_campfire", null, 2.0, false, null, null, null);
		put("minecraft:wither_rose", null, 1.0, false, null, null, 0);
		put("minecraft:pointed_dripstone", null, 0.5, false, null, null, null);
		put("minecraft:lava", null, 4.0, false, null, null, 0);
		// Bouncy / special.
		put("minecraft:bouncy_shelf_mushroom", null, 0.0, false, true, null, null); // 26.3 addition (not measured in-game)
		put("minecraft:ladder", null, 0.0, false, null, true, null);
		put("minecraft:vine", null, 0.0, false, null, true, 0);
		put("minecraft:twisting_vines", null, 0.0, false, null, true, 0);
		put("minecraft:weeping_vines", null, 0.0, false, null, true, 0);
	}

	private static void put(String id, Double slow, Double dmg, Boolean negFall, Boolean bouncy, Boolean climb,
			Integer collision) {
		CURATED.put(id, new Override(slow, dmg, negFall, bouncy, climb, collision));
	}

	private final Map<String, BlockTraits> cache = new HashMap<>();

	public boolean isCurated(String id) {
		return CURATED.containsKey(id);
	}

	/** Classifies measured properties; results are cached per id. */
	public BlockTraits classify(Measured m) {
		BlockTraits cached = cache.get(m.id());
		if (cached != null) return cached;
		BlockTraits t = compute(m);
		cache.put(m.id(), t);
		return t;
	}

	/** Clears cached results (call on world change, since data packs may change blocks). */
	public void clear() {
		cache.clear();
	}

	static BlockTraits compute(Measured m) {
		int collision = !m.hasCollision() ? 0 : (m.fullCube() ? 2 : 1);
		boolean climbable = m.climbableTag();
		double slow = Math.min(1.0, Math.max(0.05, m.speedFactor()));
		double dmg = m.lava() ? 4.0 : (m.fireTag() ? 1.0 : 0.0);
		boolean negateFall = m.water();
		boolean bouncy = false;
		boolean breaksInstantly = m.hardness() == 0.0;
		boolean unknown = false;

		Override o = CURATED.get(m.id());
		if (o != null) {
			if (o.slow() != null) slow = o.slow();
			if (o.damage() != null) dmg = o.damage();
			if (o.negateFall() != null) negateFall = o.negateFall();
			if (o.bouncy() != null) bouncy = o.bouncy();
			if (o.climbable() != null) climbable = o.climbable();
			if (o.collision() != null) collision = Math.min(collision, o.collision());
		} else {
			// Conservative fallback: blocks with unusual movement properties we do not know are flagged.
			if (m.speedFactor() < 0.99 || m.jumpFactor() < 0.99 || m.friction() > 0.61 || m.jumpFactor() > 1.01) {
				unknown = true;
			}
		}
		return new BlockTraits(m.id(), collision, climbable, m.water(), m.lava(), m.fireTag() || m.id().equals("minecraft:fire") || m.id().equals("minecraft:soul_fire"),
				slow, dmg, m.blastResistance(), negateFall, bouncy, m.replaceable(), breaksInstantly, unknown);
	}

	/**
	 * Offline fallback for the 26.3 block tag {@code minecraft:washed_away_by_fluids} (VanillaBlockTagsProvider,
	 * read via API probe round 9): the combat-relevant members only. The client uses the live tag instead, which
	 * also reflects data packs.
	 */
	public static boolean washedAwayByFluids(String id) {
		return switch (id) {
			case "minecraft:cobweb", "minecraft:snow", "minecraft:fire", "minecraft:soul_fire", "minecraft:torch",
					"minecraft:wall_torch", "minecraft:redstone_wire", "minecraft:rail", "minecraft:end_rod",
					"minecraft:tripwire", "minecraft:lever" -> true;
			default -> false;
		};
	}

	/** Additional pathing cost for having the feet in a block with these traits (∞ = forbidden). */
	public static double pathCost(BlockTraits t, boolean allowWater, boolean allowWebs) {
		if (t.lava() || t.fire()) return Double.POSITIVE_INFINITY;
		if (t.damagePerTick() > 0) return t.damagePerTick() >= 1.0 ? Double.POSITIVE_INFINITY : 6.0;
		double c = 0;
		if (t.water()) c += allowWater ? 2.0 : Double.POSITIVE_INFINITY;
		if (t.slowFactor() < 1.0) {
			if (t.id().equals("minecraft:cobweb") && !allowWebs) return Double.POSITIVE_INFINITY;
			c += (1.0 / t.slowFactor() - 1.0) * 2.0;
		}
		if (t.unknown()) c += 4.0;
		return c;
	}
}
