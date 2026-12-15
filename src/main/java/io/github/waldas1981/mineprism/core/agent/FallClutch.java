package io.github.waldas1981.mineprism.core.agent;

import io.github.waldas1981.mineprism.core.blocks.BlockTraits;

/**
 * Picks how to survive a dangerous fall: a water bucket or a cobweb placed on the landing block.
 *
 * <p>Mechanics this relies on, all read from the 26.3 sources (probe rounds 8 and 17, see
 * {@code docs/research/api-notes-26.3.md}):
 * <ul>
 * <li>Fall damage = {@code floor((fallDistance - safe_fall_distance) * modifier * fall_damage_multiplier)}, safe
 * fall distance 3 by default ({@code LivingEntity.calculateFallDamage}).</li>
 * <li>Water resets fall distance ({@code Entity.updateFluidInteraction}) but evaporates where
 * {@code water_evaporates} holds (the Nether).</li>
 * <li>A cobweb resets fall distance when entered ({@code Entity.makeStuckInBlock}); cobweb is also in
 * {@code FALL_DAMAGE_RESETTING}, which {@code Entity.move} clips against ahead of fast movement, so a fast fall
 * does not tunnel past it. It does not evaporate, so it works in the Nether. The cost: the player is then stuck
 * in a web and must escape it (handled by the existing web escape).</li>
 * <li>Landing blocks: hay bale and honey block call {@code causeFallDamage(fd, 0.2)}, slime block 0 unless
 * sneaking, powder snow none ({@code fallOn} does not hurt).</li>
 * </ul>
 * Not covered (and not claimed): void falls, block/boat/pearl/wind-charge/ladder clutches.
 */
public final class FallClutch {
	private FallClutch() {
	}

	/** Fall distance up to which no fall damage is taken (attribute {@code safe_fall_distance}, default 3). */
	public static final double SAFE_FALL = 3.0;
	/** Clutch only once the fall is under way (same trigger the water clutch always used). */
	public static final double MIN_FALL = 5.0;
	/** Below this predicted damage a cobweb clutch is not worth being stuck in a web for. */
	public static final int MIN_WEB_DAMAGE = 3;
	/** Look-down range: the item is used once the landing block is this close to the eye (reach 4.5 − margin). */
	public static final double USE_RANGE = 4.3;

	public enum Method {
		NONE, WATER, COBWEB
	}

	/** {@code expectedDamage} is the predicted damage (half-hearts) without a clutch, -1 if unknown. */
	public record Choice(Method method, int expectedDamage, String reason) {
	}

	/** Inputs, all client-visible. {@code heightAboveGround} is NaN when no ground was found below. */
	public record Inputs(boolean onGround, boolean inWater, boolean gliding, double fallDistance, double velocityY,
			double heightAboveGround, BlockTraits landing, boolean allowWater, boolean haveWater, boolean waterEvaporates,
			boolean allowWebs, boolean haveWeb) {
	}

	/** Damage multiplier of the block the fall ends on (1 = full damage). */
	public static double landingFactor(BlockTraits landing) {
		if (landing == null) return 1;
		if (landing.water() || landing.negatesFallDamage()) return 0;
		String id = landing.id();
		if ("minecraft:hay_block".equals(id) || "minecraft:honey_block".equals(id)) return 0.2;
		return 1;
	}

	/** Predicted fall damage if nothing is done, using the vanilla formula (no armour, Feather Falling ignored). */
	public static int predictedDamage(double fallDistance, double heightAboveGround, BlockTraits landing) {
		if (Double.isNaN(heightAboveGround)) return -1;
		double total = fallDistance + Math.max(0, heightAboveGround);
		return (int) Math.floor(Math.max(0, total + 1.0E-6 - SAFE_FALL) * landingFactor(landing));
	}

	public static Choice choose(Inputs in) {
		if (in.onGround() || in.inWater() || in.gliding()) return new Choice(Method.NONE, 0, "not falling freely");
		if (in.fallDistance() <= MIN_FALL || in.velocityY() >= -0.6) return new Choice(Method.NONE, 0, "fall not dangerous yet");
		if (Double.isNaN(in.heightAboveGround()))
			return new Choice(Method.NONE, -1, "no ground found below: water and webs need ground (void falls are handled by EdgeClutch with blocks)");
		int dmg = predictedDamage(in.fallDistance(), in.heightAboveGround(), in.landing());
		if (dmg <= 0) return new Choice(Method.NONE, dmg, "landing block takes the fall");
		if (in.allowWater() && in.haveWater() && !in.waterEvaporates())
			return new Choice(Method.WATER, dmg, "water bucket");
		if (in.allowWebs() && in.haveWeb() && dmg >= MIN_WEB_DAMAGE)
			return new Choice(Method.COBWEB, dmg, in.haveWater() && in.waterEvaporates() ? "cobweb (water evaporates here)" : "cobweb");
		if (in.haveWater() && in.waterEvaporates()) return new Choice(Method.NONE, dmg, "water evaporates here and no cobweb");
		return new Choice(Method.NONE, dmg, "no clutch item allowed and held");
	}
}
