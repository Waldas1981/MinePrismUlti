package io.github.waldas1981.mineprism.core.inventory;

import io.github.waldas1981.mineprism.core.math.SeededRandom;
import io.github.waldas1981.mineprism.core.model.SelfView;
import java.util.Arrays;

/**
 * Sends at most one inventory operation at a time with human-like pacing, verifies the result against the
 * predicted inventory on later snapshots, and backs off after repeated mismatches (desync, server plugins
 * blocking clicks, items changing because of pickups or damage).
 */
public final class InventoryExecutor {
	/** Performs the actual click(s). Returns false if the op could not be sent (e.g. a foreign screen is open). */
	public interface Sink {
		boolean send(InventoryOp op);
	}

	public enum Status {
		IDLE, WAITING, VERIFYING, BACKOFF
	}

	private static final int VERIFY_TIMEOUT = 12;
	private static final int MAX_FAILURES = 3;
	private static final int BACKOFF_TICKS = 100;

	private final SeededRandom rnd;
	private Status status = Status.IDLE;
	private InventoryOp pending;
	private String[] expected;
	private long sentTick, readyTick, backoffUntil;
	private int failures;
	private String lastFailure = "";

	public InventoryExecutor(SeededRandom rnd) {
		this.rnd = rnd;
	}

	public Status status() {
		return status;
	}

	public boolean busy() {
		return status == Status.VERIFYING || status == Status.WAITING;
	}

	public String lastFailure() {
		return lastFailure;
	}

	public int failures() {
		return failures;
	}

	public void reset() {
		status = Status.IDLE;
		pending = null;
		expected = null;
		failures = 0;
		backoffUntil = 0;
	}

	/**
	 * Advances the executor.
	 *
	 * @param want the op the planner wants now (may be null)
	 * @return a short event string for the decision log, or null
	 */
	public String tick(long tick, SelfView s, InventoryOp want, Sink sink, int minDelay, int maxDelay) {
		switch (status) {
			case BACKOFF -> {
				if (tick < backoffUntil) return null;
				status = Status.IDLE;
				failures = 0;
				return "inventory back-off ended";
			}
			case VERIFYING -> {
				if (pending instanceof InventoryOp.Select) {
					status = Status.IDLE;
					return null;
				}
				if (matches(s, expected)) {
					status = Status.IDLE;
					failures = 0;
					String msg = "inventory op confirmed: " + pending;
					pending = null;
					readyTick = tick + rnd.rangeInt(minDelay, Math.max(minDelay, maxDelay));
					return msg;
				}
				if (tick - sentTick > VERIFY_TIMEOUT) {
					failures++;
					lastFailure = "unconfirmed " + pending;
					pending = null;
					if (failures >= MAX_FAILURES) {
						status = Status.BACKOFF;
						backoffUntil = tick + BACKOFF_TICKS;
						return "inventory desync: " + lastFailure + "; backing off " + BACKOFF_TICKS + " ticks";
					}
					status = Status.IDLE;
					readyTick = tick + maxDelay;
					return "inventory op not confirmed, will re-plan: " + lastFailure;
				}
				return null;
			}
			default -> {
			}
		}
		if (want == null || tick < readyTick) return null;
		if (want instanceof InventoryOp.Select) {
			if (sink.send(want)) {
				pending = want;
				status = Status.VERIFYING;
				sentTick = tick;
			}
			return null;
		}
		expected = InventoryPlanner.expectedIds(s, want);
		if (!sink.send(want)) {
			readyTick = tick + maxDelay;
			return "inventory op could not be sent: " + want;
		}
		pending = want;
		sentTick = tick;
		status = Status.VERIFYING;
		return "inventory op sent: " + want;
	}

	private static boolean matches(SelfView s, String[] expected) {
		if (expected == null) return true;
		String[] now = new String[41];
		for (int i = 0; i <= 40; i++) now[i] = s.slot(i).isEmpty() ? "minecraft:air" : s.slot(i).id();
		return Arrays.equals(now, expected);
	}
}
