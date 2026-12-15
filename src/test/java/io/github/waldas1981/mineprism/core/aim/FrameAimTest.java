package io.github.waldas1981.mineprism.core.aim;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/**
 * The per-frame camera must reach each tick's rotation before the next tick's decision. In the client game test a
 * frame is rendered right after each tick, so the only frame of a tick samples the segment at its very start; before
 * {@link FrameAim#pendingTarget} the view then barely moved (scenario 12b: the pitch stayed below 25 degrees for nine
 * ticks of a cobweb clutch that needs to look straight down, and the web was never placed).
 */
public class FrameAimTest {
	private static final long TICK = 50_000_000L;

	/** Reproduces the game-test timing: one frame per tick, sampled 1 ms after the tick began. */
	@Test
	public void earlyFramesAloneNeverReachTheTargetButCatchUpDoes() {
		double lagging = run(false), caught = run(true);
		// Without catching up the view crawls (each tick shows ~0.1% of the step and the next segment starts there).
		assertEquals(true, lagging < 5);
		assertEquals(90.0, caught, 1e-6);
	}

	private static double run(boolean catchUp) {
		FrameAim f = new FrameAim();
		double pitch = 0;
		long now = 0;
		for (int t = 0; t < 6; t++) {
			if (catchUp) {
				double[] p = f.pendingTarget();
				if (p != null) pitch = p[1];
			}
			// controller: move 20 degrees per tick toward 90
			double next = Math.min(90, pitch + 20);
			f.beginTick(now, 0, pitch, 0, next);
			pitch = f.sample(now + 1_000_000L)[1];
			now += TICK;
		}
		if (catchUp) {
			double[] p = f.pendingTarget();
			if (p != null) pitch = p[1];
		}
		return pitch;
	}

	@Test
	public void nothingPendingOnceAFrameShowedTheEnd() {
		FrameAim f = new FrameAim();
		assertNull(f.pendingTarget());
		f.beginTick(0, 10, 0, 20, 30);
		assertArrayEquals(new double[] {20, 30}, f.pendingTarget(), 1e-9);
		f.sample(TICK / 2);
		assertArrayEquals(new double[] {20, 30}, f.pendingTarget(), 1e-9);
		f.sample(TICK + 1);
		assertNull(f.pendingTarget());
		f.beginTick(TICK + 2, 20, 30, 25, 30);
		assertArrayEquals(new double[] {25, 30}, f.pendingTarget(), 1e-9);
	}

	@Test
	public void resetClearsThePendingTarget() {
		FrameAim f = new FrameAim();
		f.beginTick(0, 0, 0, 5, 5);
		f.reset();
		assertNull(f.pendingTarget());
	}
}
