package io.github.waldas1981.mineprism.core.planner;

import io.github.waldas1981.mineprism.core.math.SeededRandom;
import java.util.EnumMap;
import java.util.Map;

/**
 * Utility-based goal selection with hysteresis, minimum commitment, progress timeouts and an optional, bounded
 * chance of a deliberately sub-optimal (but never unsafe) choice to avoid perfectly predictable behaviour.
 */
public final class UtilityPlanner {
	public static final double HYSTERESIS = 0.15;
	private static final int SUPPRESS_TICKS = 60;

	private final SeededRandom rnd;
	private Goal current = Goal.IDLE;
	private long since;
	private long lastProgressTick;
	private double bestProgress = Double.NEGATIVE_INFINITY;
	private final Map<Goal, Long> suppressedUntil = new EnumMap<>(Goal.class);
	private final Map<Goal, Double> lastScores = new EnumMap<>(Goal.class);
	private double mistakeChance;
	private String lastReason = "";
	private Goal heldBack;

	public UtilityPlanner(SeededRandom rnd, double mistakeChance) {
		this.rnd = rnd;
		this.mistakeChance = mistakeChance;
	}

	public void setMistakeChance(double c) {
		mistakeChance = Math.max(0, Math.min(0.5, c));
	}

	public Goal current() {
		return current;
	}

	public long since() {
		return since;
	}

	public Map<Goal, Double> lastScores() {
		return lastScores;
	}

	public String lastReason() {
		return lastReason;
	}

	public void reset(long tick) {
		current = Goal.IDLE;
		since = tick;
		lastProgressTick = tick;
		bestProgress = Double.NEGATIVE_INFINITY;
		suppressedUntil.clear();
		lastScores.clear();
	}

	/** Raw utility of each goal in [0, 1]. */
	public static Map<Goal, Double> score(Situation s) {
		Map<Goal, Double> m = new EnumMap<>(Goal.class);
		double danger = 1.0 - s.selfHealth();
		double advantage = s.hasTarget() ? s.selfHealth() - s.targetHealth() : 0;
		double agg = clamp01(s.aggression());

		m.put(Goal.IDLE, s.hasTarget() ? 0.0 : 0.2);

		// Emergencies.
		m.put(Goal.RECOVER, s.inHazard() || s.dangerousFall() ? 0.95 : (s.onFireOrBurning() ? 0.5 : 0.0));

		boolean critical = s.selfHealth() <= s.retreatThreshold();
		double escape = 0;
		if (s.hasTarget() && critical && (!s.canHeal() || s.nearbyEnemies() > 1)) escape = 0.85;
		else if (s.nearbyEnemies() >= 3) escape = 0.6;
		if (!s.canEscape()) escape *= 0.5;
		m.put(Goal.ESCAPE, escape);

		double heal = 0;
		if (s.canHeal() && s.selfHealth() < s.healThreshold()) {
			heal = 0.45 + 0.5 * danger;
			// Healing in melee range while the enemy is ready to hit is risky: prefer disengaging first.
			if (s.hasTarget() && s.distance() < s.reach() + 1 && !critical) heal *= 0.7;
			if (!s.healReady()) heal *= 0.3;
			// 1v2 at critical health: healing in place between two of them gets interrupted; split first (pearl /
			// run, ESCAPE), then heal.
			if (critical && s.nearbyEnemies() > 1 && s.hasTarget() && s.distance() < s.reach() + 3) heal *= 0.8;
		} else if (s.lowFood() && s.canHeal()) {
			heal = s.hasTarget() && s.distance() < 8 ? 0.15 : 0.4;
		}
		// Audit F3: finishing a consumption that is under way costs only its remaining use time, while abandoning it
		// wastes the time spent and (with the slot swap) the attack charge. Commit to it, but stay below the
		// emergencies (RECOVER 0.95) even with hysteresis: 0.62..0.78 + 0.15 < 0.95.
		if (s.consumeProgress() > 0 && s.canHeal()) heal = Math.max(heal, Math.min(0.78, 0.62 + 0.2 * s.consumeProgress()));
		m.put(Goal.HEAL, heal);

		double engage = 0, chase = 0, disengage = 0, defend = 0, counter = 0, reposition = 0;
		if (s.hasTarget()) {
			double inReach = s.distance() <= s.reach() + 0.5 ? 1.0 : 0.0;
			engage = inReach * (0.55 + 0.25 * agg + 0.2 * clamp01(advantage + 0.5)) * (critical ? 0.4 : 1.0);
			if (!s.targetVisible()) engage *= 0.3;
			chase = (1 - inReach) * (0.5 + 0.2 * agg) * (s.distance() > 40 ? 0.3 : 1.0) * (critical ? 0.3 : 1.0);
			if (s.hasRanged() && s.distance() > 12 && s.targetVisible()) chase *= 0.8; // ranged handled inside CHASE
			disengage = (!s.attackReady() && s.recentlyHurt() && inReach > 0 ? 0.45 : 0)
					+ (danger > 0.5 && !critical ? 0.25 : 0);
			disengage *= (1.0 - 0.5 * agg);
			if (s.haveShield() && s.targetAttackingUs() && !s.attackReady() && inReach > 0) defend = 0.6;
			if (s.targetBlocking() && s.haveShieldBreaker() && inReach > 0) counter = 0.8;
			if (!s.targetVisible() && s.distance() < 20) reposition = 0.45;
		}
		m.put(Goal.ENGAGE, engage);
		m.put(Goal.CHASE, chase);
		m.put(Goal.DISENGAGE, disengage);
		m.put(Goal.DEFEND, defend);
		m.put(Goal.COUNTER, counter);
		m.put(Goal.REPOSITION, reposition);

		double restock = s.inventoryNeedsWork() ? (s.hasTarget() && s.distance() < 10 ? 0.1 : 0.5) : 0;
		m.put(Goal.RESTOCK, restock);
		return m;
	}

