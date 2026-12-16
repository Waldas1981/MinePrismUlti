package io.github.waldas1981.mineprism.core.agent;

import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.EntityView;
import io.github.waldas1981.mineprism.core.model.Snapshot;

/**
 * 1v2 (outnumbered) play the way most players do it (user clutch list #87, #88, #94, #95):
 * <ul>
 * <li><b>Isolate / focus</b> (#87): with two or more opponents close, fight the one that dies first (lowest
 * effective health, distance as a tie-break) instead of the nearest, and stick to it.</li>
 * <li><b>Line up / cornering</b> (#95): strafe round the target toward the side away from the second opponent, so
 * the target stands between us and them: the second one has to walk round (and their hits are blocked by their
 * own team-mate's body for line-of-sight attacks).</li>
 * <li><b>Snowball disrupt</b> (#94): while our own hit is recharging, throw a snowball at the second opponent when
 * they close in, to knock them back and break their sprint.</li>
 * <li><b>Pearl split</b> (#88): the planner already escapes (pearl away) at critical health when more than one
 * enemy is near ({@code UtilityPlanner}: escape 0.85 when {@code nearbyEnemies > 1}).</li>
 * </ul>
 */
public final class Outnumbered {
	private Outnumbered() {
	}

	/** Radius in which a second opponent counts. */
	public static final double RADIUS = 10;
	/** Snowball disrupt band (blocks to the second opponent). */
	public static final double DISRUPT_MIN = 3.5, DISRUPT_MAX = 14;

	/** Eligible opponents within {@link #RADIUS}. */
	public static int count(Snapshot s, AgentConfig c) {
		int n = 0;
		for (EntityView e : s.entities()) {
			if (TargetSelector.eligible(e, c, s) && e.pos().distanceTo(s.self().pos()) < RADIUS) n++;
		}
		return n;
	}

	/** The closest eligible opponent other than {@code target} within {@link #RADIUS}, or null. */
	public static EntityView second(Snapshot s, AgentConfig c, EntityView target) {
		if (target == null) return null;
		EntityView best = null;
		double bestD = RADIUS;
		for (EntityView e : s.entities()) {
			if (e.id() == target.id() || !TargetSelector.eligible(e, c, s)) continue;
			double d = e.pos().distanceTo(s.self().pos());
			if (d < bestD) {
				bestD = d;
				best = e;
			}
		}
		return best;
	}

	/** Focus cost when outnumbered (lower is better): who dies first, then who is closer. */
	public static double focusCost(EntityView e, double dist) {
		return e.effectiveHealth() + dist * 0.5;
	}

	/**
	 * Angle in degrees at our position between the target and the second opponent: 0 = the second is hidden right
	 * behind the target, 180 = they are on both sides of us (the worst case).
	 */
	public static double screenAngle(Vec3d self, Vec3d target, Vec3d second) {
		Vec3d a = target.sub(self).horizontal(), b = second.sub(self).horizontal();
		if (a.length() < 1e-6 || b.length() < 1e-6) return 0;
		double cos = Math.max(-1, Math.min(1, a.dot(b) / (a.length() * b.length())));
		return Math.toDegrees(Math.acos(cos));
	}

	/**
	 * Unit sideways direction (perpendicular to the line to the target) that moves us round the target toward the
	 * spot behind it as seen from the second opponent, or {@link Vec3d#ZERO} when we are already lined up (within
	 * 25 degrees).
	 */
	public static Vec3d lineUpStep(Vec3d self, Vec3d target, Vec3d second) {
		if (screenAngle(self, target, second) < 25) return Vec3d.ZERO;
		Vec3d away = target.sub(second).horizontal();
		Vec3d toTarget = target.sub(self).horizontal();
		if (away.length() < 1e-3 || toTarget.length() < 1e-3) return Vec3d.ZERO;
		Vec3d ideal = target.add(away.normalize().scale(Math.max(2.5, toTarget.length())));
		Vec3d toIdeal = ideal.sub(self).horizontal();
		Vec3d radial = toTarget.normalize();
		Vec3d lateral = toIdeal.sub(radial.scale(toIdeal.dot(radial)));
		if (lateral.length() < 0.2) {
			// Exactly opposite (the second right behind us): either side works; pick a fixed one.
			lateral = new Vec3d(-radial.z(), 0, radial.x());
		}
		return lateral.normalize();
	}

	/** Whether the second opponent is closing in on us (horizontal speed toward us above 0.05 a tick). */
	public static boolean closingIn(Vec3d self, EntityView second) {
		Vec3d toUs = self.sub(second.pos()).horizontal();
		if (toUs.length() < 1e-6 || second.velocity() == null) return false;
		return second.velocity().horizontal().dot(toUs.normalize()) > 0.05;
	}
}
