package io.github.waldas1981.mineprism.core.aim;

import io.github.waldas1981.mineprism.core.aim.AimController.Rotation;
import io.github.waldas1981.mineprism.core.math.Angles;
import io.github.waldas1981.mineprism.core.math.Box;
import io.github.waldas1981.mineprism.core.math.SeededRandom;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Repeatable camera/aim benchmark. A stationary observer (eye at 1.62) aims at a target that moves according to a
 * scenario; the controller is stepped once per 50 ms tick with the target position as observed {@code delayTicks}
 * ago (network latency), and the camera is sampled at a given frame rate either with the old per-tick application
 * (rotation set once per tick: {@link FrameMode#TICK_STEP}) or with {@link FrameAim} ({@link FrameMode#FRAME}).
 * All motion is seeded; the same arguments give the same numbers.
 */
public final class AimBench {
	public enum FrameMode {
		TICK_STEP, FRAME
	}

	public enum Scenario {
		/** Static target 120 degrees to the side, 3 m away. */
		ACQUIRE,
		/** Target 2.4 m ahead strafing at 0.25 b/t, reversing direction every 6-18 ticks, jumping now and then. */
		STRAFE,
		/** Target circling the observer at 2.5 m with 0.25 b/t. */
		ORBIT,
		/** Target A ahead; at tick 30 the agent switches to target B 100 degrees right, 4 m away. */
		SWITCH,
		/** From looking at a player ahead to the top face of a block in front of the feet (placement aim). */
		PLACE
	}

	/** One controller under test. */
	public interface Stepper {
		Rotation step(Rotation current, Rotation desired);

		void onNewTarget();
	}

	public static Stepper of(AimController c) {
		return new Stepper() {
			public Rotation step(Rotation cur, Rotation d) {
				return c.step(cur, d);
			}

			public void onNewTarget() {
				c.onNewTarget();
			}
		};
	}

	public static Stepper of(LegacyAimController c) {
		return new Stepper() {
			public Rotation step(Rotation cur, Rotation d) {
				return c.step(cur, d);
			}

			public void onNewTarget() {
				c.onNewTarget();
			}
		};
	}

	public record Result(Scenario scenario, FrameMode mode, int fps, int delayTicks, int acquireTick, double onTargetPct,
			double errMean, double errP95, double overshootDeg, double maxSpeedDegS, double maxAccelDegS2,
			double maxFrameStep, int snapFrames, int frames, int reversalsSettled) {
		public String row() {
			return String.format(Locale.ROOT, "| %s | %s | %d | %d | %s | %.0f%% | %.1f / %.1f | %.1f | %.0f | %.0f | %.1f | %d/%d | %d |",
					scenario, mode, fps, delayTicks, acquireTick < 0 ? "never" : Integer.toString(acquireTick), onTargetPct * 100,
					errMean, errP95, overshootDeg, maxSpeedDegS, maxAccelDegS2, maxFrameStep, snapFrames, frames,
					reversalsSettled);
		}

		public static String header() {
			return "| scenario | camera | fps | delay t | action ready t | on target | err mean / p95 deg | overshoot deg | max deg/s | max deg/s^2 | max frame step deg | snap frames | settled reversals |\n"
					+ "|---|---|---|---|---|---|---|---|---|---|---|---|---|";
		}
	}

	private static final Vec3d EYE = new Vec3d(0, 1.62, 0);

	/** Target state at one tick: aim point and hitbox (for players) or block box (PLACE). */
	private record TargetState(Vec3d aim, Box box, int targetIndex) {
	}

	private static List<TargetState> track(Scenario sc, int ticks, long seed) {
		SeededRandom r = new SeededRandom(seed);
		List<TargetState> out = new ArrayList<>(ticks);
		double x = 0, z = 2.4, y = 0, vy = 0, dir = 1;
		int nextFlip = r.rangeInt(6, 18);
		for (int t = 0; t < ticks; t++) {
			Vec3d feet;
			int idx = 0;
			switch (sc) {
				case ACQUIRE -> {
					double a = Math.toRadians(120);
					feet = new Vec3d(-Math.sin(a) * 3, 0, Math.cos(a) * 3);
				}
				case STRAFE -> {
					if (--nextFlip <= 0) {
						dir = -dir;
						nextFlip = r.rangeInt(6, 18);
					}
					x += dir * 0.25;
					if (Math.abs(x) > 3) {
						x = Math.signum(x) * 3;
						dir = -Math.signum(x);
					}
					if (y <= 0 && r.chance(0.05)) vy = 0.42;
					y += vy;
					vy = (vy - 0.08) * 0.98;
					if (y <= 0) {
						y = 0;
						vy = 0;
					}
					feet = new Vec3d(x, y, z);
				}
				case ORBIT -> {
					double a = t * 0.25 / 2.5;
					feet = new Vec3d(-Math.sin(a) * 2.5, 0, Math.cos(a) * 2.5);
				}
				case SWITCH -> {
					if (t < 30) {
						feet = new Vec3d(0, 0, 3);
					} else {
						double a = Math.toRadians(100);
						feet = new Vec3d(-Math.sin(a) * 4, 0, Math.cos(a) * 4);
						idx = 1;
					}
				}
				case PLACE -> {
					if (t < 10) {
						feet = new Vec3d(0, 0, 3);
					} else {
						// top face of the block at (0,-1,1): aim at its centre
						out.add(new TargetState(new Vec3d(0.5, 0.0, 1.5), new Box(0, -1, 1, 1, 0, 2), 1));
						continue;
					}
				}
				default -> throw new IllegalStateException();
			}
			Box box = Box.ofCenterFeet(feet, 0.6, 1.8);
			out.add(new TargetState(feet.add(0, 1.2, 0), box, idx));
		}
		return out;
	}

	/** Current pipeline: per-frame camera, controller feed-forward only (no extra lead). */
	public static Result run(Scenario sc, Stepper ctl, FrameMode mode, int fps, int delayTicks, long seed) {
		return run(sc, ctl, mode, fps, delayTicks, seed, mode == FrameMode.FRAME ? 0 : 1);
	}

	/**
	 * @param leadTicks extra lead the agent adds to the aim point (the old agent used {@code tracker.predict(1)}, i.e.
	 *                  1, on top of the controller's feed-forward)
	 */
	public static Result run(Scenario sc, Stepper ctl, FrameMode mode, int fps, int delayTicks, long seed, int leadTicks) {
		int ticks = switch (sc) {
			case ACQUIRE -> 80;
			case SWITCH -> 90;
			case PLACE -> 60;
			default -> 200;
		};
		List<TargetState> truth = track(sc, ticks + 1, seed);
		final long tickNs = 50_000_000L;
		long frameNs = 1_000_000_000L / fps;
		FrameAim frame = new FrameAim();
		double yaw = 0, pitch = 0; // camera
		double appliedYaw = 0, appliedPitch = 0; // TICK_STEP: rotation set at the last tick
		ctl.onNewTarget();
		int lastIdx = 0;
		List<Double> errs = new ArrayList<>();
		int onTarget = 0, counted = 0, acquire = -1, streak = 0;
		double overshoot = 0;
		double maxSpeed = 0, maxAccel = 0, maxStep = 0;
		int snaps = 0, frames = 0, reversals = 0;
		double prevVelYaw = Double.NaN, prevVelPitch = 0, prevSettledVel = 0;
		double prevLead = 0; // for lead velocity estimate
		long now = 0, nextFrame = 0;
		AimController.Settings limits = AimController.Settings.defaults();
		for (int t = 0; t < ticks; t++) {
			TargetState obs = truth.get(Math.max(0, t - delayTicks));
			TargetState prevObs = truth.get(Math.max(0, t - delayTicks - 1));
			if (obs.targetIndex() != lastIdx) {
				ctl.onNewTarget();
				lastIdx = obs.targetIndex();
			}
			// Same aim point rule as the agent: observed aim point led by the observed velocity for the delay.
			Vec3d vel = obs.targetIndex() == prevObs.targetIndex() ? obs.aim().sub(prevObs.aim()) : Vec3d.ZERO;
			Vec3d aimPoint = obs.aim().add(vel.scale(delayTicks + leadTicks));
			Rotation desired = new Rotation(Angles.yawTo(EYE, aimPoint), Angles.pitchTo(EYE, aimPoint));
			double curYaw, curPitch;
			if (mode == FrameMode.FRAME && frame.active()) {
				double[] s = frame.sample(now);
				curYaw = s[0];
				curPitch = s[1];
			} else {
				curYaw = mode == FrameMode.TICK_STEP ? appliedYaw : yaw;
				curPitch = mode == FrameMode.TICK_STEP ? appliedPitch : pitch;
			}
			Rotation next = ctl.step(new Rotation(curYaw, curPitch), desired);
			if (mode == FrameMode.FRAME) {
				frame.beginTick(now, curYaw, curPitch, next.yaw(), next.pitch());
			} else {
				appliedYaw = next.yaw();
				appliedPitch = next.pitch();
			}
			// frames until the next tick
			long tickEnd = now + tickNs;
			while (nextFrame < tickEnd) {
				double ny, np;
				if (mode == FrameMode.FRAME) {
					double[] s = frame.sample(nextFrame);
					ny = s[0];
					np = s[1];
				} else {
					ny = appliedYaw;
					np = appliedPitch;
				}
				double dy = Angles.wrap(ny - yaw), dp = np - pitch;
				double step = Math.hypot(dy, dp);
				double dt = frameNs / 1e9;
				double vY = dy / dt, vP = dp / dt;
				if (frames > 0) {
					maxStep = Math.max(maxStep, step);
					maxSpeed = Math.max(maxSpeed, step / dt);
					if (!Double.isNaN(prevVelYaw)) maxAccel = Math.max(maxAccel, Math.hypot(vY - prevVelYaw, vP - prevVelPitch) / dt);
					// A snap: more rotation in one frame than the configured top speed allows for that frame's duration.
					if (step > limits.maxSpeed() * 20.0 * dt * 1.5 + 0.05) snaps++;
				}
				prevVelYaw = vY;
				prevVelPitch = vP;
				yaw = yaw + dy;
				pitch = np;
				frames++;
				nextFrame += frameNs;
			}
			now = tickEnd;
			// Metrics against the target where the next attack happens: with TICK_STEP the rotation is set and the
			// attack sent in the same tick (target at t); with FRAME the camera reaches the rotation by the end of the
			// tick and the next tick's attack uses it (target at t+1). Both are the client's own view of the target,
			// which is what the client-side crosshair check uses.
			TargetState tr = truth.get(mode == FrameMode.FRAME ? t + 1 : t);
			Vec3d dir = Angles.direction(yaw, pitch);
			boolean hit = tr.box().rayIntersect(EYE, dir, 6.0) >= 0;
			double err = Angles.angleToPoint(EYE, yaw, pitch, tr.aim());
			boolean settledPhase = sc == Scenario.ACQUIRE || sc == Scenario.PLACE
					|| (sc == Scenario.SWITCH && t >= 30);
			if (hit) {
				if (++streak >= 3 && acquire < 0 && (sc != Scenario.SWITCH || t >= 30) && (sc != Scenario.PLACE || t >= 10)) {
					// action latency: with FRAME the on-target rotation is used by the NEXT tick's action
					acquire = t - 2 - (sc == Scenario.SWITCH ? 30 : sc == Scenario.PLACE ? 10 : 0)
							+ (mode == FrameMode.FRAME ? 1 : 0);
				}
			} else {
				streak = 0;
			}
			if (sc == Scenario.STRAFE || sc == Scenario.ORBIT) {
				if (t >= 20) {
					counted++;
					if (hit) onTarget++;
					errs.add(err);
				}
			} else if (acquire >= 0) {
				counted++;
				if (hit) onTarget++;
				errs.add(err);
			}
			if (settledPhase && acquire >= 0) {
				// overshoot: crosshair past the (static) target along the approach direction
				double past = signedPast(sc, yaw, pitch, tr);
				overshoot = Math.max(overshoot, past);
				double v = Angles.wrap(yaw - curYaw);
				if (Math.abs(v) > 0.05 && Math.abs(prevSettledVel) > 0.05 && Math.signum(v) != Math.signum(prevSettledVel)) reversals++;
				if (Math.abs(v) > 0.05) prevSettledVel = v;
			}
			prevLead = 0;
		}
		double[] e = errs.stream().mapToDouble(Double::doubleValue).sorted().toArray();
		double mean = Arrays.stream(e).average().orElse(Double.NaN);
		double p95 = e.length == 0 ? Double.NaN : e[Math.min(e.length - 1, (int) Math.floor(e.length * 0.95))];
		return new Result(sc, mode, fps, delayTicks, acquire, counted == 0 ? 0 : (double) onTarget / counted, mean, p95,
				overshoot, maxSpeed, maxAccel, maxStep, snaps, frames, reversals);
	}

	/** Degrees the crosshair is beyond the static target, measured along the direction of the initial error. */
	private static double signedPast(Scenario sc, double yaw, double pitch, TargetState tr) {
		double ty = Angles.yawTo(EYE, tr.aim()), tp = Angles.pitchTo(EYE, tr.aim());
		double ey = Angles.wrap(yaw - ty), ep = pitch - tp;
		// approach direction: from the start view (yaw 0, pitch 0) toward the target
		double ay = Angles.wrap(ty - (sc == Scenario.SWITCH ? Angles.yawTo(EYE, new Vec3d(0, 1.2, 3)) : 0));
		double ap = tp - (sc == Scenario.SWITCH ? Angles.pitchTo(EYE, new Vec3d(0, 1.2, 3)) : 0);
		double n = Math.hypot(ay, ap);
		if (n < 1e-6) return 0;
		return Math.max(0, (ey * ay + ep * ap) / n);
	}

	/** Prints the full comparison table (baseline vs current) for the docs. */
	public static void main(String[] args) {
		System.out.println(Result.header());
		for (Scenario sc : Scenario.values()) {
			for (int fps : new int[] {30, 60, 144, 240}) {
				for (int delay : new int[] {0, 2, 5}) {
					if (fps != 144 && delay != 0) continue;
					System.out.println("| baseline " + run(sc, of(new LegacyAimController(LegacyAimController.legacyDefaults(),
							new SeededRandom(7))), FrameMode.TICK_STEP, fps, delay, 11).row().substring(1));
					System.out.println("| current " + run(sc, of(new AimController(AimController.Settings.defaults(),
							new SeededRandom(7))), FrameMode.FRAME, fps, delay, 11).row().substring(1));
				}
			}
		}
	}
}
