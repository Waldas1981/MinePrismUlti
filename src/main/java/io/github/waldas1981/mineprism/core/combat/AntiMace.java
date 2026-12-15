package io.github.waldas1981.mineprism.core.combat;

import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.EntityView;
import io.github.waldas1981.mineprism.core.model.SelfView;
import java.util.List;

/**
 * Defence against a mace smash from above. Mechanics (26.3 code, probes 6, 10, 11):
 * <ul>
 * <li>A smash needs the attacker's fall distance &gt; 1.5 and no gliding; the bonus grows with fall distance and is
 * not reduced by a low attack charge ({@link MeleeRules#maceBonus}).</li>
 * <li>{@code mace_smash} is not in {@code #bypasses_shield}, so a raised shield blocks it when the attacker is
 * within the shield's 90° horizontal angle. Blocking starts after the shield's block delay (5 ticks for the
 * vanilla shield).</li>
 * <li>Falling: {@code vy = (vy - 0.08) * 0.98}; horizontal air drag about 0.91 per tick.</li>
 * </ul>
 * The client does not see the attacker's fall distance, so it is estimated from the vertical speed (the fall it
 * takes to reach that speed from rest) plus the predicted remaining drop. That underestimates falls that started
 * with an upward launch (wind charge), so the threshold for acting is deliberately low.
 */
public final class AntiMace {
	public enum Response {
		NONE, DODGE, SHIELD, BRACE
	}

	/**
	 * @param attackerId     entity id
	 * @param ticksToHit     predicted ticks until the attacker is within reach of us
	 * @param predictedFall  estimated fall distance at that moment
	 * @param predictedBonus smash bonus at that fall (without enchantments)
	 * @param response       what to do
	 * @param dodgeDir       horizontal unit vector to run along for a dodge (else zero)
	 * @param faceYaw        yaw that faces the attacker horizontally (for the shield)
	 * @param reason         explanation for the decision log
	 */
	public record Threat(int attackerId, int ticksToHit, double predictedFall, double predictedBonus, Response response,
			Vec3d dodgeDir, double faceYaw, String reason) {
	}

	/** Reach of the attacker in blocks (survival entity reach). */
	public static final double ATTACKER_REACH = 3.0;
	/** Horizontal distance from the attacker's path that keeps us out of reach (reach + our half width + margin). */
	public static final double SAFE_HORIZONTAL = ATTACKER_REACH + 0.3 + 0.4;
	/** Our sprinting ground speed (blocks/tick), used conservatively for dodges. */
	public static final double SPRINT_SPEED = 0.26;
	public static final int SHIELD_DELAY_TICKS = 5;

	private AntiMace() {
	}

	/** Fall distance needed to reach vertical speed {@code vy} (negative) from rest, by stepping the physics. */
	public static double fallForSpeed(double vy) {
		double v = 0, fall = 0;
		for (int i = 0; i < 200 && v > vy; i++) {
			v = (v - 0.08) * 0.98;
			fall -= v;
		}
		return fall;
	}

	/**
	 * Assesses the most urgent mace threat among {@code entities} (players and hostile mobs holding a mace, above
	 * us and falling).
	 *
	 * @param hasShield      a usable shield is in the offhand (not on cooldown)
	 * @param canDodge       a quick check that running along the dodge direction is safe is done by the caller;
	 *                       pass {@code true} to allow dodges at all
	 * @param reactionTicks  our reaction delay; dodges and blocks must fit after it
	 */
	public static Threat assess(SelfView self, List<EntityView> entities, boolean hasShield, boolean canDodge,
			int reactionTicks) {
		Threat best = null;
		for (EntityView e : entities) {
			if (e.sameTeam() || !(e.kind() == EntityView.Kind.PLAYER || e.kind() == EntityView.Kind.HOSTILE)) continue;
			if (e.mainHand() == null || !e.mainHand().is("minecraft:mace")) continue;
			if (e.onGround() || e.velocity().y() > -0.1 || e.pos().y() < self.pos().y() + 1.0) continue;
			Threat t = assessOne(self, e, hasShield, canDodge, reactionTicks);
			if (t != null && (best == null || t.ticksToHit() < best.ticksToHit())) best = t;
		}
		return best;
	}

	static Threat assessOne(SelfView self, EntityView e, boolean hasShield, boolean canDodge, int reactionTicks) {
		double fall0 = fallForSpeed(e.velocity().y());
		double x = e.pos().x(), y = e.pos().y(), z = e.pos().z();
		double vx = e.velocity().x(), vy = e.velocity().y(), vz = e.velocity().z();
		double startY = y;
		int hit = -1;
		double fallAtHit = 0;
		for (int k = 1; k <= 40; k++) {
			vy = (vy - 0.08) * 0.98;
			vx *= 0.91;
			vz *= 0.91;
			x += vx;
			y += vy;
			z += vz;
			if (y < self.pos().y() - 1) break; // fell past us
			Vec3d eye = new Vec3d(x, y + e.eyeHeight(), z);
			if (self.box().distanceTo(eye) <= ATTACKER_REACH) {
				hit = k;
				fallAtHit = fall0 + (startY - y);
				break;
			}
		}
		if (hit < 0) return null;
		double bonus = MeleeRules.maceBonus(fallAtHit, false);
		if (bonus <= 0) return null; // only a normal hit: not a smash threat
		double dx = self.pos().x() - x, dz = self.pos().z() - z;
		double h = Math.hypot(dx, dz);
		double faceYaw = Math.toDegrees(Math.atan2(-(x - self.pos().x()), z - self.pos().z()));
		int usable = hit - reactionTicks;
		double needed = SAFE_HORIZONTAL - h;
		Vec3d dir = h > 0.05 ? new Vec3d(dx / h, 0, dz / h) : new Vec3d(1, 0, 0);
		if (canDodge && needed <= SPRINT_SPEED * Math.max(0, usable - 1)) {
			return new Threat(e.id(), hit, fallAtHit, bonus, Response.DODGE, dir, faceYaw, String.format(
					java.util.Locale.ROOT, "mace smash in ~%d t (fall ~%.1f, +%.0f dmg): dodge %.1f blocks", hit, fallAtHit,
					bonus, Math.max(0, needed)));
		}
		if (hasShield && usable >= SHIELD_DELAY_TICKS && h > 0.3) {
			return new Threat(e.id(), hit, fallAtHit, bonus, Response.SHIELD, Vec3d.ZERO, faceYaw, String.format(
					java.util.Locale.ROOT, "mace smash in ~%d t (fall ~%.1f, +%.0f dmg): shield toward it", hit, fallAtHit,
					bonus));
		}
		String why = !hasShield ? "no shield" : (h <= 0.3 ? "directly overhead (shield angle undefined)" : "too late to block");
		return new Threat(e.id(), hit, fallAtHit, bonus, canDodge && needed > 0 ? Response.DODGE : Response.BRACE, dir,
				faceYaw, String.format(java.util.Locale.ROOT, "mace smash in ~%d t (fall ~%.1f, +%.0f dmg): %s, %s", hit,
						fallAtHit, bonus, why, canDodge ? "partial dodge" : "brace"));
	}
}
