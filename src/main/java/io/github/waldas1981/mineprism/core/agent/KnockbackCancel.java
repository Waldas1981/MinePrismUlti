package io.github.waldas1981.mineprism.core.agent;

import io.github.waldas1981.mineprism.core.inventory.ItemRole;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.blocks.BlockTraits;
import io.github.waldas1981.mineprism.core.model.SelfView;
import io.github.waldas1981.mineprism.core.model.WorldView;
import io.github.waldas1981.mineprism.core.nav.Pos;

/**
 * Knockback cancel with a cobweb or a water bucket: the way most players stop a hit from carrying them off an edge
 * when they have no blocks. Knocked toward an edge while still over the floor, they put a web (or water) on the
 * floor in front of them, in the path of their body.
 *
 * <ul>
 * <li><b>Cobweb</b>: {@code WebBlock.entityInside} calls {@code makeStuckInBlock(0.25, 0.05)}, so the motion is
 * cut to a quarter horizontally and a twentieth vertically every tick the body is in it. That stops the knockback.
 * A web has no collision box, so it can even be placed in the cell the body is in.</li>
 * <li><b>Water</b>: in water the horizontal motion is multiplied by 0.8 a tick instead of 0.91 in the air, so the
 * knockback carries about half as far (0.4 a tick: ~2 blocks instead of ~4.4). It does not stop it.</li>
 * </ul>
 *
 * <p>The plan is the first floor cell on the predicted path (EdgeClutch physics) whose top the body still overlaps,
 * with a standable block under it: aim at that block's top face and use the item on it.
 */
public final class KnockbackCancel {
	private KnockbackCancel() {
	}

	/** Predicted fall damage from which the cancel is wanted (the void always counts). */
	public static final int MIN_DAMAGE = 2;

	/**
	 * One planned use. {@code cells} are the air cells on the floor that the body overlaps on its way to the edge
	 * (the current one first): an item put in any of them works. {@code support} is the block under the cell that
	 * {@code aim} (a point on its top face, as close to straight below the feet as possible) is on.
	 */
	public record Plan(ItemRole item, java.util.Set<Pos> cells, Pos support, Vec3d aim, String reason) {
		/** Whether clicking the top face of {@code block} puts the item in one of the planned cells. */
		public boolean accepts(Pos block, int face) {
			return face == 1 && cells.contains(new Pos(block.x(), block.y() + 1, block.z()));
		}
	}

	/**
	 * The plan, or null when the predicted path is safe, already off the floor, or no cell is in reach.
	 *
	 * <p>The aim is the floor just under where the feet will be next tick: looking down needs no turn around (the
	 * edge is usually behind a player who faces the hitter), and a web has no collision box, so it may go in the
	 * cell the body is in.
	 *
	 * @param web   a cobweb is in the hotbar
	 * @param water a water bucket is in the hotbar and water works here
	 */
	public static Plan plan(WorldView w, SelfView s, double reach, boolean web, boolean water) {
		if (!web && !water) return null;
		if (s.inWater() || s.inLava() || s.inWeb() || s.gliding() || s.passenger() || s.onClimbable()) return null;
		if (s.velocity().horizontal().length() < 0.15) return null; // not being carried
		EdgeClutch.Landing l = EdgeClutch.predict(w, s.pos(), s.velocity(), s.onGround(), s.fallDistance());
		if (!l.overFloorAtStart() || !EdgeClutch.dangerous(l, MIN_DAMAGE)) return null;
		double floor = EdgeClutch.groundUnderBox(w, s.pos(), s.pos().y() + 0.01, 3);
		if (Double.isNaN(floor)) return null;
		int top = (int) Math.floor(floor + 1e-6); // the level of the cells above the floor blocks
		java.util.Set<Pos> cells = new java.util.LinkedHashSet<>();
		java.util.List<Vec3d> path = new java.util.ArrayList<>();
		path.add(s.pos());
		path.addAll(l.path());
		for (Vec3d p : path) {
			if (p.y() < top - 0.05) break; // past the edge: below the floor level
			if (p.y() >= top + 1) continue; // lifted above the cell: the body would miss a web on the floor
			for (double dx : new double[] {0, -0.29, 0.29}) {
				for (double dz : new double[] {0, -0.29, 0.29}) {
					Pos cell = new Pos((int) Math.floor(p.x() + dx), top, (int) Math.floor(p.z() + dz));
					BlockTraits c = w.traitsAt(cell.x(), cell.y(), cell.z());
					if (!c.replaceable() || c.water() || c.climbable() || c.lava()) continue;
					if (!w.isStandable(cell.x(), top - 1, cell.z())) continue;
					if (s.eye().distanceTo(new Vec3d(cell.x() + 0.5, top, cell.z() + 0.5)) > reach) continue;
					cells.add(cell);
				}
			}
		}
		if (cells.isEmpty()) return null;
		// Aim under the next-tick feet if that cell is planned, else at the first planned cell.
		Vec3d next = l.path().isEmpty() ? s.pos() : l.path().get(0);
		Pos under = new Pos((int) Math.floor(next.x()), top, (int) Math.floor(next.z()));
		Pos target = cells.contains(under) ? under : cells.iterator().next();
		double m = 0.2;
		double ax = Math.max(target.x() + m, Math.min(target.x() + 1 - m, next.x()));
		double az = Math.max(target.z() + m, Math.min(target.z() + 1 - m, next.z()));
		Vec3d aim = new Vec3d(ax, top, az);
		ItemRole item = web ? ItemRole.COBWEB : ItemRole.WATER_BUCKET;
		String why = l.voidBelow() ? "knocked toward the void" : "knocked toward a " + l.damage() + "-damage fall";
		return new Plan(item, cells, new Pos(target.x(), top - 1, target.z()), aim,
				why + ": " + (web ? "cobweb" : "water") + " on the floor in the path (" + cells.size() + " cells)");
	}

	/** Horizontal distance a knockback of {@code speed} carries with per-tick factor {@code drag} (geometric sum). */
	public static double carry(double speed, double drag) {
		return speed / (1 - drag);
	}
}
