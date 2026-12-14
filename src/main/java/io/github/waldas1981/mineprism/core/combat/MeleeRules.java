package io.github.waldas1981.mineprism.core.combat;

/**
 * Melee formulas of Minecraft Java Edition 26.3, transcribed (paraphrased, not copied) from the decompiled
 * {@code Player#attack}, {@code Player#getAttackStrengthScale} and {@code MaceItem#getAttackDamageBonus}
 * (see docs/research/api-notes-26.3.md). Pure functions: no game classes.
 */
public final class MeleeRules {
	/** Strength above which an attack counts as "full strength" (crit / sprint-knockback / sweep eligible). */
	public static final double FULL_STRENGTH = 0.9;
	public static final double CRIT_MULTIPLIER = 1.5;
	public static final double MACE_SMASH_MIN_FALL = 1.5;

	private MeleeRules() {
	}

	/** Ticks for a full charge: {@code 20 / attackSpeed}. Attack speed 4 (fist) = 5 ticks, sword 1.6 = 12.5. */
	public static double attackDelayTicks(double attackSpeed) {
		if (!(attackSpeed > 0)) return Double.POSITIVE_INFINITY;
		return 20.0 / attackSpeed;
	}

	/** Attack strength scale for a given ticker value (ticks since the last attack / item switch). */
	public static double strength(double ticksSinceReset, double attackSpeed) {
		double delay = attackDelayTicks(attackSpeed);
		if (Double.isInfinite(delay)) return 0;
		return clamp((ticksSinceReset + 0.5) / delay, 0, 1);
	}

	/** Smallest whole number of ticks after a reset at which {@link #strength} reaches {@code wanted}. */
	public static int ticksUntilStrength(double wanted, double attackSpeed) {
		double delay = attackDelayTicks(attackSpeed);
		if (Double.isInfinite(delay)) return Integer.MAX_VALUE;
		double t = clamp(wanted, 0, 1) * delay - 0.5;
		return (int) Math.max(0, Math.ceil(t - 1e-9));
	}

	/** Situation of the attacker at the moment of the swing. */
	public record AttackContext(boolean sprinting, boolean onGround, double fallDistance, boolean onClimbable,
			boolean inWater, boolean blind, boolean passenger, boolean targetLiving, boolean holdingSword,
			double horizontalSpeed, double movementSpeedAttribute) {
	}

	public static boolean isFullStrength(double strength) {
		return strength > FULL_STRENGTH;
	}

	/** Sprint-knockback ("sprint hit") condition. */
	public static boolean isSprintKnockback(double strength, AttackContext c) {
		return c.sprinting() && isFullStrength(strength);
	}

	/** Critical hit condition. Note: sprinting prevents crits in 26.3. */
	public static boolean isCritical(double strength, AttackContext c) {
		return isFullStrength(strength) && c.fallDistance() > 0 && !c.onGround() && !c.onClimbable() && !c.inWater()
				&& !c.blind() && !c.passenger() && c.targetLiving() && !c.sprinting();
	}

	/** Sweeping-edge condition (sword only, on ground, nearly stationary, no crit / sprint hit). */
	public static boolean isSweep(double strength, AttackContext c) {
		if (!isFullStrength(strength) || isCritical(strength, c) || isSprintKnockback(strength, c)) return false;
		if (!c.onGround() || !c.holdingSword()) return false;
		double limit = c.movementSpeedAttribute() * 2.5;
		return c.horizontalSpeed() * c.horizontalSpeed() < limit * limit;
	}

	/**
	 * Damage before armour, blocking and invulnerability frames.
	 *
	 * @param attackDamage   value of the attack_damage attribute (base 1 + item + effects)
	 * @param enchantedBonus extra damage from enchantments such as Sharpness against this target
	 * @param itemBonus      item-specific bonus such as the mace smash bonus ({@link #maceBonus})
	 */
	public static double damage(double attackDamage, double enchantedBonus, double itemBonus, double strength,
			boolean critical) {
		double s = clamp(strength, 0, 1);
		double base = attackDamage * (0.2 + 0.8 * s * s);
		base += itemBonus;
		if (critical) base *= CRIT_MULTIPLIER;
		return base + s * enchantedBonus;
	}

	/** Mace smash bonus as a function of fall distance (without Density). Zero below 1.5 blocks or while gliding. */
	public static double maceBonus(double fallDistance, boolean gliding) {
		if (gliding || !(fallDistance > MACE_SMASH_MIN_FALL)) return 0;
		if (fallDistance <= 3.0) return 4.0 * fallDistance;
		if (fallDistance <= 8.0) return 12.0 + 2.0 * (fallDistance - 3.0);
		return 22.0 + fallDistance - 8.0;
	}

	/**
	 * Mace smash bonus including Density: +0.5 x level per block fallen (26.3 enchantment definition
	 * {@code minecraft:density}, smash_damage_per_fallen_block; API probe round 7). Zero when no smash happens.
	 */
	public static double maceBonus(double fallDistance, boolean gliding, int densityLevel) {
		double base = maceBonus(fallDistance, gliding);
		if (base == 0 || densityLevel <= 0) return base;
		return base + 0.5 * densityLevel * fallDistance;
	}

	/** Sharpness bonus (vanilla enchantment definition: 1 + 0.5 per level above the first; 0 at level 0). */
	public static double sharpnessBonus(int level) {
		return level <= 0 ? 0 : 0.5 * level + 0.5;
	}

	/** Expected damage per second when always swinging at the given minimum charge. */
	public static double sustainedDps(double attackDamage, double attackSpeed, double enchantedBonus, double minCharge) {
		int ticks = Math.max(1, ticksUntilStrength(minCharge, attackSpeed));
		double s = strength(ticks, attackSpeed);
		return damage(attackDamage, enchantedBonus, 0, s, false) * 20.0 / ticks;
	}

	static double clamp(double v, double lo, double hi) {
		return v < lo ? lo : (v > hi ? hi : v);
	}
}
