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
	 * True if a fluid may be placed into / flow into the (non-air, non-fluid) block at the position, i.e. vanilla
	 * {@code BlockState.canBeReplaced(Fluid)}. In vanilla 26.3 this is false for cobwebs ({@code forceSolidOn}),
	 * so water cannot clear them. Default: unknown → false (conservative).
	 */
	default boolean fluidCanReplace(int x, int y, int z, boolean water) {
		return false;
	}
}
