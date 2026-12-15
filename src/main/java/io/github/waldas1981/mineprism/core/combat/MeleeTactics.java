package io.github.waldas1981.mineprism.core.combat;

/**
 * Melee technique decisions as pure functions, so each one can be tested on its own. Mechanics come from the
 * decompiled 26.3 code (API probes 10–11, see {@code docs/research/api-notes-26.3.md}):
 * <ul>
 * <li>A sprint hit at full strength ({@code knockbackAttack}) multiplies the <em>attacker's</em> horizontal
 * velocity by 0.6 ({@code Player#causeExtraKnockback}). Hitting right after taking knockback therefore removes
 * 40 % of it: <b>hit-select</b>.</li>
 * <li>A jump while sprinting adds 0.2 blocks/tick toward the facing direction ({@code LivingEntity#jumpFromGround});
 * ground knockback is 0.4 away from the attacker. Jumping on the tick the knockback arrives, facing the attacker,
 * roughly halves it: <b>jump-reset</b>.</li>
 * <li>Changing the main-hand item to a <em>different</em> item resets the attack-strength ticker
 * ({@code Player#tick}: {@code !ItemStack.isSameItem}); the same item with other components does not.</li>
 * <li>Damage scales with {@code 0.2 + 0.8·s²}; the mace smash bonus is added <em>after</em> that scaling, so it is
 * not reduced by a low charge.</li>
 * </ul>
 * Everything else here (spacing distances, tap lengths) is tactics, not mechanics, and is labelled as such.
 */
public final class MeleeTactics {
	/** Lowest charge for a deliberate early swing ("half-swing", 84.8 % in the PvP glossary); damage x0.775. */
	public static final double HALF_SWING_CHARGE = 0.848;
	/** Attacker slowdown applied by a full-strength sprint hit (26.3 code). */
	public static final double SPRINT_HIT_SELF_SLOWDOWN = 0.6;
	/** Horizontal impulse of a sprint jump (26.3 code). */
	public static final double SPRINT_JUMP_BOOST = 0.2;
	/** Horizontal knockback power of a normal hit (26.3 code, {@code knockback(0.4, ...)}). */
	public static final double BASE_KNOCKBACK = 0.4;
	/** Assumed reach of an opponent we know nothing about (survival entity reach is 3). */
	public static final double DEFAULT_OPPONENT_REACH = 3.0;

	private MeleeTactics() {
	}

	// ------------------------------------------------------------------------------------------ charge choice

	/** Inputs for {@link #chargeThreshold}. Distances in blocks, damage in half-hearts after armour. */
	public record ChargeInputs(double configuredCharge, double damageAtHalfSwing, double targetEffectiveHealth,
			double distanceNow, double distanceNextTick, double reach, boolean justKnockedBack, boolean sprinting,
			boolean allowHalfSwing, boolean allowHitSelect) {
	}

	/** The charge to wait for, and why (for the decision log). */
	public record ChargeChoice(double threshold, String reason) {
	}

	/**
	 * Picks the minimum attack strength for this tick.
	 * <ol>
	 * <li><b>Kill shot</b>: an early swing at {@link #HALF_SWING_CHARGE} already kills (after armour).</li>
	 * <li><b>Hit-select</b>: we were just knocked back and are sprinting, so a full-strength sprint hit now removes
	 * 40 % of our knockback. A full-strength hit is still needed (s &gt; 0.9) for the slowdown to apply.</li>
	 * <li><b>Closing window</b>: the target is in reach now but predicted out of reach next tick; a slightly weaker
	 * hit now beats no hit.</li>
	 * <li>Otherwise the configured charge.</li>
	 * </ol>
	 */
	public static ChargeChoice chargeThreshold(ChargeInputs in) {
		double base = in.configuredCharge();
		if (in.allowHalfSwing() && in.damageAtHalfSwing() >= in.targetEffectiveHealth() && in.distanceNow() <= in.reach()) {
			return new ChargeChoice(Math.min(base, HALF_SWING_CHARGE), "kill shot at half swing");
		}
		if (in.allowHitSelect() && in.justKnockedBack() && in.sprinting() && in.distanceNow() <= in.reach()) {
			return new ChargeChoice(Math.min(base, MeleeRules.FULL_STRENGTH + 0.01), "hit-select (cuts own knockback 40%)");
		}
		if (in.allowHalfSwing() && in.distanceNow() <= in.reach() && in.distanceNextTick() > in.reach()) {
			return new ChargeChoice(Math.min(base, HALF_SWING_CHARGE), "target leaving reach");
		}
		return new ChargeChoice(base, "full charge");
	}

	/** Damage multiplier of the attack-strength scale (26.3: {@code 0.2 + 0.8·s²}). */
	public static double strengthFactor(double s) {
		double c = MeleeRules.clamp(s, 0, 1);
		return 0.2 + 0.8 * c * c;
	}

	// ------------------------------------------------------------------------------------------ knockback

