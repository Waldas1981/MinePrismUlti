package io.github.waldas1981.mineprism.core.combat;

import io.github.waldas1981.mineprism.core.math.Box;
import io.github.waldas1981.mineprism.core.math.Vec3d;

/**
 * Is a falling mace smash going to connect, and what does a miss cost?
 *
 * <p>Mechanics (26.3): a smash needs fall distance &gt; 1.5 and not gliding ({@code MaceItem}, API probe round 7);
 * a successful smash resets the attacker's fall distance, so it lands without fall damage (minecraft.wiki/w/Mace);
 * a miss takes the full fall damage. Player falling motion per tick: {@code vy = (vy - 0.08) * 0.98}; horizontal
 * velocity in the air decays by 0.91 per tick; air control adds about 0.02 blocks/tick² (0.026 sprinting).
 * Fall damage is estimated as {@code ceil(fallDistance - 3)} before armour, Feather Falling and effects — an
 * estimate for deciding, not an exact damage figure.
 */
public final class MaceSafety {
	public static final double SAFE_FALL = 3.0;
	public static final double AIR_CONTROL = 0.02;

	public record Assessment(int ticksToLand, double landingFall, double fallDamage, double missDistance,
			boolean smashLikely, double smashBonus) {
		public String describe() {
			return String.format(java.util.Locale.ROOT, "lands in %dt after %.1f blocks (miss costs ~%.0f HP), %s, smash +%.1f",
					ticksToLand, landingFall, fallDamage, smashLikely ? "target reachable"
							: String.format(java.util.Locale.ROOT, "target %.1f blocks out of reach", missDistance),
					smashBonus);
		}
	}

	private MaceSafety() {
	}

	/** Ticks until the feet reach groundY with vanilla gravity and drag; max if it never does within max ticks. */
	public static int ticksToLand(double feetY, double vy, double groundY, int max) {
		double y = feetY;
		for (int t = 1; t <= max; t++) {
			y += vy;
			vy = (vy - 0.08) * 0.98;
			if (y <= groundY) return t;
		}
		return max;
	}

	public static double fallDamage(double fallDistance) {
		return Math.max(0, Math.ceil(fallDistance - SAFE_FALL));
	}

	/**
	 * @param feet          own feet position
	 * @param vel           own velocity (blocks/tick)
	 * @param eyeHeight     own eye height
	 * @param fallDistance  current fall distance
	 * @param groundY       top of the block that will be landed on (NaN: no ground found → treated as far)
	 * @param targetBoxAt   the opponent's hitbox predicted at landing time
	 * @param reach         entity interaction range
	 * @param density       Density enchantment level on the mace
	 */
	public static Assessment assess(Vec3d feet, Vec3d vel, double eyeHeight, double fallDistance, double groundY,
			Box targetBoxAt, double reach, int density) {
		double ground = Double.isNaN(groundY) ? feet.y() - 64 : groundY;
		int n = ticksToLand(feet.y(), vel.y(), ground, 200);
		double landingFall = fallDistance + Math.max(0, feet.y() - ground);
		double drift = (1 - Math.pow(0.91, n)) / (1 - 0.91);
		Vec3d landing = new Vec3d(feet.x() + vel.x() * drift, ground, feet.z() + vel.z() * drift);
		double control = 0.5 * AIR_CONTROL * n * n * 0.25; // conservative: a quarter of the ideal steering gain
		control = Math.min(control, 3.0);
		Vec3d eye = landing.add(new Vec3d(0, eyeHeight, 0));
		double gap = targetBoxAt.distanceTo(eye);
		double miss = Math.max(0, gap - reach - control);
		boolean likely = landingFall > MeleeRules.MACE_SMASH_MIN_FALL && miss <= 0;
		double bonus = MeleeRules.maceBonus(landingFall, false, density);
		return new Assessment(n, landingFall, fallDamage(landingFall), miss, likely, bonus);
	}
}
