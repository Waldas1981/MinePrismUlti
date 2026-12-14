package io.github.waldas1981.mineprism.core.model;

import io.github.waldas1981.mineprism.core.blocks.BlockTraits;
import io.github.waldas1981.mineprism.core.math.Box;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.nav.PathWorld;

/** Terrain queries available to the decision layer (implemented on the client level by the Minecraft layer). */
public interface WorldView extends PathWorld {
	/** Combat-relevant traits of the block at a position. */
	BlockTraits traitsAt(int x, int y, int z);

	/** True if no collider blocks the straight segment between the two points. */
	boolean lineOfSight(Vec3d from, Vec3d to);

	/** Fraction (0..1) of sample rays from {@code box} to {@code center} that are not blocked (explosion exposure). */
	double exposure(Vec3d center, Box box);

	/** Whether respawn anchors can set spawn here (if false, using a charged anchor explodes). */
	boolean respawnAnchorWorks();

	/** Whether beds can be slept in here (if false, using a bed explodes). */
	boolean bedWorks();

	/** Charge level (0–4) of a respawn anchor at the position, or -1 if there is none. */
	int respawnAnchorCharge(int x, int y, int z);

	/** Y of the highest standable block top at or below {@code y} in this column (search depth limited), or NaN. */
	double groundBelow(double x, double y, double z, int maxDepth);

	/**
	 * True if the block at the position holds a fluid <em>source</em> (level 8, still) rather than flowing fluid.
	 * Only sources can be picked up with an empty bucket. Default: unknown → false (conservative).
	 */
	default boolean fluidSource(int x, int y, int z) {
		return false;
	}

	/**
	 * True if placed water evaporates here (26.3 environment attribute {@code minecraft:water_evaporates}, which
	 * {@code BucketItem} checks; true in the Nether by default). Default false; see also the dimension fallback in
	 * {@code PlacementTactics.waterEvaporates}.
	 */
	default boolean waterEvaporates(int x, int y, int z) {
		return false;
	}

	/**
	 * True if a bucket may put a fluid <em>into</em> the (non-air, non-fluid) block at the position, i.e. vanilla
	 * {@code BlockState.canBeReplaced(Fluid)} as checked by {@code BucketItem#emptyContents}. In vanilla 26.3 this is
	 * false for cobwebs ({@code forceSolidOn} makes them "solid"), so a bucket aimed into a web places the water in
	 * the neighbouring cell instead. Default: unknown → false (conservative).
	 */
	default boolean fluidCanReplace(int x, int y, int z, boolean water) {
		return false;
	}

	/**
	 * True if <em>flowing</em> fluid destroys the block at the position when it spreads into it: vanilla
	 * {@code FlowingFluid#canHoldAnyFluid}, which in 26.3 is {@code state.is(BlockTags.WASHED_AWAY_BY_FLUIDS)}
	 * (or a fluid container). Cobwebs are in that tag (API probe round 9), so water placed above or beside a web
	 * flows in and removes it, dropping string. Default: the curated list in {@link
	 * io.github.waldas1981.mineprism.core.blocks.BlockKnowledge#washedAwayByFluids}.
	 */
	default boolean fluidWashesAway(int x, int y, int z) {
		return io.github.waldas1981.mineprism.core.blocks.BlockKnowledge.washedAwayByFluids(traitsAt(x, y, z).id());
	}
}
