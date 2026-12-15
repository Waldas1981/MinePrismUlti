package io.github.waldas1981.mineprism.core.aim;

// Test-only copy of AimController as of 2a83e44 (before the smooth-aim rework), kept as the measured baseline.

import io.github.waldas1981.mineprism.core.math.Angles;
import io.github.waldas1981.mineprism.core.math.SeededRandom;
import io.github.waldas1981.mineprism.core.aim.AimController.Rotation;
import io.github.waldas1981.mineprism.core.aim.AimController.Settings;

/**
 * Turns the view toward a desired rotation with plausible, bounded motion instead of instant snaps.
 *
 * <p>Model (per client tick): a proportional controller produces a desired angular velocity which is limited
 * by a maximum turn speed and a maximum angular acceleration, plus a feed-forward term that tracks a target
 * moving across the view. A reaction delay is applied when the target changes, and a smooth, bounded noise
 * term (low-passed Gaussian) adds variation that shrinks as the crosshair settles. Occasional, bounded
 * overshoot on large flicks is optional. All randomness comes from a {@link SeededRandom} so runs replay
 * exactly in tests.
 *
 * <p>This makes motion look less robotic; it does not make the agent indistinguishable from a human.
 */
public final class LegacyAimController {
	/** The old defaults: 28 deg/tick, 9 deg/tick^2, gain 0.45, noise 0.35, overshoot 0.15, reaction 2-5 ticks. */
	public static Settings legacyDefaults() {
		return new Settings(28.0, 9.0, 0.45, 0.35, 0.15, 2, 5);
	}

	private static Settings clampedCopy(Settings s) {
		return new Settings(clamp(s.maxSpeed(), 1, 180), clamp(s.maxAccel(), 0.5, 180), clamp(s.gain(), 0.05, 1.0),
				clamp(s.noiseDeg(), 0, 5), clamp(s.overshootChance(), 0, 1), (int) clamp(s.reactionTicksMin(), 0, 40),
				(int) clamp(Math.max(s.reactionTicksMin(), s.reactionTicksMax()), 0, 60));
	}

	private final SeededRandom rnd;
	private Settings settings;
	private double velYaw, velPitch;
	private double noiseYaw, noisePitch;
	private double lastDesiredYaw = Double.NaN, lastDesiredPitch = Double.NaN;
	private int reactionLeft;
	private double overshootYaw, overshootPitch;

	public LegacyAimController(Settings settings, SeededRandom rnd) {
		this.settings = clampedCopy(settings);
		this.rnd = rnd;
	}

	public void setSettings(Settings s) {
		this.settings = clampedCopy(s);
	}

	public Settings settings() {
		return settings;
	}

	/** Forget motion state (call on stop, death, world change). */
	public void reset() {
		velYaw = velPitch = noiseYaw = noisePitch = 0;
		lastDesiredYaw = lastDesiredPitch = Double.NaN;
		reactionLeft = 0;
		overshootYaw = overshootPitch = 0;
	}

	/** Signal that a new target was acquired: the controller waits a short, randomised reaction time. */
	public void onNewTarget() {
		reactionLeft = rnd.rangeInt(settings.reactionTicksMin(), settings.reactionTicksMax());
		lastDesiredYaw = lastDesiredPitch = Double.NaN;
	}

	public boolean reacting() {
		return reactionLeft > 0;
	}

	/**
	 * Advances one tick.
	 *
	 * @param current the current view rotation
	 * @param desired where the agent wants to look this tick
	 * @return the rotation to apply
	 */
	public Rotation step(Rotation current, Rotation desired) {
		Settings s = settings;
		double errYaw = Angles.wrap(desired.yaw() - current.yaw());
		double errPitch = desired.pitch() - current.pitch();

		// Feed-forward: how far the desired rotation itself moved since last tick (target motion).
		double ffYaw = 0, ffPitch = 0;
		if (!Double.isNaN(lastDesiredYaw)) {
			ffYaw = Angles.wrap(desired.yaw() - lastDesiredYaw);
			ffPitch = desired.pitch() - lastDesiredPitch;
			ffYaw = clamp(ffYaw, -s.maxSpeed(), s.maxSpeed());
			ffPitch = clamp(ffPitch, -s.maxSpeed(), s.maxSpeed());
		}
		lastDesiredYaw = desired.yaw();
		lastDesiredPitch = desired.pitch();

		double wantYaw, wantPitch;
		if (reactionLeft > 0) {
			reactionLeft--;
			wantYaw = 0;
			wantPitch = 0;
		} else {
			double err = Math.hypot(errYaw, errPitch);
			if (err > 45 && overshootYaw == 0 && overshootPitch == 0 && rnd.chance(s.overshootChance())) {
				// Big flick: aim slightly past the target, then correct (bounded to a few degrees).
				double mag = Math.min(6.0, err * rnd.range(0.03, 0.08));
				overshootYaw = Math.signum(errYaw) * mag * Math.abs(errYaw) / err;
				overshootPitch = Math.signum(errPitch) * mag * Math.abs(errPitch) / err;
			}
			if (err < 8) {
				overshootYaw *= 0.5;
				overshootPitch *= 0.5;
				if (Math.abs(overshootYaw) < 0.05) overshootYaw = 0;
				if (Math.abs(overshootPitch) < 0.05) overshootPitch = 0;
			}
			wantYaw = (errYaw + overshootYaw) * s.gain() + ffYaw;
			wantPitch = (errPitch + overshootPitch) * s.gain() + ffPitch;
			double sp = Math.hypot(wantYaw, wantPitch);
			if (sp > s.maxSpeed()) {
				wantYaw *= s.maxSpeed() / sp;
				wantPitch *= s.maxSpeed() / sp;
			}
		}
		velYaw += clamp(wantYaw - velYaw, -s.maxAccel(), s.maxAccel());
		velPitch += clamp(wantPitch - velPitch, -s.maxAccel(), s.maxAccel());

		// Smooth bounded noise, larger while moving fast, small (but non-zero) when settled.
		double motion = Math.min(1.0, Math.hypot(velYaw, velPitch) / 10.0);
		double amp = s.noiseDeg() * (0.25 + 0.75 * motion);
		noiseYaw = noiseYaw * 0.8 + rnd.gaussian(0, amp, 2.5) * 0.2;
		noisePitch = noisePitch * 0.8 + rnd.gaussian(0, amp * 0.6, 2.5) * 0.2;

		double yaw = current.yaw() + velYaw + noiseYaw;
		double pitch = clamp(current.pitch() + velPitch + noisePitch, -90.0, 90.0);
		return new Rotation(yaw, pitch);
	}

	private static double clamp(double v, double lo, double hi) {
		return v < lo ? lo : (v > hi ? hi : v);
	}
}
