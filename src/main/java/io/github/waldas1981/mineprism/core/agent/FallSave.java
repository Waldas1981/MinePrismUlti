package io.github.waldas1981.mineprism.core.agent;

import io.github.waldas1981.mineprism.core.blocks.BlockTraits;
import io.github.waldas1981.mineprism.core.combat.Ballistics;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.WorldView;
import io.github.waldas1981.mineprism.core.nav.Pos;

/**
 * Fall and void saves beyond the water / cobweb clutch ({@link FallClutch}) and the block catch ({@link EdgeClutch}):
 * the other clutch items players use. Consulted only when those return nothing, so the tested clutches keep priority.
 *
 * <p>Mechanics (26.3 code, probe rounds 17 and 18, {@code docs/research/api-notes-26.3.md}):
 * <ul>
 * <li><b>Landing block</b>: slime block {@code fallOn(fd, 0)} unless sneaking, powder snow no fall damage, hay bale and
 * honey block x0.2. Placed on top of the ground block like the cobweb clutch.</li>
 * <li><b>Ladder</b>: {@code #climbable} is in {@code FALL_DAMAGE_RESETTING}; {@code Entity.move} clips fast movement
 * against it and resets the fall distance. A ladder only survives on a sturdy face, so it needs a wall next to the
 * landing cell; it is placed in the landing cell against that wall.</li>
 * <li><b>Boat</b>: riding resets the fall distance every tick ({@code rideTick}). The boat is placed on the ground
 * ({@code BoatItem.use} ray-casts from the view) and boarded with a use click on it before landing.</li>
 * <li><b>Elytra</b>: worn elytra start gliding on a fresh jump press in the air; while gliding with a vertical
 * speed above -0.5 the fall distance stays at 1. Fireworks boost a glide toward land over the void.</li>
 * <li><b>Wind charge</b>: a wind-charge explosion that reaches the player (eye within 2.4 blocks of the centre)
 * sets {@code ignoreFallDamageFromCurrentImpulse}; the charge explodes 0.25 above the face it hits. It must
 * explode in a server tick before the landing move, while the feet are less than ~1 block above the ground, so
 * the throw is timed (and its pitch chosen) by simulating both; falls that step over that band are left to the
 * next option ({@link #windChargeReachable}).</li>
 * <li><b>Ender pearl</b>: the teleport resets the fall distance and costs 5 fall-type damage. Thrown straight down
 * it ends a deadly fall for 5 damage; over the void it is thrown onto the nearest reachable land.</li>
 * </ul>
 * Not modelled: lava clutches (lava only halves the fall distance per tick), scaffolding, twisting vines.
 */
public final class FallSave {
	private FallSave() {
	}

	public enum Method {
		NONE, LANDING_BLOCK, LADDER, BOAT, ELYTRA, WIND_CHARGE, PEARL_DOWN, PEARL_TO_LAND
	}

	/** Damage an ender-pearl teleport costs. */
	public static final int PEARL_DAMAGE = 5;
	/** Wind-charge explosion reach to the eye (2 x radius 1.2) and the explosion's height above the hit face. */
	public static final double WIND_REACH = 2.4, WIND_LIFT = 0.25, WIND_SPEED = 1.5;
	public static final double EYE = 1.62;
	/** Look-down placement range (block interaction 4.5 minus a margin), as {@link FallClutch#USE_RANGE}. */
	public static final double USE_RANGE = FallClutch.USE_RANGE;
	/**
	 * Boat placement range: {@code BoatItem.use} ray-casts the full block-interaction range (4.5); every tick counts
	 * because the boat must exist and be boarded before the landing move (about two ticks at fall speed).
	 */
	public static final double BOAT_RANGE = 4.45;

	/**
	 * Everything the choice needs, client-visible.
	 *
	 * @param heightAboveGround NaN = no ground within the scan depth (void)
	 * @param landingBlock      best landing block item in the hotbar (id), or null
	 * @param ladderWall        a ladder in the hotbar and a sturdy wall next to the landing cell
	 * @param pearlToLand       an ender-pearl shot onto land was found (void case)
	 */
	public record Inputs(boolean onGround, boolean inFluid, boolean inWeb, boolean gliding, boolean passenger,
			boolean onClimbable, double fallDistance, double velocityY, double heightAboveGround, BlockTraits landing,
			double health, String landingBlock, boolean ladderWall, boolean haveBoat, boolean elytraWorn,
			boolean haveWindCharge, boolean havePearl, boolean pearlToLand) {
	}

