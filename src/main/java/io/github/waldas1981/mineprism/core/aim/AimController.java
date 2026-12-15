package io.github.waldas1981.mineprism.core.aim;

import io.github.waldas1981.mineprism.core.math.Angles;
import io.github.waldas1981.mineprism.core.math.SeededRandom;

/**
 * Turns the view toward a desired rotation with bounded, smooth motion instead of instant snaps.
 *
 * <p>Model (per client tick; the client spreads each tick's motion over the rendered frames with
 * {@link FrameAim}):
 * <ul>
 * <li><b>Feed-forward.</b> The change of the desired rotation since the last tick (a target moving across the view)
 * is added to the velocity, so a target moving at constant angular speed is tracked without a lag error. Jumps of the
 * desired rotation larger than the top speed (a new target, a new aim point) are not treated as motion.</li>
 * <li><b>Closing speed.</b> The speed toward the remaining error is the smallest of the top speed, a braking limit
 * {@code sqrt(2 * maxAccel * error)} (the view can always stop in time, so it does not overshoot), and a
 * proportional term {@code gain * error} that eases into the target instead of stopping abruptly.</li>
 * <li><b>Acceleration limit.</b> The velocity changes by at most {@code maxAccel} per tick, in any direction, so
 * direction changes are gradual. {@link #setUrgent(boolean) Urgent} aims (survival actions) may use twice the
 * acceleration and skip the reaction delay; they are still bounded, never a snap.</li>
 * <li><b>Dead zone.</b> Within {@value #DEAD_ZONE_DEG} degrees of a static target the view stops instead of
 * hunting back and forth.</li>
 * <li><b>Reaction delay</b> on a new target (configurable, randomised within the configured range).</li>
 * <li>Optional, off by default: smooth bounded noise and a small overshoot on big flicks. The user asked for no
 * artificial randomness and no overshoot, so both default to 0.</li>
 * </ul>
 * All randomness comes from a {@link SeededRandom} so runs replay exactly in tests. Smooth motion does not make
 * automation permitted on a server and does not make the agent indistinguishable from a human.
 */
public final class AimController {
	/** Below this error (degrees) with a static target the view settles instead of correcting further. */
	public static final double DEAD_ZONE_DEG = 0.15;

	/** Tunables; all angles in degrees, speeds per tick (20 ticks = 1 s). */
	public record Settings(double maxSpeed, double maxAccel, double gain, double noiseDeg, double overshootChance,
			int reactionTicksMin, int reactionTicksMax) {
		public static Settings defaults() {
			return new Settings(28.0, 9.0, 0.5, 0.0, 0.0, 2, 5);
		}

		public Settings clamped() {
			return new Settings(clamp(maxSpeed, 1, 180), clamp(maxAccel, 0.5, 180), clamp(gain, 0.05, 1.0),
					clamp(noiseDeg, 0, 5), clamp(overshootChance, 0, 1), (int) clamp(reactionTicksMin, 0, 40),
					(int) clamp(Math.max(reactionTicksMin, reactionTicksMax), 0, 60));
		}
	}

	public record Rotation(double yaw, double pitch) {
	}

	private final SeededRandom rnd;
	private Settings settings;
	private double velYaw, velPitch;
	private double noiseYaw, noisePitch;
	private double lastDesiredYaw = Double.NaN, lastDesiredPitch = Double.NaN;
	private int reactionLeft;
	private double overshootYaw, overshootPitch;
	private boolean urgent;
	private double gainOverride = Double.NaN;

	public AimController(Settings settings, SeededRandom rnd) {
		this.settings = settings.clamped();
		this.rnd = rnd;
	}

	public void setSettings(Settings s) {
		this.settings = s.clamped();
	}

	public Settings settings() {
		return settings;
	}

	/** Urgent aims (survival: water clutch, web escape, dodges) skip the reaction delay and may accelerate 2x. */
	public void setUrgent(boolean urgent) {
		this.urgent = urgent;
		if (urgent) reactionLeft = 0;
	}

	/**
	 * Precise survival aims (a block clutch clicking a moving face mid-air) may close more of the remaining error per
	 * tick than {@link Settings#gain()}; the speed cap and acceleration limit still apply, so it is never a snap.
	 * Applies to the next {@link #step} only (NaN = settings gain).
	 */
	public void setGainForNextStep(double gain) {
		this.gainOverride = gain;
	}

	/** Forget motion state (call on stop, death, world change). */
	public void reset() {
		velYaw = velPitch = noiseYaw = noisePitch = 0;
		lastDesiredYaw = lastDesiredPitch = Double.NaN;
		reactionLeft = 0;
		overshootYaw = overshootPitch = 0;
		urgent = false;
	}

