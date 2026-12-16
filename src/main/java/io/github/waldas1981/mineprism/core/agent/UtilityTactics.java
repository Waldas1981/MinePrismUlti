package io.github.waldas1981.mineprism.core.agent;

import io.github.waldas1981.mineprism.core.blocks.BlockTraits;
import io.github.waldas1981.mineprism.core.combat.ExplosionModel;
import io.github.waldas1981.mineprism.core.math.Box;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.EntityView;
import io.github.waldas1981.mineprism.core.model.Snapshot;
import io.github.waldas1981.mineprism.core.model.WorldView;
import io.github.waldas1981.mineprism.core.nav.Pos;

/**
 * Pure helpers for the utility techniques players use besides the sword: bed bombs, fishing-rod hooks, snowball
 * pokes and totem double-handing. The agent ({@code Agent#bedBomb}, {@code Agent#utilityThrow}) decides when.
 *
 * <p>Mechanics (26.3 code, probe round 18, {@code docs/research/api-notes-26.3.md}): a bed used where the bed rule
 * forbids sleeping explodes at the clicked block's centre with power 5 and fire. {@code BedItem} places the foot in
 * the clicked-on cell and the head one block further in the player's horizontal facing; both cells must be
 * replaceable and the bed's collision box must not overlap an entity. The fishing hook pulls a hooked entity by
 * {@code (owner - hook) * 0.1} when reeled in. Snowballs and eggs deal 0 damage to players.
 */
public final class UtilityTactics {
	private UtilityTactics() {
	}

	/** Horizontal facing of a yaw as {dx, dz} ({@code Direction.fromYRot}: 0 = south +z, 90 = west -x). */
	public static int[] facing(double yawDeg) {
		double y = Math.toRadians(yawDeg);
		double fx = -Math.sin(y), fz = Math.cos(y);
		if (Math.abs(fx) > Math.abs(fz)) return new int[] {fx > 0 ? 1 : -1, 0};
		return new int[] {0, fz > 0 ? 1 : -1};
	}

	/** A bed placement: click the top face of {@code support}; the bed's foot goes into {@code foot}, head into {@code head}. */
	public record BedPlan(Pos support, Pos foot, Pos head, Vec3d hit, ExplosiveTactics.Evaluation evaluation) {
	}

	private static boolean overlaps(Box a, Box b) {
		return a.maxX() > b.minX() && a.minX() < b.maxX() && a.maxY() > b.minY() && a.minY() < b.maxY()
				&& a.maxZ() > b.minZ() && a.minZ() < b.maxZ();
	}

	private static boolean occupied(Snapshot snap, Pos c) {
		Box cell = new Box(c.x(), c.y(), c.z(), c.x() + 1, c.y() + 0.5625, c.z() + 1);
		if (overlaps(cell, snap.self().box())) return true;
		for (EntityView e : snap.entities()) {
			if (e.kind() == EntityView.Kind.ITEM || e.kind() == EntityView.Kind.PROJECTILE) continue;
			if (overlaps(cell, e.box())) return true;
		}
		return false;
	}

