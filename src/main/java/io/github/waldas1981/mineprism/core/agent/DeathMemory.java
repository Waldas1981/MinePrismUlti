package io.github.waldas1981.mineprism.core.agent;

import java.util.EnumMap;
import java.util.Map;

/**
 * "Don't die the same way twice." The agent records the state of its last living tick; when it dies, the cause is
 * classified from those clues and remembered for the rest of the game session (the agent object outlives
 * start/stop). Each remembered cause makes the {@link RiskGate} more careful about that cause next time:
 * <ul>
 * <li>{@link Cause#MELEE}: the safety margin grows by 0.25 per death (max +1.0).</li>
 * <li>{@link Cause#OUTNUMBERED}: being short of the margin against two or more enemies is a retreat on its own.</li>
 * <li>{@link Cause#EXPLOSION}: explosive damage counts 1.5× (2× after two deaths).</li>
 * <li>{@link Cause#FALL}, {@link Cause#VOID}, {@link Cause#LAVA_FIRE}: recorded and reported; fall saves and
 * hazard recovery already run every tick, so there is nothing to tighten in the gate.</li>
 * </ul>
 */
public final class DeathMemory {
	public enum Cause {
		VOID, LAVA_FIRE, EXPLOSION, FALL, OUTNUMBERED, MELEE, UNKNOWN
	}

	/**
	 * State of the last living tick.
	 *
	 * @param belowWorld       feet below the dimension's minimum build height
	 * @param nearestExplosive distance to the nearest end crystal / primed TNT (or +inf); explosions within 8
	 *                         blocks right before death count
	 * @param nearestEnemy     distance to the nearest hostile player/mob (or +inf)
	 */
	public record Clues(boolean belowWorld, double fallDistance, boolean inLava, boolean onFire, double health,
			double nearestExplosive, int enemiesNear, double nearestEnemy) {
	}

	private final Map<Cause, Integer> deaths = new EnumMap<>(Cause.class);

	public static Cause classify(Clues c) {
		if (c == null) return Cause.UNKNOWN;
		if (c.belowWorld()) return Cause.VOID;
		if (c.inLava() || (c.onFire() && c.nearestEnemy() > 4.5)) return Cause.LAVA_FIRE;
		if (c.nearestExplosive() <= 8) return Cause.EXPLOSION;
		// Fall damage = floor(fd - 3); a fall that could take the whole remaining health is the cause.
		if (c.fallDistance() > 3 && Math.floor(c.fallDistance() - 3) >= c.health()) return Cause.FALL;
		if (c.enemiesNear() >= 2 && c.nearestEnemy() <= 6) return Cause.OUTNUMBERED;
		if (c.enemiesNear() >= 1 && c.nearestEnemy() <= 6) return Cause.MELEE;
		if (c.fallDistance() > 3) return Cause.FALL;
		return Cause.UNKNOWN;
	}

	public Cause record(Clues c) {
		Cause cause = classify(c);
		deaths.merge(cause, 1, Integer::sum);
		return cause;
	}

	public int count(Cause c) {
		return deaths.getOrDefault(c, 0);
	}

	public int total() {
		int n = 0;
		for (int v : deaths.values()) n += v;
		return n;
	}

	public double margin() {
		return RiskGate.MARGIN + 0.25 * Math.min(4, count(Cause.MELEE));
	}

	public double blastWeight() {
		return 1.0 + 0.5 * Math.min(2, count(Cause.EXPLOSION));
	}

	public boolean retreatWhenOutnumbered() {
		return count(Cause.OUTNUMBERED) > 0;
	}

	/** One line for the log, e.g. "melee 2, explosion 1". */
	public String summary() {
		if (deaths.isEmpty()) return "no deaths";
		StringBuilder sb = new StringBuilder();
		for (Map.Entry<Cause, Integer> e : deaths.entrySet()) {
			if (sb.length() > 0) sb.append(", ");
			sb.append(e.getKey().name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ')).append(' ').append(e.getValue());
		}
		return sb.toString();
	}

	public void clear() {
		deaths.clear();
	}
}
