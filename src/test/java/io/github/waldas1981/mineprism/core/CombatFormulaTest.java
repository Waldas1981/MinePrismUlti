package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.combat.DamageModel;
import io.github.waldas1981.mineprism.core.combat.ExplosionModel;
import io.github.waldas1981.mineprism.core.combat.MeleeRules;
import io.github.waldas1981.mineprism.core.combat.MeleeRules.AttackContext;
import org.junit.Test;

/** Expected values are computed by hand from the 26.3 formulas documented in docs/research/api-notes-26.3.md. */
public class CombatFormulaTest {
	private static AttackContext ctx(boolean sprint, boolean ground, double fall, boolean blind, boolean sword, double hSpeed) {
		return new AttackContext(sprint, ground, fall, false, false, blind, false, true, sword, hSpeed, 0.1);
	}

	@Test
	public void cooldownDelayAndStrength() {
		assertEquals(12.5, MeleeRules.attackDelayTicks(1.6), 1e-9); // sword
		assertEquals(20.0, MeleeRules.attackDelayTicks(1.0), 1e-9); // axe (netherite/diamond)
		assertEquals(5.0, MeleeRules.attackDelayTicks(4.0), 1e-9); // fist
		assertEquals(1.0, MeleeRules.strength(12, 1.6), 1e-9); // (12 + 0.5) / 12.5
		assertEquals(0.04, MeleeRules.strength(0, 1.6), 1e-9); // 0.5 / 12.5
		assertEquals(11, MeleeRules.ticksUntilStrength(0.92, 1.6)); // 0.92*12.5-0.5 = 11.0
		assertEquals(12, MeleeRules.ticksUntilStrength(1.0, 1.6));
		assertEquals(0, MeleeRules.strength(5, 0), 1e-9);
	}

	@Test
	public void damageScalesWithChargeAndCrit() {
		assertEquals(7.0, MeleeRules.damage(7, 0, 0, 1.0, false), 1e-9); // diamond sword full charge
		assertEquals(10.5, MeleeRules.damage(7, 0, 0, 1.0, true), 1e-9); // crit x1.5
		assertEquals(7 * (0.2 + 0.8 * 0.25), MeleeRules.damage(7, 0, 0, 0.5, false), 1e-9);
		// Sharpness V = 3 extra, scaled by strength, not multiplied by crit.
		assertEquals(10.5 + 3.0, MeleeRules.damage(7, MeleeRules.sharpnessBonus(5), 0, 1.0, true), 1e-9);
	}

	@Test
	public void critAndSweepConditions() {
		assertTrue(MeleeRules.isCritical(1.0, ctx(false, false, 0.3, false, true, 0)));
		assertFalse("sprinting prevents crits", MeleeRules.isCritical(1.0, ctx(true, false, 0.3, false, true, 0)));
		assertFalse("blindness prevents crits", MeleeRules.isCritical(1.0, ctx(false, false, 0.3, true, true, 0)));
		assertFalse("needs falling", MeleeRules.isCritical(1.0, ctx(false, false, 0.0, false, true, 0)));
		assertFalse("needs >0.9 charge", MeleeRules.isCritical(0.9, ctx(false, false, 0.3, false, true, 0)));
		assertTrue(MeleeRules.isSprintKnockback(0.95, ctx(true, true, 0, false, true, 0.2)));
		assertTrue(MeleeRules.isSweep(1.0, ctx(false, true, 0, false, true, 0.1)));
		assertFalse("moving too fast", MeleeRules.isSweep(1.0, ctx(false, true, 0, false, true, 0.3)));
		assertFalse("not a sword", MeleeRules.isSweep(1.0, ctx(false, true, 0, false, false, 0.0)));
	}

