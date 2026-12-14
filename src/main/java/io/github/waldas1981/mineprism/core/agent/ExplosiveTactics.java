package io.github.waldas1981.mineprism.core.agent;

import io.github.waldas1981.mineprism.core.blocks.BlockTraits;
import io.github.waldas1981.mineprism.core.combat.DamageModel;
import io.github.waldas1981.mineprism.core.combat.ExplosionModel;
import io.github.waldas1981.mineprism.core.math.Box;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.EntityView;
import io.github.waldas1981.mineprism.core.model.SelfView;
import io.github.waldas1981.mineprism.core.model.Snapshot;
import io.github.waldas1981.mineprism.core.model.WorldView;
import io.github.waldas1981.mineprism.core.nav.Pos;

/**
 * Candidate generation and safety evaluation for end-crystal and respawn-anchor play. Every detonation is gated
 * by {@link ExplosionModel#worthDetonating}: the estimated self damage (own armour known exactly, Blast
 * Protection read from worn items) must leave a safety margin, and the estimated enemy damage (enemy
 * enchantments unknown → assumed Protection IV-equivalent EPF 16 to stay conservative) must clearly exceed it.
 */
public final class ExplosiveTactics {
	public static final double SELF_SAFETY_MARGIN = 4.0;
	/** Assumed enemy enchantment protection factor against explosions (unknown to the client). */
	public static final double ASSUMED_ENEMY_EPF = 16.0;

	private ExplosiveTactics() {
	}

	public record Evaluation(Vec3d center, double selfDamage, double enemyDamage, boolean worth) {
	}

	public static double selfEpf(SelfView s) {
		int prot = 0, blast = 0;
		for (int i = 36; i <= 39; i++) {
			prot += s.slot(i).enchant("minecraft:protection");
			blast += s.slot(i).enchant("minecraft:blast_protection");
		}
		return DamageModel.epf(DamageModel.Kind.EXPLOSION, prot, blast, 0, 0, 0);
	}

	public static Evaluation evaluate(Snapshot snap, EntityView enemy, Vec3d center, double power) {
		SelfView s = snap.self();
		WorldView w = snap.world();
		double selfExposure = w.exposure(center, s.box());
		double selfDmg = ExplosionModel.playerDamage(power, center, s.pos(), selfExposure, s.armor(), s.toughness(),
				selfEpf(s), s.effectAmplifier("minecraft:resistance"), snap.difficulty());
		double enemyExposure = w.exposure(center, enemy.box());
		// Enemy toughness is unknown; assume diamond-like toughness 8 (conservative for damage dealt).
		double enemyDmg = ExplosionModel.playerDamage(power, center, enemy.pos(), enemyExposure, enemy.armor(), 8.0,
				ASSUMED_ENEMY_EPF, -1, snap.difficulty());
		boolean worth = ExplosionModel.worthDetonating(selfDmg, s.effectiveHealth(), enemyDmg, SELF_SAFETY_MARGIN);
		return new Evaluation(center, selfDmg, enemyDmg, worth);
	}

	/** Best existing crystal to break (entity id), or -1. */
	public static int bestCrystalToBreak(Snapshot snap, EntityView enemy, double reach) {
		int best = -1;
		double bestGain = 0;
		Vec3d eye = snap.self().eye();
		for (EntityView e : snap.entities()) {
			if (e.kind() != EntityView.Kind.END_CRYSTAL) continue;
			if (e.box().distanceTo(eye) > reach) continue;
			Evaluation ev = evaluate(snap, enemy, e.pos(), ExplosionModel.END_CRYSTAL_POWER);
			if (!ev.worth()) continue;
			double gain = ev.enemyDamage() - ev.selfDamage();
			if (gain > bestGain) {
				bestGain = gain;
				best = e.id();
			}
		}
		return best;
	}

	/** A block to use an item on. */
	public record Placement(Pos block, int face, Vec3d hitPoint, Evaluation evaluation) {
	}

	private static boolean entityBlocks(Snapshot snap, Box box) {
		for (EntityView e : snap.entities()) {
			if (e.kind() == EntityView.Kind.ITEM) continue;
			Box b = e.box();
			if (b.maxX() > box.minX() && b.minX() < box.maxX() && b.maxY() > box.minY() && b.minY() < box.maxY()
					&& b.maxZ() > box.minZ() && b.minZ() < box.maxZ())
				return true;
		}
		Box sb = snap.self().box();
		return sb.maxX() > box.minX() && sb.minX() < box.maxX() && sb.maxY() > box.minY() && sb.minY() < box.maxY()
				&& sb.maxZ() > box.minZ() && sb.minZ() < box.maxZ();
	}

