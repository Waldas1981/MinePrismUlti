package io.github.waldas1981.mineprism.core.place;

import io.github.waldas1981.mineprism.core.blocks.BlockTraits;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.WorldView;
import io.github.waldas1981.mineprism.core.nav.Pos;
import java.util.List;
import java.util.function.Predicate;

/**
 * Finds a way to put a block or fluid into a target cell the way a player does it: by looking at a face of an
 * adjacent block (the <em>support</em>) and using the item. Vanilla puts block items and bucket fluids into
 * {@code support.relative(face)}, so a placement is fully described by (support, face, hit point).
 *
 * <p>A candidate is accepted only if
 * <ul>
 * <li>the target cell is acceptable to the caller (replaceable / free of the fluid already / ...),</li>
 * <li>the support has an outline the crosshair can hit and is not itself replaceable (clicking replaceable
 * blocks such as grass places <em>into</em> them, which would change the target),</li>
 * <li>the face points toward the eye,</li>
 * <li>the hit point is within reach, and</li>
 * <li>a voxel ray from the eye to the hit point (block outlines, fluids ignored — like
 * {@code ClipContext.Block.OUTLINE, Fluid.NONE}) hits exactly that support through exactly that face.</li>
 * </ul>
 * Block outlines are approximated by full cubes: partial blocks (slabs, fences) may make the real crosshair hit
 * a different face; the Minecraft layer re-validates the real ray before using the item, and the agent verifies
 * the result from the world state afterwards.
 */
