package io.github.waldas1981.mineprism.core.model;

import io.github.waldas1981.mineprism.core.math.Vec3d;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Measured velocities of nearby entities from their positions on consecutive ticks. The client's reported motion of
 * other entities ({@code getKnownMovement}) depends on occasional motion packets and can read near zero for a mob
 * that is visibly falling; a position delta is what the player actually sees. Uses the larger-magnitude of the two
 * per axis, so a fresh motion packet (e.g. a knockback) is not hidden by a lagging position either.
 */
public final class MotionTracker {
	private record Seen(long tick, Vec3d pos) {
	}

	private final Map<Integer, Seen> last = new HashMap<>();

	/** Records this tick's positions and returns the entities with measured velocities. */
	public List<EntityView> update(long tick, List<EntityView> entities) {
		List<EntityView> out = new ArrayList<>(entities.size());
		for (EntityView e : entities) {
			Seen s = last.get(e.id());
			EntityView v = e;
			if (s != null && tick - s.tick() == 1) {
				Vec3d d = e.pos().sub(s.pos());
				if (d.length() < 8) { // a teleport (pearl, /tp) is not a velocity
					Vec3d r = e.velocity();
					Vec3d m = new Vec3d(pick(d.x(), r.x()), pick(d.y(), r.y()), pick(d.z(), r.z()));
					v = withVelocity(e, m);
				}
			}
			last.put(e.id(), new Seen(tick, e.pos()));
			out.add(v);
		}
		if (last.size() > 256) last.values().removeIf(s -> tick - s.tick() > 40);
		return out;
	}

	public void clear() {
		last.clear();
	}

	private static double pick(double measured, double reported) {
		return Math.abs(measured) >= Math.abs(reported) ? measured : reported;
	}

	public static EntityView withVelocity(EntityView e, Vec3d vel) {
		return new EntityView(e.id(), e.name(), e.kind(), e.pos(), vel, e.box(), e.eyeHeight(), e.health(), e.maxHealth(),
				e.absorption(), e.armor(), e.onGround(), e.sprinting(), e.sneaking(), e.blocking(), e.usingItem(), e.hurtTime(),
				e.sameTeam(), e.invisible(), e.mainHand(), e.offHand(), e.yaw(), e.pitch());
	}
}
