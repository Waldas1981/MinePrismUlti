package io.github.waldas1981.mineprism.core.agent;

import io.github.waldas1981.mineprism.core.blocks.BlockTraits;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.SelfView;
import io.github.waldas1981.mineprism.core.model.WorldView;
import io.github.waldas1981.mineprism.core.nav.Pos;
import io.github.waldas1981.mineprism.core.place.PlacementEngine;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Block clutches: catching yourself with building blocks when a fall or knockback would end in the void or in fall
 * damage (user clutch list #1–10, #66–69, #83). Pure decision code: it predicts the player's path with vanilla air
 * physics and plans placements through {@link PlacementEngine} (the same support/face/reach/visibility rules the
 * other placements use). The Minecraft layer then only clicks when the real crosshair is on the planned face.
 *
 * <p>Plans:
 * <ul>
 * <li><b>CATCH</b>: a block under the predicted path, placed before the feet pass its top. When no existing block
 * can support it, a chain of up to {@code maxChain} blocks is built outward from the nearest solid block (single,
 * double, triple, quad "extension").</li>
 * <li><b>WALL</b> ("block reset"): knockback on the ground that would carry the player over an edge; a block is
 * placed on the floor in the path so the body collides with it and stops before the edge.</li>
 * <li><b>BRIDGE</b>: standing on a lone block over a drop after a catch: place blocks toward the nearest land and
 * walk back while sneaking (sneaking stops vanilla walking off an edge).</li>
 * </ul>
 *
 * <p>Physics used for the prediction (vanilla {@code LivingEntity.travel}, values from the 26.3 code, see
 * {@code docs/research/api-notes-26.3.md}): each tick the position moves by the velocity, then
 * {@code vy = (vy - 0.08) * 0.98} and the horizontal velocity is multiplied by 0.91 in the air (by 0.546 = 0.6 ×
 * 0.91 on ordinary ground). Player input and collisions other than the landing are ignored, so the prediction is
 * re-done every tick. Fall damage follows {@link FallClutch#predictedDamage}.
 *
 * <p>Placement rate: at most one block every {@link #PLACE_INTERVAL} ticks (10 per second, a fast human click
 * rate). This is a modelling choice of the mod, not a game rule.
 */
public final class EdgeClutch {
	private EdgeClutch() {
	}

	public static final double GRAVITY = 0.08, DRAG_Y = 0.98, AIR_DRAG = 0.91, GROUND_DRAG = 0.546;
	public static final double HALF_WIDTH = 0.3, HEIGHT = 1.8;
	/** Ticks between two block placements of one clutch (see class comment). */
	public static final int PLACE_INTERVAL = 2;
	/** Prediction horizon in ticks and the depth searched for ground below. */
	public static final int HORIZON = 40, DEPTH = 48;

	public enum Kind {
		NONE, CATCH, WALL, BRIDGE
	}

	/**
	 * @param kind     what kind of plan
	 * @param chain    cells to fill, in placement order (the last one is the block that stops the player)
	 * @param first    how to place {@code chain.get(0)} now; null if it cannot be placed from here
	 * @param ticks    ticks left before the plan is too late (CATCH/WALL), 0 for BRIDGE
	 * @param landingY Y of the top the player is expected to stand on afterwards (NaN for WALL)
	 * @param reason   short human-readable explanation for the decision log
	 * @param aimEye   the eye position {@code first} was planned from: the current eye, or where the eye will be a few
	 *                 ticks later when the face only becomes visible then (pre-aim from there, not from now)
	 */
	public record Plan(Kind kind, List<Pos> chain, PlacementEngine.Placement first, int ticks, double landingY,
			String reason, Vec3d aimEye) {
		public static final Plan NONE = new Plan(Kind.NONE, List.of(), null, 0, Double.NaN, "", null);
	}

	/** Where a predicted path ends. {@code ground} NaN = no ground found (void or deeper than {@link #DEPTH}). */
	public record Landing(int tick, Vec3d pos, double ground, double apexY, int damage, boolean overFloorAtStart,
			List<Vec3d> path) {
		public boolean voidBelow() {
			return Double.isNaN(ground);
		}
	}

	// ------------------------------------------------------------------------------------------- prediction

	/** Highest standable top under the player's box (four corner columns) at or below {@code y}, or NaN. */
	public static double groundUnderBox(WorldView w, Vec3d feet, double y, int depth) {
		double best = Double.NaN;
		for (double dx : new double[] {-HALF_WIDTH + 1e-3, HALF_WIDTH - 1e-3}) {
			for (double dz : new double[] {-HALF_WIDTH + 1e-3, HALF_WIDTH - 1e-3}) {
				double g = w.groundBelow(feet.x() + dx, y, feet.z() + dz, depth);
				if (!Double.isNaN(g) && (Double.isNaN(best) || g > best)) best = g;
			}
		}
		return best;
	}

	/** Predicts the path from the current state until the feet reach the ground under them (or the horizon). */
	public static Landing predict(WorldView w, Vec3d pos, Vec3d vel, boolean onGround, double fallDistance) {
		List<Vec3d> path = new ArrayList<>();
		Vec3d p = pos;
		double vx = vel.x(), vy = vel.y(), vz = vel.z();
		if (onGround && vy < 0) vy = 0;
		double apex = p.y();
		double startGround = groundUnderBox(w, p, p.y() + 0.01, 3);
		boolean overFloor = !Double.isNaN(startGround) && p.y() - startGround < 1.2;
		for (int k = 1; k <= HORIZON; k++) {
			double floorHere = groundUnderBox(w, p, p.y() + 0.01, 2);
			boolean grounded = !Double.isNaN(floorHere) && p.y() - floorHere < 0.05 && vy <= 0;
			Vec3d next = p.add(vx, grounded ? 0 : vy, vz);
			double ground = groundUnderBox(w, next, Math.max(p.y(), next.y()) + 0.01, DEPTH);
			if (!Double.isNaN(ground) && next.y() <= ground && !grounded) {
				Vec3d land = new Vec3d(next.x(), ground, next.z());
				path.add(land);
				return new Landing(k, land, ground, apex, damage(fallDistance, apex, ground, w, land), overFloor, path);
			}
			if (grounded && !Double.isNaN(ground) && Math.abs(ground - floorHere) < 0.05) {
				next = new Vec3d(next.x(), floorHere, next.z());
			}
			path.add(next);
			p = next;
			apex = Math.max(apex, p.y());
			if (grounded && !Double.isNaN(groundUnderBox(w, p, p.y() + 0.01, 2))
					&& p.y() - groundUnderBox(w, p, p.y() + 0.01, 2) < 0.05) {
				vx *= GROUND_DRAG;
				vz *= GROUND_DRAG;
				vy = 0;
				if (Math.hypot(vx, vz) < 0.003) {
					return new Landing(k, p, p.y(), apex, 0, overFloor, path); // came to rest on the floor
				}
			} else {
				vy = (vy - GRAVITY) * DRAG_Y;
				// Vanilla picks the friction before moving: a hit taken on the ground (on the ground last tick) is
				// slowed by the block's friction after its first move although the player is then in the air.
				double drag = k == 1 && onGround ? GROUND_DRAG : AIR_DRAG;
				vx *= drag;
				vz *= drag;
			}
		}
		double ground = groundUnderBox(w, p, p.y() + 0.01, DEPTH);
		return new Landing(HORIZON, p, ground, apex, Double.isNaN(ground) ? -1 : damage(fallDistance, apex, ground, w, p),
				overFloor, path);
	}

	private static int damage(double fallDistance, double apexY, double ground, WorldView w, Vec3d at) {
		int x = (int) Math.floor(at.x()), z = (int) Math.floor(at.z()), gy = (int) Math.floor(ground);
		BlockTraits above = w.traitsAt(x, gy, z);
		BlockTraits landing = above.water() || above.negatesFallDamage() ? above : w.traitsAt(x, gy - 1, z);
		return FallClutch.predictedDamage(fallDistance, apexY - ground, landing);
	}

	/** True if this landing needs a clutch: no ground (void) or fall damage at or above {@code minDamage}. */
	public static boolean dangerous(Landing l, int minDamage) {
		return l.voidBelow() || l.damage() >= minDamage;
	}

	// ------------------------------------------------------------------------------------------- planning

	/**
	 * Plans a block clutch, or returns {@link Plan#NONE} when the predicted landing is safe or no plan fits in time.
	 *
	 * @param minDamage predicted fall damage from which a clutch is wanted (void always counts)
	 * @param maxChain  most blocks one catch may need (1–4)
	 */
	public static Plan plan(WorldView w, SelfView s, double reach, int minDamage, int maxChain) {
		if (s.inWater() || s.inLava() || s.inWeb() || s.gliding() || s.passenger() || s.onClimbable()) return Plan.NONE;
		Landing l = predict(w, s.pos(), s.velocity(), s.onGround(), s.fallDistance());
		if (!dangerous(l, minDamage)) return Plan.NONE;
		Vec3d eye = s.eye();
		Vec3d look = io.github.waldas1981.mineprism.core.math.Angles.direction(s.yaw(), s.pitch());
		String why = l.voidBelow() ? "no ground below the path" : "fall damage " + l.damage() + " ahead";
		// 1. Wall in the path while still over the floor (knockback on the ground, "block reset").
		if (l.overFloorAtStart()) {
			Plan wall = wall(w, s, l, eye, look, reach, why);
			if (wall != null) return wall;
		}
		// 2. Catch block under the path.
		Plan catchPlan = catchBelow(w, s, l, eye, look, reach, maxChain, why, true);
		// 3. Over the void nothing is lost by trying: the best catch even if the timing estimate says it is late.
		if (catchPlan == null && l.voidBelow()) catchPlan = catchBelow(w, s, l, eye, look, reach, maxChain, why, false);
		return catchPlan == null ? Plan.NONE : catchPlan;
	}

	private static boolean intersectsBox(Vec3d feet, Pos c) {
		return c.x() + 1 > feet.x() - HALF_WIDTH && c.x() < feet.x() + HALF_WIDTH && c.z() + 1 > feet.z() - HALF_WIDTH
				&& c.z() < feet.z() + HALF_WIDTH && c.y() + 1 > feet.y() + 1e-4 && c.y() < feet.y() + HEIGHT;
	}

	private static List<Pos> boxColumns(Vec3d feet, int y) {
		return boxColumns(feet, y, 0.02);
	}

	/** Cells at level {@code y} under the player's box shrunk by {@code inset} (the centre column first). */
	private static List<Pos> boxColumns(Vec3d feet, int y, double inset) {
		List<Pos> out = new ArrayList<>();
		Pos centre = new Pos((int) Math.floor(feet.x()), y, (int) Math.floor(feet.z()));
		out.add(centre);
		for (double dx : new double[] {-HALF_WIDTH + inset, HALF_WIDTH - inset}) {
			for (double dz : new double[] {-HALF_WIDTH + inset, HALF_WIDTH - inset}) {
				Pos c = new Pos((int) Math.floor(feet.x() + dx), y, (int) Math.floor(feet.z() + dz));
				if (!out.contains(c)) out.add(c);
			}
		}
		return out;
	}

	private static Plan wall(WorldView w, SelfView s, Landing l, Vec3d eye, Vec3d look, double reach, String why) {
		int floorY = (int) Math.floor(s.pos().y() + 1e-3) - 1; // level of the block the player stands on
		List<Pos> occupied = boxColumns(s.pos(), floorY + 1);
		int k = 0;
		for (Vec3d p : l.path()) {
			k++;
			if (p.y() < floorY + 1 - 0.05) break; // already falling past the floor level: too late for a wall
			if (p.y() > floorY + 2 - 0.1) continue; // lifted above the wall's top here: it would fly over it
			for (Pos c : boxColumns(p, floorY + 1)) {
				// A floor cell the body is about to enter (not one it already overlaps): a block there stops it.
				if (occupied.contains(c) || !w.isStandable(c.x(), floorY, c.z())) continue;
				if (intersectsBox(s.pos(), c) || !PlacementEngine.blockPlaceable(w, c)) continue;
				if (k < 2) continue; // needs a tick to aim and one to place
				PlacementEngine.Placement pl = PlacementEngine.plan(w, eye, look, reach, List.of(c),
						t -> !intersectsBox(s.pos(), t));
				if (pl != null) {
					return new Plan(Kind.WALL, List.of(c), pl, k, Double.NaN, why + ": wall in the path at " + c, eye);
				}
			}
		}
		return null;
	}

	private static Plan catchBelow(WorldView w, SelfView s, Landing l, Vec3d eye, Vec3d look, double reach, int maxChain,
			String why, boolean strict) {
		Plan best = null;
		int topLevel = (int) Math.floor(s.pos().y() + 1e-3) - 1;
		for (int yt = topLevel; yt >= topLevel - 3; yt--) {
			double top = yt + 1;
			// Tick at which the feet would pass below this top, and the box position then.
			int cross = -1;
			Vec3d at = null;
			for (int k = 0; k < l.path().size(); k++) {
				Vec3d p = l.path().get(k);
				if (p.y() < top - 1e-3) {
					cross = k + 1;
					at = k == 0 ? s.pos() : l.path().get(k - 1);
					break;
				}
			}
			if (cross < 0 || at == null) continue;
			// Landing on this top: is it safe enough?
			int dmg = FallClutch.predictedDamage(s.fallDistance(), Math.max(s.pos().y(), l.apexY()) - top, null);
			if (dmg > 0 && !l.voidBelow() && dmg >= l.damage()) continue;
			for (Pos target : boxColumns(at, yt)) {
				if (!PlacementEngine.blockPlaceable(w, target) || intersectsBox(s.pos(), target)) continue;
				// The first click may come from where the eye will be in a tick or few (e.g. the outer face of the
				// edge block only becomes visible once the eye has passed it).
				Placement0 f0 = null;
				List<Pos> chain = null;
				for (int j = 0; j <= LOOKAHEAD && (j <= cross - 2 || !strict && j <= cross - 1) && f0 == null; j++) {
					Vec3d feetJ = j == 0 ? s.pos() : l.path().get(j - 1);
					Vec3d eyeJ = feetJ.add(0, s.eyeHeight(), 0);
					chain = chainTo(w, feetJ, eyeJ, pathEyes(s, l, cross), look, reach, target, maxChain);
					if (chain == null) continue;
					PlacementEngine.Placement pl = PlacementEngine.plan(w, eyeJ, look, reach, List.of(chain.get(0)),
							t -> !intersectsBox(feetJ, t));
					if (pl != null) f0 = new Placement0(pl, j, eyeJ);
				}
				if (f0 == null) continue;
				PlacementEngine.Placement first = f0.placement();
				int aimTicks = Math.max(f0.waitTicks(), aimTicks(first.turn()));
				int needed = aimTicks + 1 + (chain.size() - 1) * PLACE_INTERVAL;
				if (strict && needed > cross) continue;
				String r = why + ": " + (chain.size() == 1 ? "block" : chain.size() + "-block extension") + " at " + target
						+ (dmg > 0 ? " (" + dmg + " damage left)" : "") + (needed > cross ? " (late: may miss)" : "");
				Plan p = new Plan(Kind.CATCH, chain, first, cross, top, r, f0.eye());
				if (best == null || better(p, best)) best = p;
			}
			if (best != null) return best; // the highest level that works: smallest drop
		}
		return best;
	}

	/**
	 * Ticks the default urgent aim needs to bring the crosshair within ~4° of a point {@code turn} degrees away:
	 * the same law as {@code AimController.step} with its defaults (top speed 28°/tick, acceleration 9°/tick², doubled
	 * when urgent, gain 0.8 as used by the clutch). Approximate: the target keeps moving while falling.
	 */
	public static int aimTicks(double turn) {
		double e = turn, v = 0;
		int t = 0;
		while (e > 4 && t < 20) {
			double want = Math.min(28, Math.min(0.8 * Math.sqrt(2 * 18 * e), Math.max(0.8 * e, Math.min(e, 0.3))));
			want = Math.min(want, e);
			v += Math.max(-18, Math.min(18, want - v));
			e -= v;
			t++;
		}
		return t;
	}

	/** Ticks ahead from which the first click of a catch may be made (the agent pre-aims meanwhile). */
	public static final int LOOKAHEAD = 8;

	private record Placement0(PlacementEngine.Placement placement, int waitTicks, Vec3d eye) {
	}

	private static boolean better(Plan a, Plan b) {
		if (a.chain().size() != b.chain().size()) return a.chain().size() < b.chain().size();
		return a.first().turn() < b.first().turn();
	}

	/**
	 * Cells to place, in order, ending with {@code target}: a breadth-first search outward on the target's level
	 * until a cell that can be placed now (an existing block supports it and its face is visible) is found.
	 */
	private static List<Vec3d> pathEyes(SelfView s, Landing l, int upTo) {
		List<Vec3d> eyes = new ArrayList<>();
		eyes.add(s.eye());
		for (int k = 0; k < Math.min(upTo, l.path().size()); k++) eyes.add(l.path().get(k).add(0, s.eyeHeight(), 0));
		return eyes;
	}

	static List<Pos> chainTo(WorldView w, Vec3d feet, Vec3d eye, List<Vec3d> laterEyes, Vec3d look, double reach,
			Pos target, int maxChain) {
		ArrayDeque<Pos> queue = new ArrayDeque<>();
		Map<Pos, Pos> towardTarget = new HashMap<>();
		Map<Pos, Integer> depth = new HashMap<>();
		queue.add(target);
		depth.put(target, 1);
		while (!queue.isEmpty()) {
			Pos c = queue.poll();
			if (PlacementEngine.plan(w, eye, look, reach, List.of(c), t -> !intersectsBox(feet, t)) != null) {
				List<Pos> chain = new ArrayList<>();
				for (Pos q = c; q != null; q = towardTarget.get(q)) chain.add(q);
				return chain;
			}
			int d = depth.get(c);
			if (d >= maxChain) continue;
			for (int face = 2; face < 6; face++) {
				Pos n = PlacementEngine.offset(c, face);
				if (depth.containsKey(n) || !PlacementEngine.blockPlaceable(w, n) || intersectsBox(feet, n)) continue;
				Vec3d centre = new Vec3d(n.x() + 0.5, n.y() + 0.5, n.z() + 0.5);
				if (eye.distanceTo(centre) > reach - 0.2) continue;
				// Placing c later clicks the face of n that points at c: from some eye position along the predicted
				// path that face must look toward the eye and be in reach.
				Vec3d normal = new Vec3d(c.x() - n.x(), 0, c.z() - n.z());
				Vec3d faceCentre = centre.add(normal.scale(0.5));
				boolean visible = false;
				for (Vec3d e : laterEyes) {
					if (e.sub(faceCentre).dot(normal) > 0.05 && e.distanceTo(faceCentre) <= reach - 0.1) {
						visible = true;
						break;
					}
				}
				if (!visible) continue;
				depth.put(n, d + 1);
				towardTarget.put(n, c);
				queue.add(n);
			}
		}
		return null;
	}

	// ------------------------------------------------------------------------------------------- bridging back

	/**
	 * True when the player stands on a block whose four neighbours at the same level have no floor and the drop
	 * next to it is dangerous (void or more than {@code safeDrop} blocks): typically right after a catch.
	 */
	/** The block actually carrying the player (the centre column if standable, else a column the box overlaps). */
	public static Pos supportingBlock(WorldView w, SelfView s) {
		int fy = (int) Math.floor(s.pos().y() + 1e-3);
		for (Pos c : boxColumns(s.pos(), fy - 1, 1e-3)) {
			if (w.isStandable(c.x(), c.y(), c.z())) return c;
		}
		return null;
	}

	/** A floor island at least this big counts as land (not a clutch/bridge remnant). */
	public static final int LAND_CELLS = 16;

	/** Standable cells (same level, 4-connected, head room) reachable from {@code start}, at most {@code cap}. */
	static java.util.Set<Pos> island(WorldView w, Pos start, int cap) {
		java.util.Set<Pos> seen = new java.util.HashSet<>();
		ArrayDeque<Pos> q = new ArrayDeque<>();
		seen.add(start);
		q.add(start);
		while (!q.isEmpty() && seen.size() < cap) {
			Pos c = q.poll();
			for (int face = 2; face < 6; face++) {
				Pos n = PlacementEngine.offset(c, face);
				if (seen.contains(n) || !w.isStandable(n.x(), n.y(), n.z()) || !w.isPassable(n.x(), n.y() + 1, n.z())) continue;
				seen.add(n);
				q.add(n);
				if (seen.size() >= cap) break;
			}
		}
		return seen;
	}

	/**
	 * True when the player stands on a small floor island (fewer than {@link #LAND_CELLS} connected cells: the clutch
	 * blocks and a bridge so far) next to a dangerous drop (void or more than {@code safeDrop} blocks).
	 */
	public static boolean stranded(WorldView w, SelfView s, int safeDrop) {
		if (!s.onGround() || s.inWater() || s.inWeb()) return false;
		int fy = (int) Math.floor(s.pos().y() + 1e-3);
		Pos under = supportingBlock(w, s);
		if (under == null) return false;
		java.util.Set<Pos> isl = island(w, under, LAND_CELLS);
		if (isl.size() >= LAND_CELLS) return false;
		for (Pos c : isl) {
			for (int face = 2; face < 6; face++) {
				Pos n = PlacementEngine.offset(c, face);
				if (isl.contains(n) || w.isStandable(n.x(), n.y(), n.z())) continue;
				double g = w.groundBelow(n.x() + 0.5, fy, n.z() + 0.5, DEPTH);
				if (Double.isNaN(g) || fy - g > safeDrop) return true;
			}
		}
		return false;
	}

	/** Nearest standable cell top (same level ±1) within {@code radius}, not the block under the player; or null. */
	public static Pos nearestLand(WorldView w, SelfView s, int radius) {
		int fy = (int) Math.floor(s.pos().y() + 1e-3);
		Pos sup = supportingBlock(w, s);
		int bx = sup != null ? sup.x() : (int) Math.floor(s.pos().x()), bz = sup != null ? sup.z() : (int) Math.floor(s.pos().z());
		Pos best = null;
		double bestD = Double.MAX_VALUE;
		java.util.Set<Pos> isl = sup != null ? island(w, sup, LAND_CELLS) : java.util.Set.of();
		for (int dx = -radius; dx <= radius; dx++) {
			for (int dz = -radius; dz <= radius; dz++) {
				for (int dy = -1; dy <= 1; dy++) {
					int x = bx + dx, z = bz + dz, y = fy - 1 + dy;
					if (isl.contains(new Pos(x, y, z))) continue; // the island we are stranded on
					if (!w.isStandable(x, y, z) || !w.isPassable(x, y + 1, z) || !w.isPassable(x, y + 2, z)) continue;
					double d = Math.hypot(dx, dz) + Math.abs(dy) * 0.5;
					if (d < bestD) {
						bestD = d;
						best = new Pos(x, y, z);
					}
				}
			}
		}
		return best;
	}

	/**
	 * Next bridge placement toward {@code land}: the floor cell next to the block under the player in the dominant
	 * direction, if it has no block yet. Null when the next cell already has a floor (walk on) or it cannot be placed.
	 */
	public static Plan bridgeStep(WorldView w, SelfView s, Pos land, double reach) {
		Pos under = supportingBlock(w, s);
		if (under == null) return Plan.NONE;
		int dx = Integer.signum(land.x() - under.x()), dz = Integer.signum(land.z() - under.z());
		if (Math.abs(land.x() - under.x()) >= Math.abs(land.z() - under.z())) dz = 0;
		else dx = 0;
		if (dx == 0 && dz == 0) return Plan.NONE;
		Pos next = under.offset(dx, 0, dz);
		if (w.isStandable(next.x(), next.y(), next.z())) {
			return new Plan(Kind.BRIDGE, List.of(), null, 0, next.y() + 1, "floor ahead toward " + land, s.eye());
		}
		if (!PlacementEngine.blockPlaceable(w, next)) return Plan.NONE;
		Vec3d look = io.github.waldas1981.mineprism.core.math.Angles.direction(s.yaw(), s.pitch());
		PlacementEngine.Placement pl = PlacementEngine.plan(w, s.eye(), look, reach, List.of(next),
				t -> !intersectsBox(s.pos(), t));
		return new Plan(Kind.BRIDGE, List.of(next), pl, 0, next.y() + 1, "bridge block at " + next + " toward " + land,
				s.eye());
	}
}
