package io.github.waldas1981.mineprism.core.combat;

import io.github.waldas1981.mineprism.core.math.Vec3d;

/**
 * Explosion damage estimate following 26.3 {@code ServerExplosion} / {@code ExplosionDamageCalculator}.
 * The exposure term (fraction of unobstructed rays) needs world ray casts, so the Minecraft layer computes it
 * and passes it in; tests pass it directly.
 */
public final class ExplosionModel {
	public static final double END_CRYSTAL_POWER = 6.0;
	public static final double RESPAWN_ANCHOR_POWER = 5.0;
	public static final double BED_POWER = 5.0;
	public static final double TNT_POWER = 4.0;

	private ExplosionModel() {
	}

	/** Raw damage (before armour/protection/difficulty) to an entity whose reference point is {@code dist} away. */
	public static double rawDamage(double power, double dist, double exposure) {
		double doubleRadius = power * 2.0;
		double d = dist / doubleRadius;
		if (d > 1.0) return 0;
		double i = (1.0 - d) * MeleeRules.clamp(exposure, 0, 1);
		return (i * i + i) / 2.0 * 7.0 * doubleRadius + 1.0;
	}

	/**
	 * Damage to a player after armour, Blast Protection / Protection and difficulty scaling.
	 * Vanilla measures {@code dist} from the explosion centre to the entity's position (feet) for damage.
	 */
	public static double playerDamage(double power, Vec3d center, Vec3d feet, double exposure, double armor,
			double toughness, double epfExplosion, int resistanceAmplifier, DamageModel.Difficulty difficulty) {
		double raw = rawDamage(power, center.distanceTo(feet), exposure);
		if (raw <= 0) return 0;
		double d = DamageModel.difficultyScaled(raw, difficulty);
		d = DamageModel.afterArmor(d, armor, toughness);
		d = DamageModel.afterResistance(d, resistanceAmplifier);
		d = DamageModel.afterEnchantProtection(d, epfExplosion);
		return d;
	}

	/** Knockback magnitude (blocks/tick) applied by an explosion. */
	public static double knockback(double power, double distEye, double exposure, double explosionKbResistance) {
		double d = distEye / (power * 2.0);
		if (d > 1.0) return 0;
		return (1.0 - d) * MeleeRules.clamp(exposure, 0, 1) * (1.0 - MeleeRules.clamp(explosionKbResistance, 0, 1));
	}

	/**
	 * Decision helper for crystal/anchor play: an explosion is worth triggering only if the estimated self
	 * damage leaves a safety margin and the expected enemy damage clearly exceeds the self damage.
	 */
	public static boolean worthDetonating(double selfDamage, double selfEffectiveHealth,
			double enemyDamage, double safetyMargin) {
		double margin = Math.max(0, safetyMargin);
		// Never plan an explosion that would kill us or pop our own totem, whether or not one is held.
		if (selfDamage >= selfEffectiveHealth - margin) return false;
		return enemyDamage >= 2.0 && enemyDamage > selfDamage * 1.5;
	}
}
