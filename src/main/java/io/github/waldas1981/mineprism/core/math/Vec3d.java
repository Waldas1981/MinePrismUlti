package io.github.waldas1981.mineprism.core.math;

/**
 * Immutable 3D vector used by the Minecraft-independent core.
 * Minecraft's own {@code Vec3} is converted to this type in the perception layer so the
 * decision code can be unit tested without the game on the classpath.
 */
public record Vec3d(double x, double y, double z) {
	public static final Vec3d ZERO = new Vec3d(0, 0, 0);

	public Vec3d add(Vec3d o) {
		return new Vec3d(x + o.x, y + o.y, z + o.z);
	}

	public Vec3d add(double dx, double dy, double dz) {
		return new Vec3d(x + dx, y + dy, z + dz);
	}

	public Vec3d sub(Vec3d o) {
		return new Vec3d(x - o.x, y - o.y, z - o.z);
	}

	public Vec3d scale(double s) {
		return new Vec3d(x * s, y * s, z * s);
	}

	public double dot(Vec3d o) {
		return x * o.x + y * o.y + z * o.z;
	}

	public double lengthSq() {
		return x * x + y * y + z * z;
	}

	public double length() {
		return Math.sqrt(lengthSq());
	}

	public double horizontalLength() {
		return Math.sqrt(x * x + z * z);
	}

	public double distanceTo(Vec3d o) {
		return sub(o).length();
	}

	public double horizontalDistanceTo(Vec3d o) {
		double dx = x - o.x, dz = z - o.z;
		return Math.sqrt(dx * dx + dz * dz);
	}

	public Vec3d normalize() {
		double l = length();
		return l < 1.0e-9 ? ZERO : scale(1.0 / l);
	}

	public Vec3d horizontal() {
		return new Vec3d(x, 0, z);
	}

	public Vec3d lerp(Vec3d o, double t) {
		return new Vec3d(x + (o.x - x) * t, y + (o.y - y) * t, z + (o.z - z) * t);
	}
}
