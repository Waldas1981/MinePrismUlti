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
}
