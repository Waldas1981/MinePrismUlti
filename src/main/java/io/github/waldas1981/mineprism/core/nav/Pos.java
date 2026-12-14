package io.github.waldas1981.mineprism.core.nav;

import io.github.waldas1981.mineprism.core.math.Vec3d;

/** Integer block position (mirror of Minecraft's BlockPos). */
public record Pos(int x, int y, int z) {
	public static Pos of(Vec3d v) {
		return new Pos((int) Math.floor(v.x()), (int) Math.floor(v.y()), (int) Math.floor(v.z()));
	}

	public Pos offset(int dx, int dy, int dz) {
		return new Pos(x + dx, y + dy, z + dz);
	}

	public Vec3d center() {
		return new Vec3d(x + 0.5, y, z + 0.5);
	}

	public double distSq(Pos o) {
		double dx = x - o.x, dy = y - o.y, dz = z - o.z;
		return dx * dx + dy * dy + dz * dz;
	}

	public int manhattan(Pos o) {
		return Math.abs(x - o.x) + Math.abs(y - o.y) + Math.abs(z - o.z);
	}
}