public final class PlacementEngine {
	public static final int DOWN = 0, UP = 1, NORTH = 2, SOUTH = 3, WEST = 4, EAST = 5;
	private static final int[][] DIR = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};
	/** Offsets (in face-plane units) tried for the hit point: centre first, then four inner points. */
	private static final double[][] FACE_SAMPLES = {{0, 0}, {0.3, 0}, {-0.3, 0}, {0, 0.3}, {0, -0.3}};

	/** A usable placement. {@code turn} is the angle (degrees) between the current view and the hit point. */
	public record Placement(Pos support, int face, Pos target, Vec3d hit, double distance, double turn) {
	}

	/** Result of a voxel ray: the first block with an outline (or a fluid source when requested), and its face. */
	public record RayHit(Pos pos, int face, double distance) {
	}

	private PlacementEngine() {
	}

	public static Pos offset(Pos p, int face) {
		return p.offset(DIR[face][0], DIR[face][1], DIR[face][2]);
	}

	public static int opposite(int face) {
		return face ^ 1;
	}

	public static boolean isAir(BlockTraits t) {
		return t.id().endsWith(":air");
	}

	/** Plain fluid block (water/lava without a block shape): no outline for {@code Fluid.NONE} rays. */
	public static boolean isFluidBlock(BlockTraits t) {
		return (t.water() || t.lava()) && t.collision() == 0
				&& ("minecraft:water".equals(t.id()) || "minecraft:lava".equals(t.id()) || "minecraft:bubble_column".equals(t.id()));
	}

	/** Whether a crosshair ray stops at this block (it has an outline shape). */
	public static boolean hasOutline(BlockTraits t) {
		return !isAir(t) && !isFluidBlock(t);
	}

	/** Whether clicking a face of this block places into the neighbour cell (it is a usable support). */
	public static boolean usableSupport(BlockTraits t) {
		return hasOutline(t) && !t.replaceable();
	}

	/** Whether a bucket can empty {@code water}/lava into this cell: air or the same fluid, flowing. */
	public static boolean fluidPlaceable(WorldView w, Pos p, boolean water) {
		BlockTraits t = w.traitsAt(p.x(), p.y(), p.z());
		if (isAir(t)) return true;
		if (!isFluidBlock(t)) return w.fluidCanReplace(p.x(), p.y(), p.z(), water); // e.g. grass; the bucket pops it
		boolean same = water ? t.water() : t.lava();
		return same && !w.fluidSource(p.x(), p.y(), p.z());
	}

	/** Whether a block item can be placed into this cell (air or a replaceable block, no fluid source). */
	public static boolean blockPlaceable(WorldView w, Pos p) {
		BlockTraits t = w.traitsAt(p.x(), p.y(), p.z());
		if (isAir(t)) return true;
		return t.replaceable() && !t.lava() && !w.fluidSource(p.x(), p.y(), p.z());
	}

	/**
	 * Plans a placement into the first target (in the given priority order) that has a valid support.
	 *
	 * @param look   current view direction (unit vector) used to prefer small turns; may be null
	 * @param accept extra condition on the target cell (e.g. {@link #fluidPlaceable})
	 */
	public static Placement plan(WorldView w, Vec3d eye, Vec3d look, double reach, List<Pos> targets,
			Predicate<Pos> accept) {
		Pos eyeCell = Pos.of(eye);
		boolean eyeInSupport = usableSupport(w.traitsAt(eyeCell.x(), eyeCell.y(), eyeCell.z()));
		for (Pos target : targets) {
			if (!accept.test(target)) continue;
			if (eyeInSupport) {
				// Eye inside a block with an outline (e.g. a cobweb at head height): every ray hits that block, on the
				// face opposite to the look direction. Only its six neighbours can be targeted.
				for (int face = 0; face < 6; face++) {
					if (!offset(eyeCell, face).equals(target)) continue;
					Vec3d hit = eye.add(-DIR[face][0] * 0.8, -DIR[face][1] * 0.8, -DIR[face][2] * 0.8);
					double turn = look == null ? 0 : Math.toDegrees(Math.acos(Math.max(-1, Math.min(1,
							hit.sub(eye).normalize().dot(look)))));
					return new Placement(eyeCell, face, target, hit, 0.8, turn);
				}
				continue;
			}
			Placement best = null;
			for (int face = 0; face < 6; face++) {
				Pos support = offset(target, opposite(face)); // support.relative(face) == target
				BlockTraits st = w.traitsAt(support.x(), support.y(), support.z());
				if (!usableSupport(st)) continue;
				Vec3d normal = new Vec3d(DIR[face][0], DIR[face][1], DIR[face][2]);
				Vec3d faceCenter = new Vec3d(support.x() + 0.5 + 0.5 * normal.x(), support.y() + 0.5 + 0.5 * normal.y(),
						support.z() + 0.5 + 0.5 * normal.z());
				if (eye.sub(faceCenter).dot(normal) <= 0.02) continue; // face looks away from the eye
				for (double[] o : FACE_SAMPLES) {
					Vec3d hit = facePoint(faceCenter, face, o[0], o[1]);
					double d = eye.distanceTo(hit);
					if (d > reach) continue;
					RayHit rh = raycast(w, eye, hit.add(normal.scale(-0.05)), false);
					if (rh == null || !rh.pos().equals(support) || rh.face() != face) continue;
					double turn = look == null ? 0 : Math.toDegrees(Math.acos(Math.max(-1, Math.min(1,
							hit.sub(eye).normalize().dot(look)))));
					double score = turn + d;
					if (best == null || score < best.turn() + best.distance()) {
						best = new Placement(support, face, target, hit, d, turn);
					}
					break; // first valid sample of a face is enough
				}
			}
			if (best != null) return best;
		}
		return null;
	}

	private static Vec3d facePoint(Vec3d c, int face, double a, double b) {
		return switch (face) {
			case DOWN, UP -> c.add(a, 0, b);
			case NORTH, SOUTH -> c.add(a, b, 0);
			default -> c.add(0, a, b);
		};
	}

	/**
	 * Aim point for picking up the fluid source at {@code cell} with an empty bucket (vanilla ray mode
	 * {@code Fluid.SOURCE_ONLY}: the ray stops at the first outline block <em>or</em> fluid source). Returns null if
	 * no tried point is reachable and unobstructed.
	 */
	public static Vec3d pickupAim(WorldView w, Vec3d eye, double reach, Pos cell) {
		if (Pos.of(eye).equals(cell) && startHit(w, cell.x(), cell.y(), cell.z(), eye, true)) {
			return eye.add(0, -0.8, 0); // the ray starts inside the source: any direction picks it up
		}
		// Grid of points inside the source (below the 8/9 surface). Prefer points whose neighbours (±0.12) are also
		// hit, so smoothed, slightly noisy aim still clicks the source when the view is partly blocked (e.g. over a
		// wall edge); among equally robust points, the nearest.
		double[] xz = {0.25, 0.5, 0.75};
		double[] ys = {0.5, 0.8};
		Vec3d best = null;
		int bestScore = -1;
		double bestD = Double.MAX_VALUE;
		for (double oy : ys) {
			for (double ox : xz) {
				for (double oz : xz) {
					Vec3d p = new Vec3d(cell.x() + ox, cell.y() + oy, cell.z() + oz);
					double d = eye.distanceTo(p);
					if (d > reach) continue;
					RayHit rh = raycast(w, eye, p, true);
					if (rh == null || !rh.pos().equals(cell)) continue;
					// The click is only issued when the entry point is well inside the entered face (Agent gate).
					Vec3d dir = p.sub(eye).normalize();
					if (rh.distance() > 0 && !insideFace(cell, rh.face(), eye.add(dir.scale(rh.distance())), FACE_MARGIN)) continue;
					int score = 0;
					for (double[] o : new double[][] {{0.12, 0, 0}, {-0.12, 0, 0}, {0, 0.08, 0}, {0, -0.12, 0}, {0, 0, 0.12}, {0, 0, -0.12}}) {
						RayHit q = raycast(w, eye, p.add(new Vec3d(o[0], o[1], o[2])), true);
						if (q != null && q.pos().equals(cell)) score++;
					}
					if (score > bestScore || (score == bestScore && d < bestD)) {
						best = p;
						bestScore = score;
						bestD = d;
					}
				}
			}
		}
		return best;
	}

	/** Face index of the axis direction a vector points to most. */
	public static int dominant(double dx, double dy, double dz) {
		double ax = Math.abs(dx), ay = Math.abs(dy), az = Math.abs(dz);
		if (ay >= ax && ay >= az) return dy < 0 ? DOWN : UP;
		if (ax >= az) return dx < 0 ? WEST : EAST;
		return dz < 0 ? NORTH : SOUTH;
	}

	private static boolean startHit(WorldView w, int x, int y, int z, Vec3d from, boolean sourceFluids) {
		BlockTraits t = w.traitsAt(x, y, z);
		if (hasOutline(t)) return true;
		// A source's fluid shape is 8/9 of a block high.
		return sourceFluids && (t.water() || t.lava()) && w.fluidSource(x, y, z) && from.y() - y < 0.88;
	}

	/** First block hit by a ray along the view direction, or null within {@code reach}. */
	/**
	 * Whether {@code point} (on the given face of the cell {@code p}) lies at least {@code margin} inside the face
	 * edges. The client re-checks the crosshair with the game's own ray a moment later and from a slightly
	 * different eye (sneak transitions, float rounding); a hit at the very edge of a face can land on the
	 * neighbouring block there, so placements are only clicked well inside the planned face.
	 */
	public static boolean insideFace(Pos p, int face, Vec3d point, double margin) {
		double fx = point.x() - p.x(), fy = point.y() - p.y(), fz = point.z() - p.z();
		double lo = margin, hi = 1 - margin;
		return switch (face) {
			case DOWN, UP -> fx >= lo && fx <= hi && fz >= lo && fz <= hi;
			case NORTH, SOUTH -> fx >= lo && fx <= hi && fy >= lo && fy <= hi;
			default -> fy >= lo && fy <= hi && fz >= lo && fz <= hi;
		};
	}

	/** Required distance of a clicked point from the edges of the planned face, in blocks. */
	public static final double FACE_MARGIN = 0.12;

	public static RayHit viewRay(WorldView w, Vec3d eye, Vec3d dir, double reach, boolean sourceFluids) {
		return raycast(w, eye, eye.add(dir.normalize().scale(reach)), sourceFluids);
	}

	/**
	 * Voxel traversal (Amanatides &amp; Woo) from {@code from} to {@code to}. Returns the first cell that has an
	 * outline (or holds a fluid source if {@code sourceFluids}), with the face the ray entered through. A ray that
	 * starts inside such a cell hits that cell, with the face opposite to the dominant travel direction (vanilla
	 * {@code VoxelShape.clip} behaviour for a start point inside the shape).
	 */
	public static RayHit raycast(WorldView w, Vec3d from, Vec3d to, boolean sourceFluids) {
		double dx = to.x() - from.x(), dy = to.y() - from.y(), dz = to.z() - from.z();
		double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (len < 1e-9) return null;
		int x = (int) Math.floor(from.x()), y = (int) Math.floor(from.y()), z = (int) Math.floor(from.z());
		int ex = (int) Math.floor(to.x()), ey = (int) Math.floor(to.y()), ez = (int) Math.floor(to.z());
		if (startHit(w, x, y, z, from, sourceFluids)) return new RayHit(new Pos(x, y, z), opposite(dominant(dx, dy, dz)), 0);
		int sx = dx > 0 ? 1 : (dx < 0 ? -1 : 0), sy = dy > 0 ? 1 : (dy < 0 ? -1 : 0), sz = dz > 0 ? 1 : (dz < 0 ? -1 : 0);
		double tdx = sx == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dx);
		double tdy = sy == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dy);
		double tdz = sz == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dz);
		double tmx = sx == 0 ? Double.MAX_VALUE : ((sx > 0 ? (x + 1 - from.x()) : (from.x() - x)) * tdx);
		double tmy = sy == 0 ? Double.MAX_VALUE : ((sy > 0 ? (y + 1 - from.y()) : (from.y() - y)) * tdy);
		double tmz = sz == 0 ? Double.MAX_VALUE : ((sz > 0 ? (z + 1 - from.z()) : (from.z() - z)) * tdz);
		for (int guard = 0; guard < 256; guard++) {
			int face;
			double t;
			if (tmx <= tmy && tmx <= tmz) {
				t = tmx;
				x += sx;
				tmx += tdx;
				face = sx > 0 ? WEST : EAST;
			} else if (tmy <= tmz) {
				t = tmy;
				y += sy;
				tmy += tdy;
				face = sy > 0 ? DOWN : UP;
			} else {
				t = tmz;
				z += sz;
				tmz += tdz;
				face = sz > 0 ? NORTH : SOUTH;
			}
			if (t > 1.0) return null;
			BlockTraits bt = w.traitsAt(x, y, z);
			if (hasOutline(bt) || (sourceFluids && (bt.water() || bt.lava()) && w.fluidSource(x, y, z))) {
				return new RayHit(new Pos(x, y, z), face, t * len);
			}
			if (x == ex && y == ey && z == ez) return null;
		}
		return null;
	}
}
