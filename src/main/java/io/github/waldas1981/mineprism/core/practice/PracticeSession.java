package io.github.waldas1981.mineprism.core.practice;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * One practice drill from start to report. The client feeds it one {@link Observation} per tick; the session decides
 * when the drill is over and what happened. It never touches Minecraft, so every end condition is unit-tested.
 */
public final class PracticeSession {
	public enum Outcome {
		RUNNING,
		/** MOB_FIGHT: every practice mob died. */
		WON,
		/** The player died. */
		DIED,
		/** FALL_CLUTCH / EDGE_KNOCKBACK: back on the ground (or in water) alive. */
		SURVIVED,
		/** EDGE_KNOCKBACK: fell past the platform instead of being caught. */
		FELL,
		TIME_UP,
		/** The drill could not be set up (no mob appeared, the teleport did not happen). */
		SETUP_FAILED,
		/** Ended from the panel, by leaving the world, or the agent stopped. */
		ABORTED
	}

	/** What the client saw this tick. */
	public record Observation(long tick, float health, boolean dead, double y, boolean onGround, boolean inWater,
			int dummiesAlive) {
	}

	/** Ticks the setup commands get before "nothing happened" counts as a failed setup. */
	static final int SETUP_GRACE = 60;
	/** Ticks standing on the platform before the edge drill's hit (short: the agent is already running). */
	static final int EDGE_WAIT = 10;
	/** Ticks back on the ground before a fall/edge drill counts as survived. */
	static final int SETTLE = 15;

	private final PracticeSetup setup;
	private final long startTick;
	private final float startHealth;
	private final double startY;
	private final Map<String, Long> countersBefore;
	private final Map<String, Long> actionsBefore;
	private Outcome outcome = Outcome.RUNNING;
	private String detail = "";
	private long endTick;
	private float endHealth, minHealth;
	private int maxDummies;
	private double peakY;
	private boolean airborne;
	private long groundSince = -1;
	private long knockTick = -1;
	private boolean knockDue;
	private long platformSince = -1;
	private Observation last;

	/**
	 * @param countersBefore the agent's technique counters at the start ({@code Agent#techniqueCounters})
	 * @param actionsBefore  the decision log's action counts at the start ({@code DecisionLog#actionCounts})
	 */
	public PracticeSession(PracticeSetup setup, long tick, float health, double y, Map<String, Long> countersBefore,
			Map<String, Long> actionsBefore) {
		this.setup = setup.copy().validate();
		this.startTick = tick;
		this.startHealth = health;
		this.minHealth = health;
		this.startY = y;
		this.peakY = y;
		this.countersBefore = new LinkedHashMap<>(countersBefore);
		this.actionsBefore = new LinkedHashMap<>(actionsBefore);
	}

	public PracticeSetup setup() {
		return setup;
	}

	public Outcome outcome() {
		return outcome;
	}

	public boolean running() {
		return outcome == Outcome.RUNNING;
	}

	/** Y of the edge drill's platform top (where the player stands). */
	public double platformTop() {
		return Math.floor(startY) + PracticeSetup.EDGE_HEIGHT;
	}

	/** True once, on the tick the edge drill's hit must be applied by the client. */
	public boolean takeKnockback() {
		boolean d = knockDue;
		knockDue = false;
		return d;
	}