	/**
	 * Horizontal speed (blocks/tick) left from a ground knockback of {@code power} directed away from the attacker,
	 * if we jump while sprinting and face the attacker within {@code facingErrorDeg}.
	 */
	public static double knockbackAfterJumpReset(double power, double facingErrorDeg) {
		double toward = SPRINT_JUMP_BOOST * Math.cos(Math.toRadians(facingErrorDeg));
		double side = SPRINT_JUMP_BOOST * Math.sin(Math.toRadians(facingErrorDeg));
		return Math.hypot(power - toward, side);
	}

	/** Our horizontal speed after a full-strength sprint hit, from a speed {@code v} (26.3: x0.6). */
	public static double speedAfterSprintHit(double v) {
		return v * SPRINT_HIT_SELF_SLOWDOWN;
	}

	/**
	 * Jump-reset: on the first tick our hurt animation restarts (a hit with knockback just arrived), still on the
	 * ground, facing the attacker closely enough, and not in a fluid or web, jump while sprinting.
	 */
	public static boolean shouldJumpReset(int hurtTimeNow, int hurtTimePrev, boolean onGround, double facingErrorDeg,
			boolean inFluidOrWeb, double attackerDistance) {
		boolean freshHit = hurtTimeNow >= 9 && hurtTimeNow > hurtTimePrev;
		return freshHit && onGround && !inFluidOrWeb && Math.abs(facingErrorDeg) <= 45 && attackerDistance <= 6;
	}

	// ------------------------------------------------------------------------------------------ taps and spacing

	public enum Tap {
		NONE, W_TAP, S_TAP
	}

	/** A tap to perform after a landed sprint hit, and for how many ticks. */
	public record TapChoice(Tap tap, int ticks) {
	}

	/**
	 * After a sprint hit: an S-tap (step back) when the opponent rushes in or is already too close (space before
	 * their counter-hit); otherwise a W-tap (release forward) to re-arm sprint knockback for the next hit.
	 * {@code roll} in [0,1) varies the tap length (2–3 ticks for S, 2–4 for W) so there is no fixed rhythm.
	 */
	public static TapChoice afterSprintHit(double closingSpeed, double distance, boolean allowSTap, double roll) {
		if (allowSTap && (closingSpeed > 0.12 || distance < 2.2)) return new TapChoice(Tap.S_TAP, 2 + (roll < 0.5 ? 0 : 1));
		return new TapChoice(Tap.W_TAP, 2 + (int) Math.floor(MeleeRules.clamp(roll, 0, 0.999) * 3));
	}

	/**
	 * Desired distance to the opponent ("outspacing"), from our and their estimated ticks until a ready hit.
	 * <ul>
	 * <li>Ours ready, theirs not: step in and hit.</li>
	 * <li>Theirs ready, ours not: stay just outside their reach (more when being comboed).</li>
	 * <li>Both ready: hold at the edge of our reach, so they walk into our hit first (works when our reach is
	 * at least theirs).</li>
	 * <li>Neither: hover just outside reach.</li>
	 * </ul>
	 */
	public static double desiredDistance(int ourReadyIn, int theirReadyIn, double ourReach, double theirReach,
			boolean comboed) {
		boolean oursSoon = ourReadyIn <= 3;
		boolean theirsSoon = theirReadyIn <= 3;
		if (oursSoon && !theirsSoon) return ourReach - 0.6;
		if (!oursSoon && theirsSoon) return Math.max(ourReach, theirReach) + (comboed ? 1.2 : 0.45);
		if (oursSoon) return ourReach - 0.15;
		return ourReach + (comboed ? 1.0 : 0.3);
	}

	// ------------------------------------------------------------------------------------------ weapon swaps

	/**
	 * Whether swapping melee weapon is worth the attack-charge reset. Swapping to a different item resets the
	 * charge; keep the held weapon when it is charged and the target is about to be hit, unless the other weapon
	 * does clearly more over one full cycle (e.g. a mace smash, or an axe against a raised shield, decided
	 * elsewhere).
	 *
	 * @param heldIsMelee      whether the main hand holds a melee weapon now
	 * @param sameItem         the candidate is the same item type (no reset)
	 * @param strengthNow      current attack strength of the held item
	 * @param heldCycleDamage  damage of one full-charge hit with the held weapon
	 * @param otherCycleDamage damage of one full-charge hit with the candidate
	 * @param targetInReach    the target can be hit now
	 */
	public static boolean swapWorthIt(boolean heldIsMelee, boolean sameItem, double strengthNow, double heldCycleDamage,
			double otherCycleDamage, boolean targetInReach) {
		if (!heldIsMelee || sameItem) return true;
		if (strengthNow < 0.35) return true; // little charge to lose
		if (!targetInReach && strengthNow < 0.7) return true;
		// Lose the current charge: only worth it for a clearly stronger weapon.
		return otherCycleDamage > heldCycleDamage * 1.35;
	}

	/** Attack speed of a visible weapon, falling back to the empty hand (4.0) when unknown. */
	public static double attackSpeedOf(double itemAttackSpeed) {
		return itemAttackSpeed > 0 ? itemAttackSpeed : 4.0;
	}
}