	/** Signal that a new target was acquired: the controller waits a short, randomised reaction time. */
	public void onNewTarget() {
		reactionLeft = urgent ? 0 : rnd.rangeInt(settings.reactionTicksMin(), settings.reactionTicksMax());
		lastDesiredYaw = lastDesiredPitch = Double.NaN;
	}

	public boolean reacting() {
		return reactionLeft > 0;
	}

	/** Current angular velocity, degrees per tick: {yaw, pitch}. */
	public double[] velocity() {
		return new double[] {velYaw, velPitch};
	}

	/**
	 * Advances one tick.
	 *
	 * @param current the current view rotation
	 * @param desired where the agent wants to look (the target as observed now; no lead needed, the feed-forward
	 *                provides the one tick until the next action)
	 * @return the rotation to reach by the end of this tick
	 */
	public Rotation step(Rotation current, Rotation desired) {
		Settings s = settings;
		double gain = Double.isNaN(gainOverride) ? s.gain() : Math.max(s.gain(), Math.min(0.9, gainOverride));
		gainOverride = Double.NaN;
		double accel = urgent ? s.maxAccel() * 2 : s.maxAccel();
		double errYaw = Angles.wrap(desired.yaw() - current.yaw());
		double errPitch = desired.pitch() - current.pitch();

		// Feed-forward: how far the desired rotation itself moved since last tick (target motion), ignoring jumps.
		double ffYaw = 0, ffPitch = 0;
		if (!Double.isNaN(lastDesiredYaw)) {
			ffYaw = Angles.wrap(desired.yaw() - lastDesiredYaw);
			ffPitch = desired.pitch() - lastDesiredPitch;
			if (Math.hypot(ffYaw, ffPitch) > s.maxSpeed()) {
				ffYaw = 0;
				ffPitch = 0;
			}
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
			if (err > 45 && overshootYaw == 0 && overshootPitch == 0 && s.overshootChance() > 0 && rnd.chance(s.overshootChance())) {
				double mag = Math.min(6.0, err * rnd.range(0.03, 0.08));
				overshootYaw = mag * errYaw / err;
				overshootPitch = mag * errPitch / err;
			}
			if (err < 8) {
				overshootYaw *= 0.5;
				overshootPitch *= 0.5;
				if (Math.abs(overshootYaw) < 0.05) overshootYaw = 0;
				if (Math.abs(overshootPitch) < 0.05) overshootPitch = 0;
			}
			double ey = errYaw + overshootYaw, ep = errPitch + overshootPitch;
			double e = Math.hypot(ey, ep);
			double close;
			if (e < DEAD_ZONE_DEG) {
				close = 0;
			} else {
				close = Math.min(s.maxSpeed(), Math.min(0.8 * Math.sqrt(2 * accel * e), Math.max(gain * e, Math.min(e, 0.3))));
				close = Math.min(close, e); // never more than the remaining error in one tick
			}
			wantYaw = e > 0 ? ey / e * close + ffYaw : ffYaw;
			wantPitch = e > 0 ? ep / e * close + ffPitch : ffPitch;
			double sp = Math.hypot(wantYaw, wantPitch);
			if (sp > s.maxSpeed()) {
				wantYaw *= s.maxSpeed() / sp;
				wantPitch *= s.maxSpeed() / sp;
			}
		}
		// Acceleration limit on the velocity vector (direction changes are gradual too).
		double dvy = wantYaw - velYaw, dvp = wantPitch - velPitch;
		double dv = Math.hypot(dvy, dvp);
		if (dv > accel) {
			dvy *= accel / dv;
			dvp *= accel / dv;
		}
		velYaw += dvy;
		velPitch += dvp;

		// Optional smooth bounded noise (off by default), larger while moving fast.
		if (s.noiseDeg() > 0) {
			double motion = Math.min(1.0, Math.hypot(velYaw, velPitch) / 10.0);
			double amp = s.noiseDeg() * (0.25 + 0.75 * motion);
			noiseYaw = noiseYaw * 0.8 + rnd.gaussian(0, amp, 2.5) * 0.2;
			noisePitch = noisePitch * 0.8 + rnd.gaussian(0, amp * 0.6, 2.5) * 0.2;
		} else {
			noiseYaw = noisePitch = 0;
		}

		double yaw = current.yaw() + velYaw + noiseYaw;
		double pitch = clamp(current.pitch() + velPitch + noisePitch, -90.0, 90.0);
		if (pitch == 90.0 || pitch == -90.0) velPitch = 0;
		return new Rotation(yaw, pitch);
	}

	private static double clamp(double v, double lo, double hi) {
		return v < lo ? lo : (v > hi ? hi : v);
	}
}