	@Test
	public void maceBonusPiecewise() {
		assertEquals(0, MeleeRules.maceBonus(1.5, false), 1e-9);
		assertEquals(12, MeleeRules.maceBonus(3, false), 1e-9);
		assertEquals(16, MeleeRules.maceBonus(5, false), 1e-9);
		assertEquals(22, MeleeRules.maceBonus(8, false), 1e-9);
		assertEquals(24, MeleeRules.maceBonus(10, false), 1e-9);
		assertEquals(0, MeleeRules.maceBonus(10, true), 1e-9);
		// Density: +0.5 x level per fallen block, only when a smash happens.
		assertEquals(16 + 0.5 * 5 * 5, MeleeRules.maceBonus(5, false, 5), 1e-9);
		assertEquals(0, MeleeRules.maceBonus(1.5, false, 5), 1e-9);
		assertEquals(24, MeleeRules.maceBonus(10, false, 0), 1e-9);
	}

	@Test
	public void armorProtectionAndInvulnerability() {
		// 20 armour, 8 toughness, 10 damage: t = 4, eff = clamp(20 - 2.5, 4, 20) = 17.5 → 10 * 0.3
		assertEquals(3.0, DamageModel.afterArmor(10, 20, 8), 1e-9);
		// Big hits are reduced less: 40 damage, no toughness: eff = clamp(20 - 20, 4, 20) = 4 → 40 * 0.84
		assertEquals(33.6, DamageModel.afterArmor(40, 20, 0), 1e-9);
		assertEquals(3.6, DamageModel.afterEnchantProtection(10, 16), 1e-9);
		assertEquals(2.0, DamageModel.afterEnchantProtection(10, 30), 1e-9); // capped at 20 EPF
		assertEquals(20, DamageModel.epf(DamageModel.Kind.EXPLOSION, 4, 8, 0, 0, 0), 1e-9);
		assertEquals(2.0, DamageModel.afterInvulnerability(7, 15, 5), 1e-9);
		assertEquals(0.0, DamageModel.afterInvulnerability(4, 15, 5), 1e-9);
		assertEquals(4.0, DamageModel.afterInvulnerability(4, 10, 5), 1e-9);
		assertEquals(6.0, DamageModel.difficultyScaled(10, DamageModel.Difficulty.EASY), 1e-9);
		assertEquals(15.0, DamageModel.difficultyScaled(10, DamageModel.Difficulty.HARD), 1e-9);
		assertEquals(6.0, DamageModel.afterResistance(10, 1), 1e-9);
	}

	@Test
	public void shieldBlocksOnlyInFront() {
		assertEquals(5.0, DamageModel.blockedByShield(5, Math.toRadians(30), 90, 0, 1), 1e-9);
		assertEquals(0.0, DamageModel.blockedByShield(5, Math.toRadians(120), 90, 0, 1), 1e-9);
	}

	@Test
	public void knockbackMatchesVanillaShape() {
		double[] v = DamageModel.knockback(0, 0, 0, true, 0.4, 1, 0, 0);
		assertEquals(-0.4, v[0], 1e-9);
		assertEquals(0.4, v[1], 1e-9);
		double[] r = DamageModel.knockback(0, 0, 0, true, 0.4, 1, 0, 1.0);
		assertEquals(0, r[0], 1e-9); // full knockback resistance
	}

	@Test
	public void explosionDamageAndSafetyGate() {
		assertEquals(85.0, ExplosionModel.rawDamage(6, 0, 1), 1e-9); // (2/2)*7*12+1
		assertEquals(32.5, ExplosionModel.rawDamage(6, 6, 1), 1e-9); // i=0.5 → 0.375*84+1
		assertEquals(0.0, ExplosionModel.rawDamage(6, 13, 1), 1e-9);
		assertEquals(1.0, ExplosionModel.rawDamage(6, 3, 0), 1e-9); // fully covered: only the +1
		assertFalse("never self-lethal", ExplosionModel.worthDetonating(19, 20, 30, 4));
		assertFalse("must out-damage self", ExplosionModel.worthDetonating(5, 20, 6, 4));
		assertTrue(ExplosionModel.worthDetonating(2, 20, 12, 4));
	}
}