	public void update(Observation o) {
		if (!running()) return;
		last = o;
		minHealth = Math.min(minHealth, o.health());
		long age = o.tick() - startTick;
		if (o.dead()) {
			end(o, Outcome.DIED, "you died");
			return;
		}
		if (age > setup.timeLimitSeconds * 20L) {
			end(o, Outcome.TIME_UP, "time limit of " + setup.timeLimitSeconds + " s reached");
			return;
		}
		switch (setup.drill) {
			case MOB_FIGHT -> {
				maxDummies = Math.max(maxDummies, o.dummiesAlive());
				if (maxDummies == 0 && age > SETUP_GRACE) {
					end(o, Outcome.SETUP_FAILED, "no practice mob appeared (were the commands blocked?)");
				} else if (maxDummies > 0 && o.dummiesAlive() == 0) {
					end(o, Outcome.WON, maxDummies + " practice mob" + (maxDummies == 1 ? "" : "s") + " defeated");
				}
			}
			case FALL_CLUTCH -> {
				peakY = Math.max(peakY, o.y());
				if (!airborne) {
					if (o.y() > startY + PracticeSetup.FALL_HEIGHT / 2.0) airborne = true;
					else if (age > SETUP_GRACE) end(o, Outcome.SETUP_FAILED, "the teleport up did not happen");
					return;
				}
				boolean down = (o.onGround() || o.inWater()) && o.y() < peakY - 5;
				if (!down) {
					groundSince = -1;
				} else if (groundSince < 0) {
					groundSince = o.tick();
				} else if (o.tick() - groundSince >= SETTLE) {
					end(o, Outcome.SURVIVED, String.format(Locale.ROOT, "landed after %.0f blocks", peakY - o.y()));
				}
			}
			case EDGE_KNOCKBACK -> {
				double top = platformTop();
				boolean onPlatformLevel = o.onGround() && Math.abs(o.y() - top) < 0.1;
				if (knockTick < 0) {
					if (!onPlatformLevel) {
						platformSince = -1;
						if (age > SETUP_GRACE) end(o, Outcome.SETUP_FAILED, "not standing on the drill platform");
						return;
					}
					if (platformSince < 0) platformSince = o.tick();
					if (o.tick() - platformSince >= EDGE_WAIT) {
						knockTick = o.tick();
						knockDue = true;
					}
					return;
				}
				if (o.y() < top - 6) {
					end(o, Outcome.FELL, "fell past the platform: no catch");
				} else if (o.onGround() && o.tick() - knockTick > 10) {
					if (groundSince < 0) groundSince = o.tick();
					else if (o.tick() - groundSince >= SETTLE) {
						end(o, Outcome.SURVIVED, onPlatformLevel ? "caught on the platform level"
								: String.format(Locale.ROOT, "caught %.1f blocks below the platform", top - o.y()));
					}
				} else {
					groundSince = -1;
				}
			}
		}
	}

	/** Ends the drill from outside (panel button, world left, agent stopped). */
	public void abort(long tick, String why) {
		if (!running()) return;
		outcome = Outcome.ABORTED;
		detail = why;
		endTick = tick;
		endHealth = last == null ? startHealth : last.health();
	}

	private void end(Observation o, Outcome out, String why) {
		outcome = out;
		detail = why;
		endTick = o.tick();
		endHealth = o.health();
	}

	/** Positive differences {@code after - before}, in the order of {@code after}. */
	static Map<String, Long> used(Map<String, Long> before, Map<String, Long> after) {
		Map<String, Long> out = new LinkedHashMap<>();
		for (Map.Entry<String, Long> e : after.entrySet()) {
			long d = e.getValue() - before.getOrDefault(e.getKey(), 0L);
			if (d > 0) out.put(e.getKey(), d);
		}
		return out;
	}

	/**
	 * The report: outcome, time, health, and every technique the agent used during the drill (its counters and the
	 * decision log's actions, as differences from the start).
	 */
	public List<String> report(Map<String, Long> countersAfter, Map<String, Long> actionsAfter) {
		List<String> out = new ArrayList<>();
		out.add("Practice " + setup.drill.name().toLowerCase(Locale.ROOT).replace('_', ' ') + ": " + outcome.name()
				+ " - " + detail);
		out.add(String.format(Locale.ROOT, "Setup: %s. Time %.1f s. Health %.1f -> %.1f (lowest %.1f).", setup.describe(),
				(endTick - startTick) / 20.0, startHealth, endHealth, minHealth));
		Map<String, Long> techniques = used(countersBefore, countersAfter);
		out.add(techniques.isEmpty() ? "Technique counters: none used."
				: "Technique counters: " + join(techniques) + ".");
		Map<String, Long> actions = used(actionsBefore, actionsAfter);
		out.add(actions.isEmpty() ? "Actions: none logged." : "Actions: " + join(actions) + ".");
		return out;
	}

	private static String join(Map<String, Long> m) {
		StringBuilder b = new StringBuilder();
		for (Map.Entry<String, Long> e : m.entrySet()) {
			if (b.length() > 0) b.append(", ");
			b.append(e.getKey()).append(" x").append(e.getValue());
		}
		return b.toString();
	}
}
