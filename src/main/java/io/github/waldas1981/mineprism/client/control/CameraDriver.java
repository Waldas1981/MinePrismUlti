package io.github.waldas1981.mineprism.client.control;

import io.github.waldas1981.mineprism.core.aim.FrameAim;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

/**
 * Moves the local player's view every rendered frame toward the rotation the agent chose for the current tick, using
 * {@link FrameAim} (a smooth curve whose shape depends on time, not on the frame rate). Called once per tick with the
 * new target and once per frame right after vanilla's own mouse turning ({@code MouseHandler.handleAccumulatedMovement},
 * see {@code MouseHandlerMixin}), so the view changes at the same point in the frame a mouse would change it.
 *
 * <p>Rotation changes this class did not make (the user's mouse, a server-forced rotation) are never overwritten: the
 * driver stops for the rest of the tick and reports the amount so the controller's manual-input detection still works.
 * If no frame was rendered during a tick (minimised window, frame callback missing), the next tick first applies the
 * previous target directly so the agent is never left facing the wrong way.
 */
public final class CameraDriver {
	private final FrameAim aim = new FrameAim();
	private boolean driving;
	private boolean framedThisTick;
	private float lastYaw = Float.NaN, lastPitch = Float.NaN;
	private double foreignDegrees;
	private long frames, ticks, ticksWithoutFrames, catchUps;

	/**
	 * Called at the start of each client tick, before perception reads the view: finishes the previous tick's
	 * segment if no frame has shown its end yet (no frame at all, or only frames early in the tick), so the agent
	 * decides and acts from the rotation it chose for that tick. Rotation made by someone else is respected.
	 */
	public void catchUp(LocalPlayer p) {
		if (noteForeign(p)) {
			driving = false;
			return;
		}
		if (!driving) return;
		if (!framedThisTick) ticksWithoutFrames++;
		double[] t = aim.pendingTarget();
		if (t != null) {
			write(p, t[0], t[1]);
			catchUps++;
		}
		framedThisTick = true; // the segment's end is shown now; beginTick must not count this tick again
	}

	/** Starts this tick's segment from the current view toward {@code toYaw/toPitch}. */
	public void beginTick(LocalPlayer p, double toYaw, double toPitch) {
		noteForeign(p);
		if (driving && !framedThisTick) {
			ticksWithoutFrames++;
			double[] t = aim.pendingTarget();
			if (t != null) write(p, t[0], t[1]);
		}
		ticks++;
		aim.beginTick(System.nanoTime(), p.getYRot(), p.getXRot(), toYaw, Math.max(-90, Math.min(90, toPitch)));
		lastYaw = p.getYRot();
		lastPitch = p.getXRot();
		driving = true;
		framedThisTick = false;
	}

	/**
	 * Per-frame update. Foreign rotation is noted on every frame (also while idle, so mouse look is detected when the
	 * agent is not aiming); the view is only moved while a segment is active.
	 */
	public void onFrame(Minecraft mc) {
		LocalPlayer p = mc.player;
		if (p == null || mc.isPaused()) return;
		if (Float.isNaN(lastYaw)) {
			lastYaw = p.getYRot();
			lastPitch = p.getXRot();
		}
		if (noteForeign(p)) {
			driving = false; // someone else turned the view: respect it until the next tick
			return;
		}
		if (!driving) return;
		double[] r = aim.sample(System.nanoTime());
		if (r == null) return;
		write(p, r[0], r[1]);
		framedThisTick = true;
		frames++;
	}

	/**
	 * Stops moving the view (the agent has no look target this tick) but keeps watching for rotation made by
	 * someone else, so manual mouse look is still reported.
	 */
	public void stop() {
		driving = false;
		aim.reset();
	}

	/** Stops and forgets the reference view (agent paused/stopped, frame aim switched off, world change). */
	public void forget() {
		stop();
		lastYaw = lastPitch = Float.NaN;
		foreignDegrees = 0;
	}

	/** Starts watching from the current view without moving it (used when the agent has no look target). */
	public void idle(LocalPlayer p) {
		noteForeign(p);
		stop();
		if (Float.isNaN(lastYaw)) {
			lastYaw = p.getYRot();
			lastPitch = p.getXRot();
		}
	}

	/** Degrees of rotation made by someone else since the last call (mouse or server). */
	public double consumeForeignDegrees() {
		double d = foreignDegrees;
		foreignDegrees = 0;
		return d;
	}

	public boolean driving() {
		return driving;
	}

	/** {frames driven, ticks, ticks in which no frame was driven, ticks that started by finishing the segment}. */
	public long[] counters() {
		return new long[] {frames, ticks, ticksWithoutFrames, catchUps};
	}

	private boolean noteForeign(LocalPlayer p) {
		if (Float.isNaN(lastYaw)) return false;
		double d = Math.abs(wrap(p.getYRot() - lastYaw)) + Math.abs(p.getXRot() - lastPitch);
		if (d < 1e-3) return false;
		foreignDegrees += d;
		lastYaw = p.getYRot();
		lastPitch = p.getXRot();
		return true;
	}

	private void write(LocalPlayer p, double yaw, double pitch) {
		float oldY = p.getYRot(), oldX = p.getXRot();
		float ny = (float) yaw, nx = (float) Math.max(-90, Math.min(90, pitch));
		p.setYRot(ny);
		p.setXRot(nx);
		// Like Entity.turn (the mouse path): shift the previous-tick values by the same amount so third-person body
		// interpolation moves with the view instead of lagging behind it.
		p.yRotO += ny - oldY;
		p.xRotO = Math.max(-90f, Math.min(90f, p.xRotO + (nx - oldX)));
		lastYaw = ny;
		lastPitch = nx;
	}

	private static double wrap(double d) {
		d %= 360.0;
		if (d >= 180.0) d -= 360.0;
		if (d < -180.0) d += 360.0;
		return d;
	}
}
