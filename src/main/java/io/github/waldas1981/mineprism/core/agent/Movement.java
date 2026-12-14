package io.github.waldas1981.mineprism.core.agent;

import io.github.waldas1981.mineprism.core.math.Angles;
import io.github.waldas1981.mineprism.core.math.Vec3d;

/** Converts a desired horizontal movement direction into WASD key states relative to the view yaw. */
public final class Movement {
	private Movement() {
	}

	/**
	 * Sets forward/back/left/right on {@code b} so the player moves as close as possible to {@code dir}
	 * (8-way quantised, like a keyboard player). Does nothing for a zero vector.
	 */
	public static void steer(ControlIntent.Builder b, double viewYaw, Vec3d dir) {
		Vec3d h = dir.horizontal();
		if (h.lengthSq() < 1e-8) return;
		double moveYaw = Math.toDegrees(Math.atan2(-h.x(), h.z()));
		double rel = Angles.wrap(moveYaw - viewYaw); // 0 = forward, -90 = left (A), +90 = right (D)
		int sector = (int) Math.round(rel / 45.0); // -4..4
		switch (sector) {
			case 0 -> b.forward = true;
			case 1 -> {
				b.forward = true;
				b.right = true;
			}
			case 2 -> b.right = true;
			case 3 -> {
				b.back = true;
				b.right = true;
			}
			case 4, -4 -> b.back = true;
			case -3 -> {
				b.back = true;
				b.left = true;
			}
			case -2 -> b.left = true;
			case -1 -> {
				b.forward = true;
				b.left = true;
			}
			default -> {
			}
		}
	}

	/** Direction (unit, horizontal) resulting from key states at a view yaw; inverse of {@link #steer}. */
	public static Vec3d keysToDirection(double viewYaw, boolean f, boolean bk, boolean l, boolean r) {
		double fz = (f ? 1 : 0) - (bk ? 1 : 0);
		double sx = (l ? 1 : 0) - (r ? 1 : 0);
		if (fz == 0 && sx == 0) return Vec3d.ZERO;
		double yaw = Math.toRadians(viewYaw);
		// Minecraft: forward = (-sin yaw, cos yaw); left (A, positive strafe) = (cos yaw, sin yaw).
		double x = fz * -Math.sin(yaw) + sx * Math.cos(yaw);
		double z = fz * Math.cos(yaw) + sx * Math.sin(yaw);
		return new Vec3d(x, 0, z).normalize();
	}
}
