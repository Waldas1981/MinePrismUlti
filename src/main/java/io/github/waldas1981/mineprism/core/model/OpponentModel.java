package io.github.waldas1981.mineprism.core.model;

import io.github.waldas1981.mineprism.core.combat.MeleeTactics;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import java.util.Locale;

/**
 * Habits of the current opponent, estimated only from what this client sees. Every rate comes with a sample size
 * and a 95 % Wilson interval, because a handful of observations says little: callers must look at {@link Rate#n()}
 * and {@link Rate#low()} before acting on a rate. Nothing here is certain; the opponent can change style at any
 * time, and the model resets when the target changes.
 * <ul>
 * <li><b>Shield rate</b>: share of our swings that met a raised shield.</li>
 * <li><b>Jump-reset rate</b>: share of our landed hits after which they left the ground within 2 ticks (a jump,
 * or a knockback hop on a slope; both look alike to the client).</li>
 * <li><b>Hit timing</b>: ticks since they last hurt us, used with their visible weapon's attack speed to guess
 * when their next full-strength hit can come. Missed swings are invisible, so the guess is optimistic for them
 * (assumes ready when unsure).</li>
 * <li><b>Pearls</b>: teleports of more than 8 blocks in one tick.</li>
 * <li><b>Aggression</b>: share of observed ticks in which they closed the distance while outside 3 blocks.</li>
 * </ul>
 */
public final class OpponentModel {
	/** A rate estimate: successes k of n, mean and 95 % Wilson interval. */
	public record Rate(int k, int n, double mean, double low, double high) {
		public static Rate of(int k, int n) {
			if (n <= 0) return new Rate(0, 0, Double.NaN, 0, 1);
			double z = 1.96, p = (double) k / n;
			double denom = 1 + z * z / n;
			double centre = (p + z * z / (2.0 * n)) / denom;
			double half = z * Math.sqrt(p * (1 - p) / n + z * z / (4.0 * n * n)) / denom;
			return new Rate(k, n, p, Math.max(0, centre - half), Math.min(1, centre + half));
		}

		/** True when even the pessimistic end of the interval is at least {@code p}. */
		public boolean confidentlyAbove(double p) {
			return n > 0 && low >= p;
		}

		public String format() {
			if (n == 0) return "n/a";
			return String.format(Locale.ROOT, "%.0f%% [%.0f-%.0f] n=%d", mean * 100, low * 100, high * 100, n);
		}
	}

	private int id = -1;
	private long lastTick = Long.MIN_VALUE;
	private Vec3d lastPos;
	private boolean lastOnGround;
	private int lastHurtTime;
	private int prevSelfHurt;
	// counters
	private int swings, swingsBlocked;
	private int hitsOnThem, jumpResets;
	private long jumpWatchUntil = Long.MIN_VALUE;
	private int pearls;
	private int approachObs, approaching;
	private long lastHitOnUs = Long.MIN_VALUE;
	private long lastSwing = Long.MIN_VALUE;
	private int hitsOnUs;
	private double weaponSpeed = 4.0;

	/** Starts over for a new opponent (or none). */
	public void reset(int entityId) {
		id = entityId;
		lastTick = Long.MIN_VALUE;
		lastPos = null;
		lastOnGround = false;
		lastHurtTime = 0;
		swings = swingsBlocked = hitsOnThem = jumpResets = pearls = approachObs = approaching = hitsOnUs = 0;
		jumpWatchUntil = Long.MIN_VALUE;
		lastHitOnUs = Long.MIN_VALUE;
		lastSwing = Long.MIN_VALUE;
		weaponSpeed = 4.0;
	}

	public int entityId() {
		return id;
	}

	/**
	 * One observation per tick.
	 *
	 * @param weSwungAtThem whether we attacked this opponent this tick
	 * @param self          our own state (our hurt animation tells when someone hit us)
	 */
	public void observe(long tick, EntityView t, SelfView self, boolean weSwungAtThem) {
		if (t == null) return;
		if (t.id() != id) reset(t.id());
		weaponSpeed = MeleeTactics.attackSpeedOf(t.mainHand() == null ? Double.NaN : t.mainHand().attackSpeed());
		boolean consecutive = lastTick != Long.MIN_VALUE && tick - lastTick == 1;
		if (weSwungAtThem) {
			swings++;
			if (t.blocking()) swingsBlocked++;
		}
		// We landed a hit: their hurt animation restarted. Watch whether they leave the ground right away.
		if (t.hurtTime() >= 9 && t.hurtTime() > lastHurtTime) {
			hitsOnThem++;
			jumpWatchUntil = tick + 2;
		}
		if (tick <= jumpWatchUntil && lastOnGround && !t.onGround() && t.velocity().y() > 0.2) {
			jumpResets++;
			jumpWatchUntil = Long.MIN_VALUE;
		}
		// They (probably) hit us: our hurt animation restarted while they were close.
		double dist = t.box().distanceTo(self.eye());
		if (self.hurtTime() >= 9 && self.hurtTime() > prevSelfHurt && dist <= 4.5) {
			hitsOnUs++;
			lastHitOnUs = tick;
		}
		if (consecutive && lastPos != null) {
			if (t.pos().distanceTo(lastPos) > 8) pearls++;
			double before = lastPos.horizontal().distanceTo(self.pos().horizontal());
			double now = t.pos().horizontal().distanceTo(self.pos().horizontal());
			if (before > 3) {
				approachObs++;
				if (before - now > 0.05) approaching++;
			}
		}
		lastTick = tick;
		lastPos = t.pos();
		lastOnGround = t.onGround();
		lastHurtTime = t.hurtTime();
		prevSelfHurt = self.hurtTime();
	}

	public Rate shieldRate() {
		return Rate.of(swingsBlocked, swings);
	}

	public Rate jumpResetRate() {
		return Rate.of(jumpResets, hitsOnThem);
	}

	public Rate aggression() {
		return Rate.of(approaching, approachObs);
	}

	public int pearlsSeen() {
		return pearls;
	}

	public int hitsOnUs() {
		return hitsOnUs;
	}

	/** Full-charge interval of their visible weapon, in ticks. */
	public double weaponCycleTicks() {
		return 20.0 / weaponSpeed;
	}

	/**
	 * Estimated ticks until they can land a full-strength hit. 0 when unknown (no hit on us seen yet): assume they
	 * are ready, which is the safe assumption for spacing.
	 */
	/**
	 * An observed main-hand swing animation of this opponent. A swing may be an attack, a miss, a block placement or
	 * an item use; vanilla's client resets its own attack charge on a miss and the server resets it on an attack, so
	 * the swing is used as an upper bound on when their weapon was last discharged (uncertain).
	 */
	public void onSwing(long tick) {
		lastSwing = tick;
	}

	public int hitsOnThem() {
		return hitsOnThem;
	}

	public int theirReadyIn(long tick) {
		long last = Math.max(lastHitOnUs, lastSwing);
		if (last == Long.MIN_VALUE) return 0;
		double left = weaponCycleTicks() * 0.9 - (tick - last);
		return (int) Math.max(0, Math.ceil(left));
	}

	public String summary() {
		return "opponent: shield " + shieldRate().format() + ", jump-reset " + jumpResetRate().format() + ", aggression "
				+ aggression().format() + ", pearls " + pearls + ", hits on us " + hitsOnUs;
	}
}
