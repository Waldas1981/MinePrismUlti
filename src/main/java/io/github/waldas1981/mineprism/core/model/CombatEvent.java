package io.github.waldas1981.mineprism.core.model;

import io.github.waldas1981.mineprism.core.math.Vec3d;

/**
 * Something the client saw or heard happen, as delivered by the game to every nearby player: an entity event
 * (totem animation, item break), an arm-swing animation, a sound at a position, or a newly spawned projectile. These
 * are observations, not inferences: a swing does not say whether it was an attack, and a sound near an entity does
 * not prove which entity caused it ({@link #entityId} is -1 when the client could not attribute it).
 *
 * @param tick     client tick of the observation
 * @param entityId the entity the game attributed it to, or -1
 * @param pos      where it happened (entity position, sound position or projectile spawn position)
 * @param velocity projectile velocity in blocks per tick for projectile kinds, otherwise {@link Vec3d#ZERO}
 */
public record CombatEvent(long tick, Kind kind, int entityId, Vec3d pos, Vec3d velocity) {
	public enum Kind {
		/** Main-hand swing animation (attack, miss, block placement or item use; the client cannot tell which). */
		SWING,
		/** Entity event 35: a death-protection item (totem) was used. */
		TOTEM_POP,
		/** The shield's "disabled" sound at a position (BlocksAttacks.disable; the holder also stops using it). */
		SHIELD_DISABLED,
		/** The shield's "block" sound at a position. */
		SHIELD_BLOCKED,
		/** Entity events 47/48: the main-hand / off-hand item broke (durability). */
		MAINHAND_BROKE, OFFHAND_BROKE,
		/** A thrown ender pearl entity appeared. */
		PEARL_THROWN,
		/** The player-teleport sound (ender pearl landing) at a position. */
		PEARL_LANDED,
		/** A thrown splash/lingering potion entity appeared. */
		POTION_THROWN,
		/** A wind charge entity appeared. */
		WIND_CHARGE_THROWN,
		/** Entity event 3: death. */
		DEATH
	}

	public CombatEvent {
		if (velocity == null) velocity = Vec3d.ZERO;
	}

	public static CombatEvent of(long tick, Kind kind, int entityId, Vec3d pos) {
		return new CombatEvent(tick, kind, entityId, pos, Vec3d.ZERO);
	}
}