	/**
	 * Chooses the goal for this tick.
	 *
	 * @param progress a goal-specific progress measure (higher is better, e.g. negative distance while chasing)
	 */
	public Goal decide(long tick, Situation s, double progress) {
		Map<Goal, Double> raw = score(s);
		lastScores.clear();
		lastScores.putAll(raw);

		// Progress timeout for the current goal.
		if (progress > bestProgress + 0.25) {
			bestProgress = progress;
			lastProgressTick = tick;
		}
		if (current.timeout > 0 && tick - lastProgressTick > current.timeout) {
			suppressedUntil.put(current, tick + SUPPRESS_TICKS);
			lastReason = current + " timed out without progress";
		}

		Goal best = Goal.IDLE, second = Goal.IDLE;
		double bestScore = -1, secondScore = -1;
		for (Map.Entry<Goal, Double> e : raw.entrySet()) {
			Goal g = e.getKey();
			double v = e.getValue();
			Long until = suppressedUntil.get(g);
			boolean suppressed = until != null && tick < until;
			if (suppressed) v *= 0.25;
			else if (g == current) v += HYSTERESIS;
			lastScores.put(g, v);
			if (v > bestScore) {
				second = best;
				secondScore = bestScore;
				best = g;
				bestScore = v;
			} else if (v > secondScore) {
				second = g;
				secondScore = v;
			}
		}

		// Minimum commitment unless an emergency clearly wins.
		if (best != current && tick - since < current.minCommit && !best.emergency()) {
			if (heldBack != best) {
				heldBack = best;
				lastReason = String.format(java.util.Locale.ROOT, "kept %s (minimum commitment %d t) over %s %.2f", current,
						current.minCommit, best, raw.get(best));
			}
			best = current;
		} else {
			heldBack = null;
		}
		// Bounded "mistake": occasionally take a close second choice, never for or against emergencies.
		String reason = null;
		if (best != current && !best.emergency() && !second.emergency() && second != Goal.IDLE
				&& bestScore - secondScore < 0.08 && rnd.chance(mistakeChance)) {
			best = second;
			reason = "variation: chose close alternative " + second;
		}
		if (best != current) {
			lastReason = (reason != null ? reason : String.format(java.util.Locale.ROOT, "%s %.2f replaces %s", best,
					raw.get(best), current)) + "; rejected: " + alternatives(best);
			current = best;
			since = tick;
			lastProgressTick = tick;
			bestProgress = Double.NEGATIVE_INFINITY;
		}
		return current;
	}

	/** The other goals with a non-zero score, best first (with suppression/hysteresis applied), for the trace. */
	private String alternatives(Goal chosen) {
		StringBuilder b = new StringBuilder();
		lastScores.entrySet().stream().filter(e -> e.getKey() != chosen && e.getValue() > 0.005)
				.sorted((x, y) -> Double.compare(y.getValue(), x.getValue())).limit(4).forEach(e -> {
					if (b.length() > 0) b.append(", ");
					b.append(e.getKey()).append(' ').append(String.format(java.util.Locale.ROOT, "%.2f", e.getValue()));
					Long until = suppressedUntil.get(e.getKey());
					if (until != null && until > since) b.append(" (suppressed: timed out)");
				});
		return b.length() == 0 ? "none" : b.toString();
	}

	private static double clamp01(double v) {
		return v < 0 ? 0 : (v > 1 ? 1 : v);
	}
}