	/**
	 * Best bed placement next to the enemy: the foot in a free cell beside the enemy's feet (standing on solid
	 * ground), the head one block further along the facing we will have while clicking, worth detonating (power 5
	 * at the foot's centre, the cell we will click). Null if none.
	 */
	public static BedPlan bedPlacement(Snapshot snap, EntityView enemy, double reach) {
		WorldView w = snap.world();
		Vec3d eye = snap.self().eye();
		Pos feet = Pos.of(enemy.pos());
		int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, -1}, {1, -1}, {-1, 1}};
		BedPlan best = null;
		double bestGain = 0;
		for (int[] d : dirs) {
			Pos foot = feet.offset(d[0], 0, d[1]);
			Pos support = foot.offset(0, -1, 0);
			Vec3d hit = new Vec3d(support.x() + 0.5, support.y() + 1.0, support.z() + 0.5);
			if (hit.distanceTo(eye) > reach || !w.lineOfSight(eye, hit.add(0, 0.05, 0))) continue;
			if (!w.isStandable(support.x(), support.y(), support.z())) continue;
			int[] f = facing(io.github.waldas1981.mineprism.core.math.Angles.yawTo(eye, hit));
			Pos head = foot.offset(f[0], 0, f[1]);
			BlockTraits ft = w.traitsAt(foot.x(), foot.y(), foot.z()), ht = w.traitsAt(head.x(), head.y(), head.z());
			if (!ft.replaceable() || !ht.replaceable() || ft.hazardous() || ht.hazardous()) continue;
			if (occupied(snap, foot) || occupied(snap, head)) continue;
			ExplosiveTactics.Evaluation ev = ExplosiveTactics.evaluate(snap, enemy,
					new Vec3d(foot.x() + 0.5, foot.y() + 0.5, foot.z() + 0.5), ExplosionModel.BED_POWER);
			if (!ev.worth()) continue;
			double gain = ev.enemyDamage() - ev.selfDamage();
			if (gain > bestGain) {
				bestGain = gain;
				best = new BedPlan(support, foot, head, hit, ev);
			}
		}
		return best;
	}

	/** A placed bed block within reach near the enemy (to click), or null. */
	public static Pos nearbyBed(Snapshot snap, EntityView enemy, double reach) {
		WorldView w = snap.world();
		Vec3d eye = snap.self().eye();
		Pos c = Pos.of(enemy.pos());
		Pos best = null;
		double bestD = Double.MAX_VALUE;
		for (int dx = -2; dx <= 2; dx++)
			for (int dz = -2; dz <= 2; dz++)
				for (int dy = -1; dy <= 1; dy++) {
					Pos p = c.offset(dx, dy, dz);
					if (!w.traitsAt(p.x(), p.y(), p.z()).id().endsWith("_bed")) continue;
					Vec3d top = new Vec3d(p.x() + 0.5, p.y() + 0.5625, p.z() + 0.5);
					double d = top.distanceTo(eye);
					if (d <= reach && d < bestD) {
						bestD = d;
						best = p;
					}
				}
		return best;
	}

	/** Fishing rod: cast band (blocks to the target) and the delay before reeling in. */
	public static final double ROD_MIN = 3.5, ROD_MAX = 12;
	/** Ticks between two casts (a human re-casts about every 1.5-2 s). */
	public static final int ROD_INTERVAL = 30;
	/** Snowball band and interval. */
	public static final double SNOWBALL_MIN = 5, SNOWBALL_MAX = 20;
	public static final int SNOWBALL_INTERVAL = 10;

	/** Reel in this many ticks after the cast: the hook's flight time plus one (it then pulls a hooked target). */
	public static int reelDelay(int flightTicks) {
		return Math.max(4, Math.min(25, flightTicks + 1));
	}

	/** Whether to cast now: in the band, line of sight, our melee charge not ready, not too soon after the last cast. */
	public static boolean shouldCast(double dist, boolean visible, double strength, long sinceLastCast) {
		return visible && dist >= ROD_MIN && dist <= ROD_MAX && strength < 0.9 && sinceLastCast >= ROD_INTERVAL;
	}

	public static boolean shouldThrowSnowball(double dist, boolean visible, long sinceLast) {
		return visible && dist >= SNOWBALL_MIN && dist <= SNOWBALL_MAX && sinceLast >= SNOWBALL_INTERVAL;
	}

	/**
	 * Double-handing (crystal PvP): at low health with an explosion threat and two or more totems, keep a second
	 * totem in the main hand. {@code checkTotemDeathProtection} checks the main hand first, then the off hand.
	 */
	public static boolean doubleHand(double effectiveHealth, int totems, boolean offhandTotem, boolean explosionThreat,
			boolean attackReady) {
		return effectiveHealth <= 8 && totems >= 2 && offhandTotem && explosionThreat && !attackReady;
	}
}