	public record Choice(Method method, int expectedDamage, int damageAfter, String reason) {
		static final Choice NONE = new Choice(Method.NONE, 0, 0, "");
	}

	/** Fall-damage factor of a landing block placed by this module (null = not a landing block). */
	public static double landingBlockFactor(String id) {
		if (id == null) return 1;
		return switch (id) {
			case "minecraft:slime_block", "minecraft:powder_snow_bucket" -> 0;
			case "minecraft:hay_block", "minecraft:honey_block" -> 0.2;
			default -> 1;
		};
	}

	/** Whether the item is a landing block this module places. */
	public static boolean isLandingBlock(String id) {
		return landingBlockFactor(id) < 1;
	}

	/**
	 * Whether a wind charge thrown now at {@code pitchDeg} explodes on the ground while we are still airborne and our
	 * eye is in its reach. Server order per tick: the use packet spawns the charge at our current eye, then our move
	 * packet moves us, then the charge ticks (no gravity; our vertical velocity is added at the throw, as
	 * {@code shootFromRotation} does for an airborne shooter). The landing move applies fall damage at once, so the
	 * charge must explode in an earlier tick than the landing, with the eye (feet + 1.62) within 2.4 of the
	 * explosion 0.25 above the ground (flat ground assumed). Our fall uses vanilla air physics ({@code (vy - 0.08) * 0.98}).
	 *
	 * @param feetHeight feet height above the ground now
	 * @param vy         vertical velocity (negative = falling), applied by the next move
	 */
	public static boolean windChargeHits(double feetHeight, double vy, double pitchDeg) {
		if (feetHeight <= 0.05 || vy >= 0) return false;
		double p = Math.toRadians(pitchDeg);
		double cvx = WIND_SPEED * Math.cos(p), cvy = -WIND_SPEED * Math.sin(p) + vy;
		if (cvy >= 0) return false;
		double cx = 0, cy = feetHeight + EYE; // relative to the ground under us
		double feet = feetHeight, v = vy;
		for (int k = 1; k <= 10; k++) {
			feet += v; // our move in tick k
			v = (v - EdgeClutch.GRAVITY) * EdgeClutch.DRAG_Y;
			if (feet <= 0) return false; // landed first: the damage is already done
			double ny = cy + cvy, nx = cx + cvx;
			if (ny <= 0) {
				double f = cy / (cy - ny);
				double hitX = cx + f * cvx;
				return Math.hypot(hitX, feet + EYE - WIND_LIFT) < WIND_REACH;
			}
			cx = nx;
			cy = ny;
		}
		return false;
	}

	/** Steepest pitch (90 down to 30) at which a wind charge thrown now works ({@link #windChargeHits}); NaN if none. */
	public static double windChargePitch(double feetHeight, double vy) {
		for (int pitch = 90; pitch >= 30; pitch--) if (windChargeHits(feetHeight, vy, pitch)) return pitch;
		return Double.NaN;
	}

	/** A wind charge works now at some pitch. */
	public static boolean windChargeWindow(double feetHeight, double vy) {
		return !Double.isNaN(windChargePitch(feetHeight, vy));
	}

	/**
	 * Whether some tick of the rest of this fall (vanilla air physics) offers a wind-charge window. A fast fall can
	 * step over the narrow band where the feet are less than ~1 block above the ground, so not every fall has one.
	 */
	public static boolean windChargeReachable(double feetHeight, double vy) {
		double h = feetHeight, v = vy;
		for (int k = 0; k < 80 && h > 0; k++) {
			if (v < 0 && windChargeWindow(h, v)) return true;
			h += v;
			v = (v - EdgeClutch.GRAVITY) * EdgeClutch.DRAG_Y;
		}
		return false;
	}

	/**
	 * Ticks a boat save needs from the placement to the landing: the boat entity only exists on the client a tick
	 * after the use (it comes from the server), and the right-click to board must be in before the landing move.
	 * Real client (game test 19f, 18 blocks, 1.4 blocks a tick): placed from 4.45 blocks, landed on the boat the
	 * next tick, 14 damage.
	 */
	public static final int BOAT_TICKS = 3;

