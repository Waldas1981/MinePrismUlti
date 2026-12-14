package io.github.waldas1981.mineprism.core.planner;

/** High-level intentions chosen by the {@link UtilityPlanner}. */
public enum Goal {
	IDLE(0, 0), ENGAGE(6, 400), CHASE(10, 300), DISENGAGE(10, 80), HEAL(8, 120), REPOSITION(10, 120),
	ESCAPE(20, 300), DEFEND(4, 60), COUNTER(4, 40), RESTOCK(6, 80), RECOVER(4, 200);

	/** Minimum ticks to stay in this goal once chosen (unless an emergency pre-empts). */
	public final int minCommit;
	/** Ticks without progress after which the goal times out and is suppressed for a while (0 = never). */
	public final int timeout;

	Goal(int minCommit, int timeout) {
		this.minCommit = minCommit;
		this.timeout = timeout;
	}

	public boolean emergency() {
		return this == RECOVER || this == ESCAPE;
	}
}