	/**
	 * Obsidian/bedrock block within reach whose top can host a crystal that is worth detonating.
	 * Mirrors {@code EndCrystalItem#useOn}: base must be obsidian or bedrock, block above empty, and no entity in
	 * the 1×2×1 box above.
	 */
	public static Placement bestCrystalPlacement(Snapshot snap, EntityView enemy, double reach) {
		WorldView w = snap.world();
		Vec3d eye = snap.self().eye();
		Pos c = Pos.of(enemy.pos());
		Placement best = null;
		double bestGain = 0;
		for (int dx = -3; dx <= 3; dx++) {
			for (int dz = -3; dz <= 3; dz++) {
				for (int dy = -2; dy <= 1; dy++) {
					Pos base = c.offset(dx, dy, dz);
					BlockTraits t = w.traitsAt(base.x(), base.y(), base.z());
					if (!t.id().equals("minecraft:obsidian") && !t.id().equals("minecraft:bedrock")) continue;
					if (w.traitsAt(base.x(), base.y() + 1, base.z()).collision() != 0) continue;
					if (!w.traitsAt(base.x(), base.y() + 1, base.z()).id().equals("minecraft:air")) continue;
					Vec3d hit = new Vec3d(base.x() + 0.5, base.y() + 1.0, base.z() + 0.5);
					if (hit.distanceTo(eye) > reach) continue;
					if (!w.lineOfSight(eye, hit.add(0, 0.05, 0))) continue;
					Box above = new Box(base.x(), base.y() + 1, base.z(), base.x() + 1, base.y() + 3, base.z() + 1);
					if (entityBlocks(snap, above)) continue;
					Evaluation ev = evaluate(snap, enemy, hit, ExplosionModel.END_CRYSTAL_POWER);
					if (!ev.worth()) continue;
					double gain = ev.enemyDamage() - ev.selfDamage();
					if (gain > bestGain) {
						bestGain = gain;
						best = new Placement(base, 1, hit, ev);
					}
				}
			}
		}
		return best;
	}

	/**
	 * Where to place a supporting block (obsidian for crystals, or a respawn anchor) next to the enemy: an empty,
	 * non-occupied block adjacent to the enemy's feet, placed against the top face of the solid block below it.
	 */
	public static Placement supportPlacement(Snapshot snap, EntityView enemy, double reach) {
		WorldView w = snap.world();
		Vec3d eye = snap.self().eye();
		Pos feet = Pos.of(enemy.pos());
		int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, -1}, {1, -1}, {-1, 1}};
		Placement best = null;
		double bestDist = Double.MAX_VALUE;
		for (int[] d : dirs) {
			Pos target = feet.offset(d[0], 0, d[1]);
			Pos below = target.offset(0, -1, 0);
			if (!w.traitsAt(target.x(), target.y(), target.z()).replaceable()) continue;
			if (!w.isStandable(below.x(), below.y(), below.z())) continue;
			Vec3d hit = new Vec3d(below.x() + 0.5, below.y() + 1.0, below.z() + 0.5);
			double dist = hit.distanceTo(eye);
			if (dist > reach || !w.lineOfSight(eye, hit.add(0, 0.05, 0))) continue;
			Box box = new Box(target.x(), target.y(), target.z(), target.x() + 1, target.y() + 1, target.z() + 1);
			if (entityBlocks(snap, box)) continue;
			if (dist < bestDist) {
				bestDist = dist;
				best = new Placement(below, 1, hit, null);
			}
		}
		return best;
	}

	/** Finds a respawn anchor within reach near the enemy (for charging / detonating). */
	public static Pos nearbyAnchor(Snapshot snap, EntityView enemy, double reach) {
		WorldView w = snap.world();
		Vec3d eye = snap.self().eye();
		Pos c = Pos.of(enemy.pos());
		for (int dx = -2; dx <= 2; dx++)
			for (int dz = -2; dz <= 2; dz++)
				for (int dy = -1; dy <= 1; dy++) {
					Pos p = c.offset(dx, dy, dz);
					if (w.respawnAnchorCharge(p.x(), p.y(), p.z()) < 0) continue;
					if (p.center().distanceTo(eye) <= reach) return p;
				}
		return null;
	}
}