	/**
	 * Whether a boat placed as soon as the ground is in reach ({@link #BOAT_RANGE} from the eye) leaves
	 * {@link #BOAT_TICKS} ticks (counting the placement tick) before the landing. True for falls up to about 11
	 * blocks; faster falls land on the boat before they can board it.
	 */
	public static boolean boatInTime(double feetHeight, double vy) {
		double y = feetHeight, v = vy;
		int first = -1;
		for (int t = 0; t < 400; t++) {
			if (first < 0 && y + 1.62 <= BOAT_RANGE) first = t;
			if (y + v <= 0) return first >= 0 && t - first + 1 >= BOAT_TICKS;
			y += v;
			v = (v - 0.08) * 0.98;
		}
		return false;
	}

	public static Choice choose(Inputs in) {
		if (in.onGround() || in.inFluid() || in.inWeb() || in.passenger() || in.onClimbable())
			return Choice.NONE;
		if (in.gliding()) {
			// Already gliding (our elytra save): keep steering it while the fall is not over.
			return in.elytraWorn() ? new Choice(Method.ELYTRA, 0, 0, "gliding") : Choice.NONE;
		}
		boolean voidBelow = Double.isNaN(in.heightAboveGround());
		// Start once the landing is known to hurt, not only after 5 blocks: a boat or ladder needs the view turned
		// down before the ground is in reach (game test 19f run 2: a 9-block fall chosen at 5.7 blocks had 2 ticks
		// left and the pitch was still 46 degrees at the ground).
		boolean early = !voidBelow && in.velocityY() < -0.3
				&& FallClutch.predictedDamage(in.fallDistance(), in.heightAboveGround(), in.landing()) >= 2; // 1 heart or more
		// Over the void there is no landing to wait for: a pearl back onto land has to go while the land is still
		// within reach of a throw (players pearl as soon as they are knocked off: game test 19h run 1 decided at 1.9
		// blocks and the platform was out of reach two ticks later). Jumps while bridging do not count: the bridge
		// block is under the player, so the column is not void.
		boolean voidFalling = voidBelow && in.velocityY() < 0 && in.fallDistance() > 0.3;
		if (!early && !voidFalling && (in.fallDistance() <= FallClutch.MIN_FALL || in.velocityY() >= -0.6))
			return Choice.NONE;
		if (voidBelow) {
			if (in.elytraWorn()) return new Choice(Method.ELYTRA, -1, 0, "void below: glide with the elytra");
			if (in.havePearl() && in.pearlToLand()) return new Choice(Method.PEARL_TO_LAND, -1, PEARL_DAMAGE,
					"void below: ender pearl onto land");
			return Choice.NONE;
		}
		int dmg = FallClutch.predictedDamage(in.fallDistance(), in.heightAboveGround(), in.landing());
		if (dmg <= 0) return Choice.NONE;
		double fl = landingBlockFactor(in.landingBlock());
		if (in.landingBlock() != null && fl == 0)
			return new Choice(Method.LANDING_BLOCK, dmg, 0, "landing block " + shortId(in.landingBlock()));
		if (in.ladderWall()) return new Choice(Method.LADDER, dmg, 0, "ladder on the wall next to the landing cell");
		if (in.elytraWorn()) return new Choice(Method.ELYTRA, dmg, 0, "glide with the elytra");
		if (in.landingBlock() != null) {
			int after = (int) Math.floor(Math.max(0, in.fallDistance() + in.heightAboveGround() + 1e-6 - FallClutch.SAFE_FALL) * fl);
			if (after < dmg) return new Choice(Method.LANDING_BLOCK, dmg, after, "landing block " + shortId(in.landingBlock())
					+ " (x" + fl + ")");
		}
		if (in.haveBoat()) return new Choice(Method.BOAT, dmg, 0, "boat: place and board before landing");
		if (in.haveWindCharge() && windChargeReachable(in.heightAboveGround(), in.velocityY()))
			return new Choice(Method.WIND_CHARGE, dmg, 0, "wind charge at the ground just before landing");
		if (in.havePearl() && dmg > PEARL_DAMAGE + 1 && in.heightAboveGround() <= 40)
			return new Choice(Method.PEARL_DOWN, dmg, PEARL_DAMAGE, "ender pearl straight down (" + PEARL_DAMAGE + " damage instead of "
					+ dmg + ")");
		return Choice.NONE;
	}

