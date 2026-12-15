package io.github.waldas1981.mineprism.core.aim;

import io.github.waldas1981.mineprism.core.math.Angles;

/**
 * Frame-rate-independent camera motion between client ticks.
 *
 * <p>The decision core runs at 20 ticks per second and the {@link AimController} decides where the view should be at
 * the end of each tick. Applying that rotation once per tick makes the camera stand still for several frames and then
 * jump, which at 144 FPS shows as a visible single-frame snap every 50 ms. This class instead moves the view every
 * rendered frame along a cubic Hermite curve from the rotation at the start of the tick to the tick's target, with
 * the start tangent equal to the velocity the camera already had (so velocity is continuous across ticks) and the
 * end tangent equal to the tick's average velocity. The path depends only on time, not on the frame rate: higher
 * FPS just samples it more finely.
 *
 * <p>Time comes from the caller (nanoseconds) so tests can replay exact frame timings. The tick length is measured
 * (exponential average of the observed tick spacing) so a server or client running slower than 20 TPS does not make
 * the camera arrive early and stop.
 */
public final class FrameAim {
	private static final double DEFAULT_TICK_NANOS = 50_000_000.0;

	private double y0, p0, y1, p1;
	private double vy0, vp0, vy1, vp1; // degrees per tick
	private long start;
	private long lastBegin = Long.MIN_VALUE;
	private double tickNanos = DEFAULT_TICK_NANOS;
	private boolean active;
	private double shownT; // furthest point of this segment a frame has shown (0..1)

	public void reset() {
		active = false;
		lastBegin = Long.MIN_VALUE;
		tickNanos = DEFAULT_TICK_NANOS;
		vy0 = vp0 = vy1 = vp1 = 0;
	}

	public boolean active() {
		return active;
	}

	/** Measured length of one client tick in nanoseconds. */
	public double tickNanos() {
		return tickNanos;
	}

	/**
	 * Starts a new segment for this tick.
	 *
	 * @param now      current time in nanoseconds
	 * @param curYaw   the view right now (normally {@link #sample} of the previous segment)
	 * @param curPitch the view right now
	 * @param toYaw    the controller's rotation for the end of this tick
	 * @param toPitch  the controller's rotation for the end of this tick
	 */
	public void beginTick(long now, double curYaw, double curPitch, double toYaw, double toPitch) {
		if (lastBegin != Long.MIN_VALUE) {
			double dt = now - lastBegin;
			if (dt > 5_000_000 && dt < 250_000_000) tickNanos = tickNanos * 0.8 + dt * 0.2;
		}
		lastBegin = now;
		double[] v = active ? velocity(now) : new double[] {0, 0};
		y0 = curYaw;
		p0 = curPitch;
		y1 = curYaw + Angles.wrap(toYaw - curYaw);
		p1 = toPitch;
		vy0 = v[0];
		vp0 = v[1];
		vy1 = y1 - y0;
		vp1 = p1 - p0;
		start = now;
		active = true;
		shownT = 0;
	}

	/** Rotation to show at time {@code now}: {yaw, pitch}. Holds the target once the tick's time has passed. */
	public double[] sample(long now) {
		if (!active) return null;
		double t = Math.min(1.0, Math.max(0.0, (now - start) / tickNanos));
		shownT = Math.max(shownT, t);
		double t2 = t * t, t3 = t2 * t;
		double h00 = 2 * t3 - 3 * t2 + 1, h10 = t3 - 2 * t2 + t, h01 = -2 * t3 + 3 * t2, h11 = t3 - t2;
		double yaw = h00 * y0 + h10 * vy0 + h01 * y1 + h11 * vy1;
		double pitch = h00 * p0 + h10 * vp0 + h01 * p1 + h11 * vp1;
		return new double[] {yaw, Math.max(-90.0, Math.min(90.0, pitch))};
	}

	/** Current angular velocity (degrees per tick) along the segment; zero once the target is reached. */
	public double[] velocity(long now) {
		if (!active) return new double[] {0, 0};
		double t = (now - start) / tickNanos;
		if (t >= 1.0) {
			// The camera holds at the target once the tick's time is up. Tick timing jitters by a few ms, so fade the
			// tangent out over a quarter tick instead of dropping it to zero (which would make every slightly late
			// tick start from rest and stutter).
			double k = Math.max(0.0, 1.0 - (t - 1.0) * 4.0);
			return new double[] {vy1 * k, vp1 * k};
		}
		t = Math.max(0.0, t);
		double t2 = t * t;
		double d00 = 6 * t2 - 6 * t, d10 = 3 * t2 - 4 * t + 1, d01 = -6 * t2 + 6 * t, d11 = 3 * t2 - 2 * t;
		return new double[] {d00 * y0 + d10 * vy0 + d01 * y1 + d11 * vy1, d00 * p0 + d10 * vp0 + d01 * p1 + d11 * vp1};
	}

	/**
	 * The end of the current segment if no frame has shown it yet, else {@code null}. The agent decides each tick
	 * from the view as it is at the start of that tick and assumes the previous tick's rotation was reached (actions
	 * are sent from it). When the last frame of a tick came before the tick's time was up (low frame rate, or a
	 * frame rendered right after the tick as in the client game test), the view would otherwise lag behind the
	 * curve. The caller applies this at the start of the next tick: it is the point of the same continuous curve
	 * that time has reached, so the next frame continues the curve; the remaining part of one tick's step is
	 * bounded by the controller's speed limit, like the per-tick mode.
	 */
	public double[] pendingTarget() {
		return active && shownT < 1.0 ? new double[] {y1, p1} : null;
	}

	/** End rotation of the current segment: {yaw, pitch}. */
	public double[] target() {
		return active ? new double[] {y1, p1} : null;
	}
}
