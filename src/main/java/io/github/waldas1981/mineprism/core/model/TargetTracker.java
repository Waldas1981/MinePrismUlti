package io.github.waldas1981.mineprism.core.model;

import io.github.waldas1981.mineprism.core.math.Vec3d;

/**
 * Tracks one opponent over time: smoothed velocity and acceleration from observed positions, an uncertainty
 * estimate (how badly the constant-velocity model predicted recent positions), and simple behavioural
 * statistics. All outputs are <b>estimates</b> from client-visible movement; they are labelled as such in the UI.
 */
public final class TargetTracker {
	private final int entityId;
	private Vec3d lastPos;
	private Vec3d vel = Vec3d.ZERO;
	private Vec3d acc = Vec3d.ZERO;
	private Vec3d predictedNext;
	private double errorEma; // blocks
	private long lastSeenTick = Long.MIN_VALUE;
	private int observations;
	private int strafeFlips;
	private double lastLateralSign;
	private int hitsTaken; // times we saw hurtTime start on the target
	private int lastHurtTime;

	public TargetTracker(int entityId) {
		this.entityId = entityId;
	}

	public int entityId() {
		return entityId;
	}

	public void observe(long tick, EntityView e, Vec3d observerPos) {
		Vec3d p = e.pos();
		if (lastPos != null && tick - lastSeenTick <= 3) {
			long dt = Math.max(1, tick - lastSeenTick);
			Vec3d v = p.sub(lastPos).scale(1.0 / dt);
			Vec3d newAcc = v.sub(vel);
			acc = acc.scale(0.6).add(newAcc.scale(0.4));
			vel = vel.scale(0.35).add(v.scale(0.65));
			if (predictedNext != null) {
				double err = predictedNext.distanceTo(p);
				errorEma = errorEma * 0.85 + err * 0.15;
			}
			// Strafe statistics: sign of lateral velocity relative to the observer.
			Vec3d toUs = observerPos.sub(p).horizontal().normalize();
			double lateral = toUs.x() * v.z() - toUs.z() * v.x();
			double sign = Math.abs(lateral) < 0.03 ? 0 : Math.signum(lateral);
			if (sign != 0 && lastLateralSign != 0 && sign != lastLateralSign) strafeFlips++;
			if (sign != 0) lastLateralSign = sign;
		} else {
			vel = e.velocity();
			acc = Vec3d.ZERO;
		}
		if (e.hurtTime() > lastHurtTime && lastHurtTime == 0) hitsTaken++;
		lastHurtTime = e.hurtTime();
		lastPos = p;
		lastSeenTick = tick;
		observations++;
		predictedNext = predict(1);
	}

	/** Predicted feet position after {@code ticks} ticks (constant velocity, damped acceleration, gravity ignored on ground). */
	public Vec3d predict(int ticks) {
		if (lastPos == null) return null;
		Vec3d v = vel;
		Vec3d p = lastPos;
		for (int i = 0; i < ticks; i++) {
			p = p.add(v);
			v = v.add(acc.scale(Math.pow(0.5, i + 1)));
			v = new Vec3d(v.x() * 0.98, v.y(), v.z() * 0.98);
		}
		return p;
	}

	/** Uncertainty radius (blocks) for a prediction {@code ticks} ahead; grows with horizon and recent error. */
	public double uncertainty(int ticks) {
		double base = observations < 5 ? 0.6 : 0.15;
		return base + errorEma * Math.sqrt(Math.max(1, ticks)) + 0.02 * ticks;
	}

	public Vec3d velocity() {
		return vel;
	}

	public long lastSeenTick() {
		return lastSeenTick;
	}

	public int observations() {
		return observations;
	}

	/** Strafe direction changes per observed second; high values suggest an evasive (or jittery) opponent. */
	public double strafeRate() {
		return observations == 0 ? 0 : strafeFlips * 20.0 / observations;
	}

	public int hitsObserved() {
		return hitsTaken;
	}
}
