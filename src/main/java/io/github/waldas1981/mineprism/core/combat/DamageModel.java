package io.github.waldas1981.mineprism.core.combat;

/**
 * Damage mitigation formulas of 26.3 ({@code CombatRules}, {@code LivingEntity#hurtServer},
 * {@code BlocksAttacks}). Used to estimate how much damage the agent takes or deals; the opponent's
 * enchantments are usually not visible, so callers pass conservative estimates and label them uncertain.
 */
public final class DamageModel {
	public static final double MAX_ARMOR = 20.0;
	public static final double ARMOR_DIVIDER = 25.0;
	public static final double MIN_ARMOR_RATIO = 0.2;
	/** Ticks of {@code damageCooldownTime} set by a fresh hit; reduced damage only while it is above 10. */
	public static final int INVULNERABLE_TICKS = 20;
	public static final int REDUCED_WINDOW_THRESHOLD = 10;

	public enum Difficulty {
		PEACEFUL, EASY, NORMAL, HARD
	}

	private DamageModel() {
	}

	/** {@code CombatRules.getDamageAfterAbsorb} without enchantment armour-effectiveness modifiers. */
	public static double afterArmor(double damage, double armor, double toughness) {
		double t = 2.0 + toughness / 4.0;
		double real = MeleeRules.clamp(armor - damage / t, armor * MIN_ARMOR_RATIO, MAX_ARMOR);
		return damage * (1.0 - real / ARMOR_DIVIDER);
	}

	/** {@code CombatRules.getDamageAfterMagicAbsorb}: protection enchantment points (EPF), capped at 20. */
	public static double afterEnchantProtection(double damage, double epf) {
		double real = MeleeRules.clamp(epf, 0, 20);
		return damage * (1.0 - real / ARMOR_DIVIDER);
	}

	/** Kind of damage, for protection enchantment selection. */
	public enum Kind {
		MELEE, PROJECTILE, EXPLOSION, FIRE, FALL, MAGIC
	}

	/**
	 * Enchantment protection factor from summed enchantment levels across worn armour (vanilla definitions:
	 * Protection 1/level for everything but void; Blast/Projectile/Fire protection 2/level for their type;
	 * Feather Falling 3/level for falls).
	 */
	public static double epf(Kind kind, int protection, int blast, int projectile, int fire, int featherFalling) {
		double e = kind == Kind.MAGIC ? 0 : protection;
		switch (kind) {
			case EXPLOSION -> e += 2 * blast;
			case PROJECTILE -> e += 2 * projectile;
			case FIRE -> e += 2 * fire;
			case FALL -> e += 3 * featherFalling;
			default -> {
			}
		}
		return Math.min(20, e);
	}

	/** Resistance effect: 20% per level (amplifier 0 = level I), 5 levels = immune. */
	public static double afterResistance(double damage, int resistanceAmplifier) {
		if (resistanceAmplifier < 0) return damage;
		double f = Math.max(0, 1.0 - 0.2 * (resistanceAmplifier + 1));
		return damage * f;
	}

	/** Difficulty scaling applied to players for sources that scale with difficulty (mob attacks, explosions). */
	public static double difficultyScaled(double damage, Difficulty d) {
		return switch (d) {
			case PEACEFUL -> 0;
			case EASY -> Math.min(damage / 2.0 + 1.0, damage);
			case NORMAL -> damage;
			case HARD -> damage * 1.5;
		};
	}

	/**
	 * Damage actually applied considering invulnerability frames.
	 *
	 * @param cooldownTicks current {@code damageCooldownTime} of the victim
	 * @param lastHurt      damage of the hit that started the current invulnerability window
	 */
	public static double afterInvulnerability(double damage, int cooldownTicks, double lastHurt) {
		if (cooldownTicks > REDUCED_WINDOW_THRESHOLD) {
			return damage <= lastHurt ? 0 : damage - lastHurt;
		}
		return damage;
	}

	/**
	 * Shield blocking with the default shield {@code BlocksAttacks} (one reduction: 90° horizontal angle,
	 * base 0, factor 1 → blocks everything in front).
	 *
	 * @param angleRad angle between the defender's view direction and the direction to the attacker
	 */
	public static double blockedByShield(double damage, double angleRad, double horizontalBlockingAngleDeg,
			double base, double factor) {
		if (angleRad > Math.toRadians(horizontalBlockingAngleDeg)) return 0;
		return MeleeRules.clamp(base + factor * damage, 0, damage);
	}

	/** Absorption is consumed before health. Returns remaining effective health after {@code damage}. */
	public static double remainingEffectiveHealth(double health, double absorption, double damage) {
		return Math.max(0, health + absorption - damage);
	}

	/** Knockback velocity change as in {@code LivingEntity#knockback}; returns new (vx, vy, vz). */
	public static double[] knockback(double vx, double vy, double vz, boolean onGround, double power, double dirX,
			double dirZ, double knockbackResistance) {
		power *= (1.0 - MeleeRules.clamp(knockbackResistance, 0, 1));
		if (power <= 0) return new double[] {vx, vy, vz};
		double len = Math.hypot(dirX, dirZ);
		if (len < 1e-5) return new double[] {vx, vy, vz};
		double nx = dirX / len * power, nz = dirZ / len * power;
		double nvy = onGround ? Math.min(0.4, vy / 2.0 + power) : vy;
		return new double[] {vx / 2.0 - nx, nvy, vz / 2.0 - nz};
	}
}
