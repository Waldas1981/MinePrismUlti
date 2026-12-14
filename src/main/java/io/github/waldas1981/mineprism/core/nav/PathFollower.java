package io.github.waldas1981.mineprism.core.nav;

import io.github.waldas1981.mineprism.core.math.Vec3d;
import java.util.ArrayList;
import java.util.List;

/** Follows a block path produced by {@link AStarPathfinder}, with stuck detection and replan requests. */
public final class PathFollower {
	private List<Pos> path = new ArrayList<>();
	private int index;
	private double bestDist = Double.MAX_VALUE;
	private int noProgressTicks;
	private boolean stuck;

	public void setPath(List<Pos> p) {
		path = new ArrayList<>(p);
		index = path.size() > 1 ? 1 : 0;
		bestDist = Double.MAX_VALUE;
		noProgressTicks = 0;
		stuck = false;
	}

	public void clear() {
		path.clear();
		index = 0;
		stuck = false;
	}

	public boolean hasPath() {
		return index < path.size();
	}

	public boolean stuck() {
		return stuck;
	}

	public List<Pos> remaining() {
		return index < path.size() ? path.subList(index, path.size()) : List.of();
	}

	/** Output for one tick: horizontal direction to walk and whether to jump. */
	public record Step(Vec3d direction, boolean jump, boolean finished) {
	}

	public Step tick(Vec3d feet, boolean onGround, boolean horizontalCollision) {
		if (!hasPath()) return new Step(Vec3d.ZERO, false, true);
		Pos wp = path.get(index);
		Vec3d target = new Vec3d(wp.x() + 0.5, wp.y(), wp.z() + 0.5);
		double dh = target.horizontalDistanceTo(feet);
		// Advance when the waypoint is reached (feet inside the block column, roughly at its height).
		while (dh < 0.35 && Math.abs(feet.y() - wp.y()) < 1.2) {
			index++;
			bestDist = Double.MAX_VALUE;
			noProgressTicks = 0;
			if (!hasPath()) return new Step(Vec3d.ZERO, false, true);
			wp = path.get(index);
			target = new Vec3d(wp.x() + 0.5, wp.y(), wp.z() + 0.5);
			dh = target.horizontalDistanceTo(feet);
		}
		if (dh < bestDist - 0.05) {
			bestDist = dh;
			noProgressTicks = 0;
		} else if (++noProgressTicks > 30) {
			stuck = true;
		}
		boolean jump = onGround && (wp.y() > feet.y() + 0.5 || (horizontalCollision && dh > 0.3));
		return new Step(target.sub(feet).horizontal().normalize(), jump, false);
	}
}
