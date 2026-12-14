package io.github.waldas1981.mineprism.core.math;

/**
 * Minecraft rotation conventions: yaw 0 = +Z (south), yaw 90 = -X (west); pitch positive looks down.
 * Matches {@code Entity.calculateViewVector}: x = -sin(yaw)cos(pitch), y = -sin(pitch), z = cos(yaw)cos(pitch).
 */
public final class Angles {
	private Angles() {
	}

	/** Wraps degrees into [-180, 180). */
	public static double wrap(double deg) {
		double d = deg % 360.0;
		if (d >= 180.0) d -= 360.0;
		if (d < -180.0) d += 360.0;
		return d;
	}

	public static double yawTo(Vec3d from, Vec3d to) {
		double dx = to.x() - from.x(), dz = to.z() - from.z();
		return Math.toDegrees(Math.atan2(dz, dx)) - 90.0;
	}

	public static double pitchTo(Vec3d from, Vec3d to) {
		double dx = to.x() - from.x(), dy = to.y() - from.y(), dz = to.z() - from.z();
		return -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
	}

	public static Vec3d direction(double yawDeg, double pitchDeg) {
		double yaw = Math.toRadians(yawDeg), pitch = Math.toRadians(pitchDeg);
		double cp = Math.cos(pitch);
		return new Vec3d(-Math.sin(yaw) * cp, -Math.sin(pitch), Math.cos(yaw) * cp);
	}

	/** Absolute angular distance (degrees) between the current view and the direction to a point. */
	public static double angleToPoint(Vec3d eye, double yaw, double pitch, Vec3d point) {
		Vec3d look = direction(yaw, pitch);
		Vec3d to = point.sub(eye).normalize();
		double c = Math.max(-1.0, Math.min(1.0, look.dot(to)));
		return Math.toDegrees(Math.acos(c));
	}
}
