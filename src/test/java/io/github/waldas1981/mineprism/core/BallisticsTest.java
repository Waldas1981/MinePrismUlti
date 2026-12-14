package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.combat.Ballistics;
import io.github.waldas1981.mineprism.core.combat.Ballistics.Projectile;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import org.junit.Test;

public class BallisticsTest {
	@Test
	public void bowPowerCurve() {
		assertEquals(1.0, Ballistics.bowPower(20), 1e-9);
		assertEquals((0.25 + 1.0) / 3.0, Ballistics.bowPower(10), 1e-9);
		assertEquals(1.0, Ballistics.bowPower(200), 1e-9);
	}

	@Test
	public void simulationUsesVanillaTickOrder() {
		Vec3d[] p = Ballistics.simulate(Vec3d.ZERO, new Vec3d(0, 0, 3), Projectile.bow(1), 2);
		assertEquals(3.0, p[0].z(), 1e-9);
		assertEquals(0.0, p[0].y(), 1e-9); // gravity applies after the move
		assertEquals(3.0 + 2.97, p[1].z(), 1e-9);
		assertEquals(-0.05, p[1].y(), 1e-9);
	}

	private static double missDistance(Vec3d eye, Vec3d target, double yaw, double pitch, Projectile p) {
		Vec3d v = Ballistics.direction(yaw, pitch).scale(p.speed());
		Vec3d[] path = Ballistics.simulate(eye, v, p, 120);
		double best = Double.MAX_VALUE;
		for (int i = 1; i < path.length; i++) {
			// distance from target to segment path[i-1]..path[i]
			Vec3d a = path[i - 1], b = path[i], ab = b.sub(a);
			double t = Math.max(0, Math.min(1, target.sub(a).dot(ab) / ab.lengthSq()));
			best = Math.min(best, a.add(ab.scale(t)).distanceTo(target));
		}
		return best;
	}

	@Test
	public void solvedPitchHitsStaticTargets() {
		Vec3d eye = new Vec3d(0, 65.5, 0);
		for (double d : new double[] {8, 20, 35, 50}) {
			for (double dy : new double[] {-3, 0, 4}) {
				Vec3d target = new Vec3d(d * 0.6, 65.5 + dy, d * 0.8);
				double pitch = Ballistics.solvePitch(eye, target, Projectile.bow(1), 120);
				double yaw = Math.toDegrees(Math.atan2(-(target.x() - eye.x()), target.z() - eye.z()));
				assertTrue("solution for d=" + d + " dy=" + dy, !Double.isNaN(pitch));
				assertTrue("miss at d=" + d + " dy=" + dy, missDistance(eye, target, yaw, pitch, Projectile.bow(1)) < 0.05);
			}
		}
	}

	@Test
	public void leadSolutionHitsMovingTarget() {
		Vec3d eye = new Vec3d(0, 65.6, 0);
		Vec3d start = new Vec3d(0, 64, 25);
		Vec3d vel = new Vec3d(0.25, 0, 0); // strafing sideways, ~5 blocks/s
		Ballistics.Solution s = Ballistics.lead(eye, t -> start.add(vel.scale(t)), 1.1, Projectile.bow(1), 100);
		assertNotNull(s);
		Vec3d targetAtImpact = start.add(vel.scale(s.flightTicks())).add(0, 1.1, 0);
		assertTrue(missDistance(eye, targetAtImpact, s.yaw(), s.pitch(), Projectile.bow(1)) < 0.35);
		assertTrue("must lead to the side", s.aimPoint().x() > 0.5);
	}

	@Test
	public void outOfRangeReturnsNaN() {
		double pitch = Ballistics.solvePitch(Vec3d.ZERO, new Vec3d(0, 0, 400), Projectile.pearl(), 200);
		assertTrue(Double.isNaN(pitch));
	}
}
