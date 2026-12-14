package io.github.waldas1981.mineprism.core.nav;

/**
 * Minimal terrain query interface used by the pathfinder. The Minecraft adapter implements it from the
 * client level's collision shapes and the block knowledge base; tests implement it with small grids.
 * All coordinates are block coordinates; "feet" means the block the entity's feet occupy.
 */
public interface PathWorld {
	/** True if an entity's body can occupy this block without colliding (air, grass, open door, ...). */
	boolean isPassable(int x, int y, int z);

	/** True if the top of this block can be stood on (full or partial solid collision shape). */
	boolean isStandable(int x, int y, int z);

	/**
	 * Additional traversal cost of having the feet in this block. Return {@link Double#POSITIVE_INFINITY}
	 * to forbid it entirely (lava, fire, magma under feet, powder snow, cobweb when avoiding, ...).
	 */
	double hazardCost(int x, int y, int z);

	/** False for unloaded chunks; the pathfinder never plans through unknown terrain. */
	boolean isLoaded(int x, int z);
}
