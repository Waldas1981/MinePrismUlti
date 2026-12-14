package io.github.waldas1981.mineprism.core.combat;

import io.github.waldas1981.mineprism.core.math.Vec3d;

/**
 * Aiming a splash potion at one's own feet while moving. Vanilla throws splash potions with
 * {@code shootFromRotation(player, xRot, yRot, -20, 0.5, 1)}: the horizontal direction uses the pitch, the vertical
 * component uses pitch − 20°, speed 0.5 blocks/tick, and the thrower's horizontal motion (plus vertical motion
 * when airborne) is added. Per tick the potion moves, then its velocity is multiplied by 0.99 and gravity 0.05 is
 * subtracted. (Constants from the 26.3 sources as probed; the splash affects entities within a 4-block
 * horizontal box, with the effect scaled down by distance.)
 *
 * <p>The thrower is assumed to keep its current horizontal velocity during the flight (it is usually
 * retreating). The result is the yaw/pitch whose predicted landing point is closest to where the thrower's
 * feet will be at that time.
 */
public final class SplashAim {
	public static final double SPEED = 0.5, GRAVITY = 0.05, DRAG = 0.99, PITCH_OFFSET = -20.0;

	public record Solution(double yaw, double pitch, int flightTicks, double miss) {
	}

	private SplashAim() {
	}

	/** Landing point (where the potion's y drops to {@code groundY}) for a throw; null if it does not land within 40 ticks. */
	public static Vec3d land(Vec3d eye, Vec3d throwerVel, boolean onGround, double yaw, double pitch, double groundY,
			int[] ticksOut) {
		double yr = Math.toRadians(yaw), xr = Math.toRadians(pitch), xo = Math.toRadians(pitch + PITCH_OFFSET);
		double vx = -Math.sin(yr) * Math.cos(xr), vy = -Math.sin(xo), vz = Math.cos(yr) * Math.cos(xr);
		double len = Math.sqrt(vx * vx + vy * vy + vz * vz);
		vx = vx / len * SPEED + throwerVel.x();
		vy = vy / len * SPEED + (onGround ? 0 : throwerVel.y());
		vz = vz / len * SPEED + throwerVel.z();
		double x = eye.x(), y = eye.y() - 0.1, z = eye.z();
		for (int t = 1; t <= 40; t++) {
			double nx = x + vx, ny = y + vy, nz = z + vz;
			if (ny <= groundY) {
				double f = (y - groundY) / Math.max(1e-9, y - ny);
				if (ticksOut != null) ticksOut[0] = t;
				return new Vec3d(x + (nx - x) * f, groundY, z + (nz - z) * f);
			}
			x = nx;
			y = ny;
			z = nz;
			vx *= DRAG;
			vy = vy * DRAG - GRAVITY;
			vz *= DRAG;
		}
		return null;
	}

	/**
	 * Best throw so the potion lands at the thrower's predicted feet position.
	 *
	 * @param feet        current feet position
	 * @param horizontalVelocity thrower velocity (blocks/tick); y is used only when airborne
	 */
	public static Solution aimAtSelf(Vec3d feet, double eyeHeight, Vec3d horizontalVelocity, boolean onGround,
			double currentYaw) {
		Vec3d eye = feet.add(0, eyeHeight, 0);
		double speed = horizontalVelocity.horizontalLength();
		double yaw = speed < 0.03 ? currentYaw
				: Math.toDegrees(Math.atan2(-horizontalVelocity.x(), horizontalVelocity.z()));
		Solution best = null;
		int[] t = new int[1];
		for (double pitch = 90; pitch >= 40; pitch -= 2.5) {
			Vec3d l = land(eye, horizontalVelocity, onGround, yaw, pitch, feet.y(), t);
			if (l == null) continue;
			Vec3d me = feet.add(horizontalVelocity.x() * t[0], 0, horizontalVelocity.z() * t[0]);
			double miss = Math.hypot(l.x() - me.x(), l.z() - me.z());
			if (best == null || miss < best.miss() - 1e-6) best = new Solution(yaw, pitch, t[0], miss);
		}
		return best;
	}
}
