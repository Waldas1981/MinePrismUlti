package io.github.waldas1981.mineprism.core.agent;

import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.model.EntityView;
import io.github.waldas1981.mineprism.core.model.Snapshot;
import io.github.waldas1981.mineprism.core.math.Angles;
import java.util.Locale;

/** Picks the opponent according to the configured target mode, with stickiness to avoid flip-flopping. */
public final class TargetSelector {
	private static final double SWITCH_MARGIN = 0.25;

	private TargetSelector() {
	}

	public static boolean eligible(EntityView e, AgentConfig c, Snapshot s) {
		if (!e.isLiving() || e.health() <= 0) return false;
		if (c.respectTeams && e.sameTeam()) return false;
		double d = e.pos().distanceTo(s.self().pos());
		if (d > c.maxChaseRange) return false;
		return switch (c.targetMode) {
			case NEAREST_PLAYER, LOWEST_HEALTH_PLAYER, CROSSHAIR_PLAYER -> e.kind() == EntityView.Kind.PLAYER;
			case NAMED_PLAYER -> e.kind() == EntityView.Kind.PLAYER && !c.targetName.isEmpty()
					&& e.name().toLowerCase(Locale.ROOT).equals(c.targetName.toLowerCase(Locale.ROOT));
			case NEAREST_LIVING -> e.kind() == EntityView.Kind.PLAYER || e.kind() == EntityView.Kind.HOSTILE;
			case PRACTICE_DUMMY -> e.kind() != EntityView.Kind.PLAYER
					&& io.github.waldas1981.mineprism.core.practice.PracticeSetup.DUMMY_NAME.equals(e.name());
		};
	}

	/** Lower is better. */
	static double cost(EntityView e, AgentConfig c, Snapshot s) {
		return cost(e, c, s, false);
	}

	/** @param focus outnumbered: fight the one that dies first (see {@link Outnumbered#focusCost}) */
	static double cost(EntityView e, AgentConfig c, Snapshot s, boolean focus) {
		var self = s.self();
		double d = e.pos().distanceTo(self.pos());
		double cost = focus ? Outnumbered.focusCost(e, d) : switch (c.targetMode) {
			case LOWEST_HEALTH_PLAYER -> e.effectiveHealth() + d * 0.2;
			case CROSSHAIR_PLAYER -> Angles.angleToPoint(self.eye(), self.yaw(), self.pitch(), e.box().center()) / 10.0 + d * 0.05;
			default -> d;
		};
		if (!s.world().lineOfSight(self.eye(), e.eye())) cost += 6;
		if (d > c.maxEngageRange) cost += 20;
		return cost;
	}

	/**
	 * @param currentId currently tracked target id, or -1
	 * @return chosen target, or null if none is eligible
	 */
	public static EntityView select(Snapshot s, AgentConfig c, int currentId) {
		EntityView best = null, current = null;
		double bestCost = Double.MAX_VALUE, currentCost = Double.MAX_VALUE;
		// 1v2 focus only replaces the "nearest" modes; named / crosshair / lowest-health / practice choices stand.
		boolean focus = c.outnumberedTactics && (c.targetMode == AgentConfig.TargetMode.NEAREST_PLAYER
				|| c.targetMode == AgentConfig.TargetMode.NEAREST_LIVING) && Outnumbered.count(s, c) >= 2;
		for (EntityView e : s.entities()) {
			if (!eligible(e, c, s)) continue;
			double k = cost(e, c, s, focus);
			if (e.id() == currentId) {
				current = e;
				currentCost = k;
			}
			if (k < bestCost) {
				bestCost = k;
				best = e;
			}
		}
		if (current != null && best != current && bestCost > currentCost * (1 - SWITCH_MARGIN) - 0.5) return current;
		return best;
	}
}
