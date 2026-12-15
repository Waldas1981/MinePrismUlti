package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.aim.AimController;
import io.github.waldas1981.mineprism.core.aim.AimController.Rotation;
import io.github.waldas1981.mineprism.core.math.Angles;
import io.github.waldas1981.mineprism.core.math.SeededRandom;
import org.junit.Test;

public class AimControllerTest {
	private static AimController controller(long seed) {
		return new AimController(AimController.Settings.defaults(), new SeededRandom(seed));
	}

	@Test
	public void convergesWithoutSnapping() {
		AimController c = controller(42);
		Rotation cur = new Rotation(0, 0);
		Rotation target = new Rotation(150, 30);
		double maxStep = 0;
		int ticks = 0;
		while (ticks < 80) {
			Rotation next = c.step(cur, target);
			double step = Math.hypot(Angles.wrap(next.yaw() - cur.yaw()), next.pitch() - cur.pitch());
			maxStep = Math.max(maxStep, step);
			cur = next;
			ticks++;
			if (Math.hypot(Angles.wrap(target.yaw() - cur.yaw()), target.pitch() - cur.pitch()) < 2.0) break;
		}
		assertTrue("should converge within 80 ticks, took " + ticks, ticks < 80);
		assertTrue("first ticks must not snap (took " + ticks + ")", ticks >= 6);
		// Per-tick motion bounded by max speed plus bounded noise.
		assertTrue("max step " + maxStep, maxStep <= AimController.Settings.defaults().maxSpeed() + 2.0);
	}

	@Test
	public void sameSeedReplaysExactly() {
		AimController a = controller(7), b = controller(7);
		Rotation ra = new Rotation(10, 5), rb = new Rotation(10, 5);
		for (int i = 0; i < 50; i++) {
			Rotation t = new Rotation(90 + i, -10);
			ra = a.step(ra, t);
			rb = b.step(rb, t);
		}
		assertEquals(ra.yaw(), rb.yaw(), 0.0);
		assertEquals(ra.pitch(), rb.pitch(), 0.0);
	}

	@Test
	public void differentSeedsVaryWhenNoiseIsEnabled() {
		// Noise and overshoot are optional and off by default (no artificial randomness unless the user enables it).
		AimController.Settings noisy = new AimController.Settings(28, 9, 0.5, 0.35, 0.15, 2, 5);
		AimController a = new AimController(noisy, new io.github.waldas1981.mineprism.core.math.SeededRandom(1));
		AimController b = new AimController(noisy, new io.github.waldas1981.mineprism.core.math.SeededRandom(2));
		Rotation ra = new Rotation(0, 0), rb = new Rotation(0, 0);
		for (int i = 0; i < 20; i++) {
			ra = a.step(ra, new Rotation(60, 0));
			rb = b.step(rb, new Rotation(60, 0));
		}
		assertTrue(Math.abs(ra.yaw() - rb.yaw()) > 1e-6 || Math.abs(ra.pitch() - rb.pitch()) > 1e-6);
	}

	@Test
	public void reactionDelayHoldsStill() {
		AimController c = new AimController(new AimController.Settings(28, 9, 0.45, 0.0, 0.0, 4, 4), new SeededRandom(3));
		c.onNewTarget();
		Rotation cur = new Rotation(0, 0);
		for (int i = 0; i < 4; i++) cur = c.step(cur, new Rotation(90, 0));
		assertEquals(0.0, cur.yaw(), 1e-9);
		cur = c.step(cur, new Rotation(90, 0));
		assertTrue(cur.yaw() > 0);
	}

	@Test
	public void pitchClamped() {
		AimController c = controller(5);
		Rotation cur = new Rotation(0, 85);
		for (int i = 0; i < 40; i++) cur = c.step(cur, new Rotation(0, 90));
		assertTrue(cur.pitch() <= 90.0 && cur.pitch() >= -90.0);
	}

	@Test
	public void tracksMovingTarget() {
		AimController c = controller(11);
		Rotation cur = new Rotation(0, 0);
		double yawTarget = 0;
		double err = 0;
		for (int i = 0; i < 100; i++) {
			yawTarget += 3.0; // target circles the agent at 3 degrees per tick
			cur = c.step(cur, new Rotation(yawTarget, 0));
			if (i > 40) err = Math.max(err, Math.abs(Angles.wrap(yawTarget - cur.yaw())));
		}
		assertTrue("tracking error " + err, err < 6.0);
	}

	@Test
	public void urgentAimSkipsReactionAndTurnsFasterButStaysBounded() {
		AimController calm = controller(5), urgent = controller(5);
		calm.onNewTarget();
		urgent.setUrgent(true);
		urgent.onNewTarget();
		assertTrue(calm.reacting());
		assertTrue(!urgent.reacting());
		Rotation rc = new Rotation(0, 0), ru = new Rotation(0, 0);
		int calmTicks = -1, urgentTicks = -1;
		for (int i = 1; i <= 60; i++) {
			Rotation nu = urgent.step(ru, new Rotation(0, 80)); // e.g. look down to place water
			assertTrue("urgent step " + (nu.pitch() - ru.pitch()), Math.abs(nu.pitch() - ru.pitch()) <= 28 + 1e-9);
			ru = nu;
			rc = calm.step(rc, new Rotation(0, 80));
			if (urgentTicks < 0 && Math.abs(80 - ru.pitch()) < 2) urgentTicks = i;
			if (calmTicks < 0 && Math.abs(80 - rc.pitch()) < 2) calmTicks = i;
		}
		assertTrue(urgentTicks + " vs " + calmTicks, urgentTicks > 1 && urgentTicks < calmTicks);
	}

	@Test
	public void defaultsNeverOvershootAStaticTarget() {
		AimController c = controller(9);
		Rotation r = new Rotation(0, 0);
		for (int i = 0; i < 80; i++) {
			r = c.step(r, new Rotation(150, -20));
			assertTrue("yaw " + r.yaw(), r.yaw() <= 150 + 1e-6);
			assertTrue("pitch " + r.pitch(), r.pitch() >= -20 - 1e-6);
		}
	}
}
