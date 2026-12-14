package io.github.waldas1981.mineprism.core.model;

import io.github.waldas1981.mineprism.core.math.Box;
import io.github.waldas1981.mineprism.core.math.Vec3d;

/**
 * What the client can observe about another entity in one tick. Values the server does not send to clients
 * (exact enchantments, potion durations of others, hunger, inventory contents) are absent by design; armour
 * and held items come from the visible equipment.
 */
public record EntityView(int id, String name, Kind kind, Vec3d pos, Vec3d velocity, Box box, double eyeHeight,
		double health, double maxHealth, double absorption, double armor, boolean onGround, boolean sprinting,
		boolean sneaking, boolean blocking, boolean usingItem, int hurtTime, boolean sameTeam, boolean invisible,
		ItemDescriptor mainHand, ItemDescriptor offHand, double yaw, double pitch) {

	public enum Kind {
		PLAYER, HOSTILE, NEUTRAL, PASSIVE, END_CRYSTAL, PROJECTILE, TNT, ITEM, OTHER
	}

	public Vec3d eye() {
		return pos.add(0, eyeHeight, 0);
	}

	public boolean isLiving() {
		return kind == Kind.PLAYER || kind == Kind.HOSTILE || kind == Kind.NEUTRAL || kind == Kind.PASSIVE;
	}

	public double effectiveHealth() {
		return health + absorption;
	}

	public double healthFraction() {
		return maxHealth <= 0 ? 1 : Math.min(1, health / maxHealth);
	}
}
