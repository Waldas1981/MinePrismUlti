package io.github.waldas1981.mineprism.core.blocks;

/**
 * Combat- and movement-relevant properties of a block state, derived at runtime from the registry
 * (collision shape, explosion resistance, friction, speed/jump factors, fluid state, tags) and refined by the
 * curated {@link BlockKnowledge} table.
 *
 * @param collision      0 = no collision, 1 = partial shape, 2 = full cube
 * @param slowFactor     horizontal speed multiplier while inside (1 = none; cobweb 0.25, powder snow 0.9)
 * @param damagePerTick  approximate damage risk while touching (0 = none)
 * @param blastResistance explosion resistance of the block
 */
public record BlockTraits(String id, int collision, boolean climbable, boolean water, boolean lava,
		boolean fire, double slowFactor, double damagePerTick, double blastResistance, boolean negatesFallDamage,
		boolean bouncy, boolean replaceable, boolean breaksInstantly, boolean unknown) {

	public static final BlockTraits AIR = new BlockTraits("minecraft:air", 0, false, false, false, false, 1, 0, 0, false,
			false, true, false, false);

	public boolean solid() {
		return collision == 2;
	}

	public boolean passable() {
		return collision == 0 && !lava && !fire;
	}

	public boolean hazardous() {
		return lava || fire || damagePerTick > 0;
	}

	/** Blocks that survive a respawn-anchor or crystal explosion (resistance ≥ 600 in vanilla: obsidian etc.). */
	public boolean blastProof() {
		return blastResistance >= 600;
	}

	public BlockTraits withUnknown(boolean u) {
		return new BlockTraits(id, collision, climbable, water, lava, fire, slowFactor, damagePerTick, blastResistance,
				negatesFallDamage, bouncy, replaceable, breaksInstantly, u);
	}
}
