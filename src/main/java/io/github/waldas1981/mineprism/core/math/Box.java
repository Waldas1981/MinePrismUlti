package io.github.waldas1981.mineprism.core.math;

/** Axis-aligned bounding box (mirror of Minecraft's AABB) for hitbox-aware aiming and reach checks. */
public record Box(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
	public static Box ofCenterFeet(Vec3d feet, double width, double height) {
		double h = width / 2.0;
		return new Box(feet.x() - h, feet.y(), feet.z() - h, feet.x() + h, feet.y() + height, feet.z() + h);
	}

	public Vec3d center() {
		return new Vec3d((minX + maxX) / 2, (minY + maxY) / 2, (minZ + maxZ) / 2);
	}

	public Box inflate(double d) {
		return new Box(minX - d, minY - d, minZ - d, maxX + d, maxY + d, maxZ + d);
	}

	public Box move(Vec3d d) {
		return new Box(minX + d.x(), minY + d.y(), minZ + d.z(), maxX + d.x(), maxY + d.y(), maxZ + d.z());
	}

	public boolean contains(Vec3d p) {
		return p.x() >= minX && p.x() <= maxX && p.y() >= minY && p.y() <= maxY && p.z() >= minZ && p.z() <= maxZ;
	}

	/** Point of this box closest to {@code p} (equals {@code p} if inside). */
	public Vec3d closestPoint(Vec3d p) {
		return new Vec3d(clamp(p.x(), minX, maxX), clamp(p.y(), minY, maxY), clamp(p.z(), minZ, maxZ));
	}

	/** Euclidean distance from {@code p} to the box surface (0 if inside). Vanilla reach checks use this. */
	public double distanceTo(Vec3d p) {
		return closestPoint(p).distanceTo(p);
	}

	/**
	 * Ray/box intersection (slab method). Returns the entry distance along the normalised direction,
	 * or {@code -1} if the ray misses or the box is further than {@code maxDist}.
	 */
	public double rayIntersect(Vec3d origin, Vec3d dir, double maxDist) {
		double tMin = 0.0, tMax = maxDist;
		double[] o = {origin.x(), origin.y(), origin.z()};
		double[] d = {dir.x(), dir.y(), dir.z()};
		double[] lo = {minX, minY, minZ};
		double[] hi = {maxX, maxY, maxZ};
		for (int i = 0; i < 3; i++) {
			if (Math.abs(d[i]) < 1.0e-12) {
				if (o[i] < lo[i] || o[i] > hi[i]) return -1;
			} else {
				double inv = 1.0 / d[i];
				double t1 = (lo[i] - o[i]) * inv, t2 = (hi[i] - o[i]) * inv;
				if (t1 > t2) {
					double t = t1;
					t1 = t2;
					t2 = t;
				}
				tMin = Math.max(tMin, t1);
				tMax = Math.min(tMax, t2);
				if (tMin > tMax) return -1;
			}
		}
		return tMin;
	}

	private static double clamp(double v, double lo, double hi) {
		return v < lo ? lo : (v > hi ? hi : v);
	}
}