	private static String shortId(String id) {
		return id.startsWith("minecraft:") ? id.substring(10) : id;
	}

	// ------------------------------------------------------------------ geometry helpers

	/**
	 * The ladder spot for a fall onto ground at {@code groundY} (feet y after landing) in the column of {@code feet}:
	 * {wallX, y, wallZ, face} where the wall block's {@code face} looks into the landing cell, or null.
	 */
	public static int[] ladderSpot(WorldView w, Vec3d feet, int groundY) {
		return ladderSpotAt(w, feet, groundY);
	}

	/**
	 * The cell the feet are in at the last tick before the landing move, for a fall from {@code feetY} with vertical
	 * velocity {@code vy} onto ground at {@code groundY}. Vanilla air physics: move by vy, then
	 * {@code vy = (vy - 0.08) * 0.98}. A climbable only resets the fall distance when the feet are inside it at a
	 * tick ({@code LivingEntity.onClimbable} is checked before the move), so a ladder that is to save a fast fall
	 * has to be in this cell, which can be a block or two above the landing cell.
	 */
	public static int ladderCellY(double feetY, double vy, int groundY) {
		double y = feetY, v = vy;
		for (int i = 0; i < 400; i++) {
			if (y + v <= groundY + 1e-6) break;
			y += v;
			v = (v - 0.08) * 0.98;
		}
		return Math.max(groundY, (int) Math.floor(y + 1e-6));
	}

	/** {@link #ladderSpot} for an explicit ladder cell height {@code y}. */
	public static int[] ladderSpotAt(WorldView w, Vec3d feet, int groundY) {
		int x = (int) Math.floor(feet.x()), z = (int) Math.floor(feet.z());
		if (!w.traitsAt(x, groundY, z).passable() || w.traitsAt(x, groundY, z).climbable()) return null;
		// Faces: 2=north(-z) 3=south(+z) 4=west(-x) 5=east(+x). Wall at -x shows its east face (5) to us, etc.
		int[][] dirs = {{-1, 0, 5}, {1, 0, 4}, {0, -1, 3}, {0, 1, 2}};
		int[] best = null;
		double bestD = Double.MAX_VALUE;
		for (int[] d : dirs) {
			BlockTraits wall = w.traitsAt(x + d[0], groundY, z + d[1]);
			if (!wall.solid() || wall.hazardous()) continue;
			double cx = x + 0.5 + d[0] * 0.5, cz = z + 0.5 + d[1] * 0.5;
			double dist = Math.hypot(feet.x() - cx, feet.z() - cz);
			if (dist < bestD) {
				bestD = dist;
				best = new int[] {x + d[0], groundY, z + d[1], d[2]};
			}
		}
		return best;
	}

	/** The point to aim at on a block face (face centre, nudged 0.05 off the surface). */
	public static Vec3d faceCenter(int x, int y, int z, int face) {
		double cx = x + 0.5, cy = y + 0.5, cz = z + 0.5;
		switch (face) {
			case 0 -> cy = y - 0.01;
			case 1 -> cy = y + 1.01;
			case 2 -> cz = z - 0.01;
			case 3 -> cz = z + 1.01;
			case 4 -> cx = x - 0.01;
			case 5 -> cx = x + 1.01;
			default -> {
			}
		}
		return new Vec3d(cx, cy, cz);
	}

	/** A pearl shot: rotation to throw with, where it lands and after how many ticks. */
	public record PearlShot(double yaw, double pitch, Pos land, int ticks) {
	}

	/**
	 * Searches an ender-pearl throw from {@code eye} (shooter velocity {@code vel} is added, as
	 * {@code shootFromRotation} does for an airborne shooter) that comes down on the top of a standable block within
	 * {@code radius} blocks, nearest first. The flight is simulated tick by tick; a shot whose path enters a solid
	 * block before the target is rejected.
	 */
	/**
	 * Where a pearl teleport to {@code at} ends: the ground within 3 blocks below, under the centre and all four
	 * corners of the player box (so it does not slide off an edge); null if any of them is over air or a hazard.
	 */
	public static Pos landingUnder(WorldView w, Vec3d at) {
		return landingUnder(w, at, 0.3);
	}

