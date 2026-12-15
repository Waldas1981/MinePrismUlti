package io.github.waldas1981.mineprism.core.aim;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.aim.AimBench.FrameMode;
import io.github.waldas1981.mineprism.core.aim.AimBench.Result;
import io.github.waldas1981.mineprism.core.aim.AimBench.Scenario;
import io.github.waldas1981.mineprism.core.math.SeededRandom;
import org.junit.Test;

/**
 * Regression bounds for the camera pipeline actually shipped (new {@link AimController} + {@link FrameAim}), measured
 * by {@link AimBench}. The bounds are set from measured values with some margin; they protect the properties the user
 * asked for (no single-frame snaps, bounded speed, no overshoot or settled oscillation, tracking that keeps up) rather
 * than exact numbers.
 */
public class AimBenchTest {
	private static Result current(Scenario sc, int fps, int delay) {
		return AimBench.run(sc, AimBench.of(new AimController(AimController.Settings.defaults(), new SeededRandom(7))),
				FrameMode.FRAME, fps, delay, 11);
	}

	private static Result legacy(Scenario sc, int fps, int delay) {
		return AimBench.run(sc, AimBench.of(new LegacyAimController(LegacyAimController.legacyDefaults(), new SeededRandom(7))),
				FrameMode.TICK_STEP, fps, delay, 11);
	}

	@Test
	public void noSnapFramesAtAnyFrameRateOrLatency() {
		for (Scenario sc : Scenario.values()) {
			for (int fps : new int[] {30, 60, 144, 240}) {
				for (int delay : new int[] {0, 2, 5}) {
					Result r = current(sc, fps, delay);
					assertEquals(sc + " fps " + fps + " delay " + delay, 0, r.snapFrames());
					// top speed 28 deg/tick = 560 deg/s; the curve may exceed it briefly inside a tick
					assertTrue(sc + " " + r.maxSpeedDegS(), r.maxSpeedDegS() < 700);
				}
			}
		}
	}

	@Test
	public void legacyPipelineDidSnap() {
		// The test that would have caught the old behaviour: rotation applied once per tick jumps at 144 FPS.
		assertTrue(legacy(Scenario.ACQUIRE, 144, 0).snapFrames() > 0);
		assertTrue(legacy(Scenario.STRAFE, 144, 0).snapFrames() > 0);
	}

	@Test
	public void frameStepShrinksWithFrameRate() {
		double at60 = current(Scenario.ACQUIRE, 60, 0).maxFrameStep();
		double at240 = current(Scenario.ACQUIRE, 240, 0).maxFrameStep();
		assertTrue(at60 + " vs " + at240, at240 < at60 * 0.5);
	}

	@Test
	public void noOvershootAndNoSettledOscillation() {
		for (Scenario sc : new Scenario[] {Scenario.ACQUIRE, Scenario.SWITCH, Scenario.PLACE}) {
			Result r = current(sc, 144, 0);
			assertTrue(sc + " overshoot " + r.overshootDeg(), r.overshootDeg() < 0.5);
			assertEquals(sc + " reversals", 0, r.reversalsSettled());
		}
	}

	@Test
	public void acquisitionAndSwitchStayResponsive() {
		Result acq = current(Scenario.ACQUIRE, 144, 0);
		assertTrue("acquire " + acq.acquireTick(), acq.acquireTick() >= 0 && acq.acquireTick() <= 12);
		Result sw = current(Scenario.SWITCH, 144, 0);
		assertTrue("switch " + sw.acquireTick(), sw.acquireTick() >= 0 && sw.acquireTick() <= 14);
		Result place = current(Scenario.PLACE, 144, 0);
		assertTrue("place " + place.acquireTick(), place.acquireTick() >= 0 && place.acquireTick() <= 12);
	}

	@Test
	public void movingTargetsAreTrackedWithoutSteadyLag() {
		// The old controller lagged an orbiting target by ~2 ticks (0% on target); feed-forward removes the lag.
		assertEquals(0.0, legacy(Scenario.ORBIT, 144, 0).onTargetPct(), 0.05);
		Result orbit = current(Scenario.ORBIT, 144, 0);
		assertTrue("orbit " + orbit.onTargetPct(), orbit.onTargetPct() > 0.95);
		assertTrue("orbit err " + orbit.errMean(), orbit.errMean() < 1.5);
		Result strafe = current(Scenario.STRAFE, 144, 0);
		assertTrue("strafe " + strafe.onTargetPct(), strafe.onTargetPct() > 0.8);
		assertTrue(strafe.onTargetPct() > legacy(Scenario.STRAFE, 144, 0).onTargetPct());
	}

	@Test
	public void deterministicByDefault() {
		Result a = current(Scenario.STRAFE, 144, 2), b = AimBench.run(Scenario.STRAFE,
				AimBench.of(new AimController(AimController.Settings.defaults(), new SeededRandom(99))), FrameMode.FRAME, 144, 2, 11);
		// different controller seeds only change the (configurable) reaction delay, never the path once tracking
		assertEquals(a.onTargetPct(), b.onTargetPct(), 0.05);
	}
}
