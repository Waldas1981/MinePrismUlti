package io.github.waldas1981.mineprism.core.agent;

import io.github.waldas1981.mineprism.core.math.SeededRandom;
import io.github.waldas1981.mineprism.core.model.EntityView;

/**
 * Shield pressure: axe hit on a raised shield, verify that the shield went down, then follow up with the sword.
 *
 * <p>Vanilla disables a shield for 5 s (100 ticks, the shield's use cooldown) when it blocks an axe hit. The
 * client cannot read the opponent's item cooldown, so the disable is <em>verified by observation</em>: the
 * opponent was blocking before our axe hit and is no longer blocking within a few ticks after it. The window is
 * then assumed to last until {@code hitTick + 100} (an estimate; it ends early if the opponent is seen blocking
 * again).
 *
 * <p>Anti-bait: a shield that is raised and lowered repeatedly is not answered immediately; the swap waits for a
 * random 0..maxDelay ticks and requires the shield to be held continuously for a few ticks first.
 */
public final class ShieldBreaker {
	public enum Phase {
		IDLE, WAIT, HIT, VERIFY, FOLLOW
	}

	public static final int DISABLE_TICKS = 100;
	private static final int VERIFY_TICKS = 6;

	private final SeededRandom rnd;
	private Phase phase = Phase.IDLE;
	private long phaseTick, blockingSince = -1, hitTick, disabledUntil = Long.MIN_VALUE, retryAfter;
	private int waitTicks, toggles;
	private long toggleWindowStart;
	private boolean lastBlocking;
	private int targetId = -1;
	private int disables, failures;
	private String lastEvent;

	public ShieldBreaker(SeededRandom rnd) {
		this.rnd = rnd;
	}

	public Phase phase() {
		return phase;
	}

	public int disables() {
		return disables;
	}

	public int failures() {
		return failures;
	}

	/** One-shot event text for the decision log (null if nothing happened this tick). */
	public String takeEvent() {
		String e = lastEvent;
		lastEvent = null;
		return e;
	}

	public void reset() {
		phase = Phase.IDLE;
		blockingSince = -1;
		toggles = 0;
		targetId = -1;
		disabledUntil = Long.MIN_VALUE;
	}

	/** Observes the opponent once per tick (before decisions). */
	public void observe(long tick, EntityView t, boolean baitGuard, int maxDelay) {
		if (t == null) {
			reset();
			return;
		}
		if (t.id() != targetId) {
			reset();
			targetId = t.id();
		}
		boolean blocking = t.blocking();
		if (blocking != lastBlocking) {
			if (tick - toggleWindowStart > 60) {
				toggleWindowStart = tick;
				toggles = 0;
			}
			toggles++;
			lastBlocking = blocking;
		}
		if (blocking && blockingSince < 0) blockingSince = tick;
		if (!blocking) blockingSince = -1;

		switch (phase) {
			case IDLE -> {
				if (blocking && tick >= retryAfter) {
					phase = Phase.WAIT;
					phaseTick = tick;
					int extra = baitGuard && toggles >= 4 ? 4 : 0; // frequent toggling: wait longer
					waitTicks = rnd.rangeInt(0, Math.max(0, maxDelay)) + extra;
				}
			}
			case WAIT -> {
				if (!blocking) phase = Phase.IDLE; // lowered before we committed: nothing to break
				else if (tick - phaseTick >= waitTicks) {
					phase = Phase.HIT;
					phaseTick = tick;
				}
			}
			case HIT -> {
				if (!blocking && tick - phaseTick > 2) phase = Phase.IDLE;
				else if (tick - phaseTick > 40) {
					phase = Phase.IDLE; // could not land the hit
					retryAfter = tick + 10;
				}
			}
			case VERIFY -> {
				if (!blocking) {
					phase = Phase.FOLLOW;
					phaseTick = tick;
					disabledUntil = hitTick + DISABLE_TICKS;
					disables++;
					lastEvent = "shield disabled (verified: opponent stopped blocking " + (tick - hitTick)
							+ " ticks after the axe hit); sword follow-up, window ≈ until +" + DISABLE_TICKS + " ticks (estimate)";
				} else if (tick - hitTick > VERIFY_TICKS) {
					phase = Phase.IDLE;
					failures++;
					retryAfter = tick + 10;
					lastEvent = "axe hit did not disable the shield (still blocking after " + VERIFY_TICKS + " ticks)";
				}
			}
			case FOLLOW -> {
				if (blocking && tick - hitTick > VERIFY_TICKS + 4) {
					phase = Phase.IDLE;
					lastEvent = "opponent blocking again: shield window ended early";
				} else if (tick >= disabledUntil) {
					phase = Phase.IDLE;
				}
			}
		}
	}

	/** True while the agent should hold the axe and try to hit the raised shield. */
	public boolean wantAxe() {
		return phase == Phase.HIT;
	}

	/** True while the agent may hold the axe but should not commit yet (randomised/anti-bait delay). */
	public boolean waiting() {
		return phase == Phase.WAIT;
	}

	/** True during the estimated shield-disabled window: use the best non-axe weapon. */
	public boolean followUp(long tick) {
		return phase == Phase.FOLLOW && tick < disabledUntil;
	}

	/** Called when an axe attack on the blocking target was actually issued. */
	public void onAxeHit(long tick) {
		if (phase != Phase.HIT) return;
		phase = Phase.VERIFY;
		hitTick = tick;
		phaseTick = tick;
	}
}