	/** {@link #landingUnder(WorldView, Vec3d)} with ground required {@code margin} blocks around the point. */
	public static Pos landingUnder(WorldView w, Vec3d at, double margin) {
		double g = w.groundBelow(at.x(), at.y(), at.z(), 3);
		if (Double.isNaN(g)) return null;
		for (double[] d : new double[][] {{margin, margin}, {margin, -margin}, {-margin, margin}, {-margin, -margin}}) {
			double c = w.groundBelow(at.x() + d[0], at.y(), at.z() + d[1], 3);
			if (Double.isNaN(c) || Math.abs(c - g) > 1) return null;
		}
		int x = (int) Math.floor(at.x()), z = (int) Math.floor(at.z()), y = (int) Math.floor(g);
		if (w.traitsAt(x, y - 1, z).hazardous()) return null;
		return new Pos(x, y, z);
	}

	public static PearlShot pearlToLand(WorldView w, Vec3d eye, Vec3d vel, int radius, int depth) {
		Ballistics.Projectile p = Ballistics.Projectile.pearl();
		int ex = (int) Math.floor(eye.x()), ey = (int) Math.floor(eye.y()), ez = (int) Math.floor(eye.z());
		java.util.List<Pos> tops = new java.util.ArrayList<>();
		for (int dx = -radius; dx <= radius; dx++) {
			for (int dz = -radius; dz <= radius; dz++) {
				if (dx * dx + dz * dz > radius * radius) continue;
				for (int y = ey + 12; y >= ey - depth; y--) {
					BlockTraits b = w.traitsAt(ex + dx, y, ez + dz);
					if (!b.solid() || b.hazardous()) continue;
					if (w.traitsAt(ex + dx, y + 1, ez + dz).passable() && w.traitsAt(ex + dx, y + 2, ez + dz).passable()) {
						tops.add(new Pos(ex + dx, y + 1, ez + dz));
					}
					break; // only the highest block of a column can be landed on
				}
			}
		}
		tops.sort(java.util.Comparator.comparingDouble(t -> Math.hypot(t.x() + 0.5 - eye.x(), t.z() + 0.5 - eye.z())
				+ Math.abs(t.y() - eye.y()) * 0.3));
		// For each candidate (nearest first) the quickest pitch that lands on its top; a lob up to -88 degrees brings
		// the pearl back onto a platform the thrower has already fallen below.
		int tried = 0;
		for (Pos t : tops) {
			if (++tried > 40) break;
			double yaw = Math.toDegrees(Math.atan2(-(t.x() + 0.5 - eye.x()), t.z() + 0.5 - eye.z()));
			PearlShot best = null;
			boolean bestSafe = false;
			for (int pitch = -88; pitch <= 70; pitch += 2) {
				Vec3d v = Ballistics.direction(yaw, pitch).scale(p.speed()).add(vel);
				Vec3d pos = eye;
				for (int tick = 1; tick <= 80; tick++) {
					Vec3d next = pos.add(v);
					int bx = (int) Math.floor(next.x()), by = (int) Math.floor(next.y()), bz = (int) Math.floor(next.z());
					if (w.traitsAt(bx, by, bz).collision() > 0) {
						// Hit something. Vanilla teleports to where the pearl was at the start of that tick (the hit is
						// handled before the move), not to the hit point: game test 19h run 1 clipped the platform's side
						// and put the player back beside the edge. Good only if that point has ground under the whole
						// player box, close below.
						// Prefer a point 0.8 inside the land (a degree of aim error still lands), then the quickest.
						Pos land = landingUnder(w, pos);
						if (land != null && v.y() < 0) {
							boolean safe = landingUnder(w, pos, 0.8) != null;
							if (best == null || safe && !bestSafe || safe == bestSafe && tick < best.ticks()) {
								best = new PearlShot(yaw, pitch, land, tick);
								bestSafe = safe;
							}
						}
						break;
					}
					if (next.y() < t.y() - 3 && v.y() < 0) break;
					pos = next;
					v = new Vec3d(v.x() * p.drag(), v.y() * p.drag() - p.gravity(), v.z() * p.drag());
				}
			}
			if (best != null) return best;
		}
		return null;
	}
}
