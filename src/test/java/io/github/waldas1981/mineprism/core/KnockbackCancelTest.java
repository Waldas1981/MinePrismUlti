package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.agent.Agent;
import io.github.waldas1981.mineprism.core.agent.ControlIntent;
import io.github.waldas1981.mineprism.core.agent.KnockbackCancel;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.diag.DecisionLog;
import io.github.waldas1981.mineprism.core.inventory.InventoryOp;
import io.github.waldas1981.mineprism.core.inventory.ItemRole;
import io.github.waldas1981.mineprism.core.math.Angles;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.ItemDescriptor;
import io.github.waldas1981.mineprism.core.model.SelfView;
import io.github.waldas1981.mineprism.core.nav.Pos;
import io.github.waldas1981.mineprism.core.place.PlacementEngine;
import org.junit.Test;

/** Knockback cancel with a cobweb or water (user clutch list #15, #23, #81, #82). */
public class KnockbackCancelTest {
	/** Platform x -5..0, z -3..3 at y=99 (top 100) over the void; the edge is at x = 1. */
	static Fixtures.FakeWorld platform() {
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		w.voidWorld = true;
		w.fill(-5, 99, -3, 0, 99, 3, Fixtures.FakeWorld.STONE);
		return w;
	}

	static SelfView self(Vec3d pos, Vec3d vel, boolean onGround, ItemDescriptor item) {
		Fixtures.SelfBuilder b = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(4, item);
		b.pos = pos;
		b.vel = vel;
		b.onGround = onGround;
		b.yaw = -90;
		b.pitch = 30;
		return b.build();
	}

	@Test
	public void aHitTowardTheEdgeGetsAWebOnTheFloorInThePath() {
		SelfView s = self(new Vec3d(-3.5, 100.2, 0.5), new Vec3d(0.9, 0.2, 0), false, Fixtures.COBWEBS);
		KnockbackCancel.Plan p = KnockbackCancel.plan(platform(), s, 4.3, true, false);
		assertNotNull(p);
		assertEquals(ItemRole.COBWEB, p.item());
		assertEquals("clicked on the floor's top face", 99, p.support().y());
		assertTrue("on the platform, ahead of us: " + p.support(), p.support().x() >= -3 && p.support().x() <= 0);
		assertTrue(p.reason(), p.reason().contains("void"));
		// Water is planned the same way when there is no web.
		KnockbackCancel.Plan wp = KnockbackCancel.plan(platform(), s, 4.3, false, true);
		assertNotNull(wp);
		assertEquals(ItemRole.WATER_BUCKET, wp.item());
	}

	@Test
	public void safeKnockbackOrAlreadyOffTheFloorPlansNothing() {
		Fixtures.FakeWorld w = platform();
		// Standing still.
		assertNull(KnockbackCancel.plan(w, self(new Vec3d(-2.5, 100, 0.5), Vec3d.ZERO, true, Fixtures.COBWEBS), 4.3, true, true));
		// A hit away from the edge (west, it stops on the platform).
		assertNull(KnockbackCancel.plan(w, self(new Vec3d(-1.5, 100.2, 0.5), new Vec3d(-0.4, 0.3, 0), false,
				Fixtures.COBWEBS), 4.3, true, true));
		// Already beyond the edge, below the floor level: too late for a web on the floor.
		assertNull(KnockbackCancel.plan(w, self(new Vec3d(2.5, 98.5, 0.5), new Vec3d(0.4, -0.5, 0), false,
				Fixtures.COBWEBS), 4.3, true, true));
		// No item.
		assertNull(KnockbackCancel.plan(w, self(new Vec3d(-3.5, 100.2, 0.5), new Vec3d(0.9, 0.2, 0), false,
				Fixtures.COBWEBS), 4.3, false, false));
	}

	@Test
	public void waterHalvesHowFarAHitCarries() {
		assertEquals(4.44, KnockbackCancel.carry(0.4, 0.91), 0.01);
		assertEquals(2.0, KnockbackCancel.carry(0.4, 0.8), 1e-9);
	}

	/**
	 * Closed loop: hit east toward the edge with only cobwebs. Vanilla-like physics: gravity 0.08, drag 0.98 / 0.91
	 * (0.546 for the first move of a hit taken on the ground), landing on the platform top, and a web multiplying the
	 * motion by (0.25, 0.05, 0.25) while the box overlaps it. A click places the web only when the crosshair (after
	 * this tick's rotation) is on the planned top face.
	 */
	@Test
	public void agentStopsAHitTowardTheVoidWithACobweb() {
		Fixtures.FakeWorld w = platform();
		AgentConfig c = new AgentConfig();
		DecisionLog log = new DecisionLog(256);
		Agent a = new Agent(c, log);
		a.start(0, 3);
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(4, Fixtures.COBWEBS);
		sb.pos = new Vec3d(-1.5, 100, 0.5);
		sb.yaw = 90;
		sb.pitch = 20;
		sb.onGround = true;
		double vx = 0.9, vy = 0.2, vz = 0;
		boolean firstMove = true;
		Pos web = null;
		for (int t = 1; t <= 80; t++) {
			sb.vel = new Vec3d(vx, vy, vz);
			sb.inWeb = web != null && overlaps(sb.pos, web);
			ControlIntent in = a.tick(Fixtures.snapshot(t, sb.build(), w));
			if (in.rotation() != null) {
				sb.yaw = in.rotation().yaw();
				sb.pitch = in.rotation().pitch();
			}
			if (in.inventoryOp() instanceof InventoryOp.Select sel) sb.selected = sel.hotbar();
			if (Boolean.getBoolean("mineprism.test.kbTrace")) System.out.printf("t=%d pos=%.2f,%.2f v=%.2f,%.2f g=%s yaw=%.0f pitch=%.0f sel=%d %s use=%s%n",
					t, sb.pos.x(), sb.pos.y(), vx, vy, sb.onGround, sb.yaw, sb.pitch, sb.selected, in.label(), in.useOnBlock());
			if (in.useOnBlock() != null && sb.inv.get(sb.selected).id().equals("minecraft:cobweb") && web == null) {
				PlacementEngine.RayHit h = PlacementEngine.viewRay(w, sb.pos.add(0, 1.62, 0), Angles.direction(sb.yaw, sb.pitch),
						4.8, false);
				if (h != null && h.pos().equals(in.useOnBlock()) && h.face() == in.useOnFace()) {
					web = PlacementEngine.offset(in.useOnBlock(), in.useOnFace());
					assertTrue("web goes on the floor", w.isStandable(in.useOnBlock().x(), in.useOnBlock().y(), in.useOnBlock().z()));
					w.set(web.x(), web.y(), web.z(), Fixtures.FakeWorld.WEB);
				}
			}
			// Physics.
			boolean inWeb = web != null && overlaps(sb.pos, web);
			if (inWeb) {
				vx *= 0.25;
				vy *= 0.05;
				vz *= 0.25;
			}
			Vec3d next = sb.pos.add(vx, sb.onGround && vy <= 0 ? 0 : vy, vz);
			boolean overFloor = next.x() + 0.3 > -5 && next.x() - 0.3 < 1 && next.z() + 0.3 > -3 && next.z() - 0.3 < 4;
			if (overFloor && next.y() <= 100 && sb.pos.y() >= 100 - 1e-6) {
				next = new Vec3d(next.x(), 100, next.z());
				sb.onGround = true;
				vy = 0;
			} else if (next.y() > 100 + 1e-6 || !overFloor) {
				sb.onGround = false;
			}
			sb.pos = next;
			if (sb.onGround) {
				double f = 0.546;
				vx *= f;
				vz *= f;
			} else {
				vy = (vy - 0.08) * 0.98;
				double f = firstMove ? 0.546 : 0.91;
				vx *= f;
				vz *= f;
			}
			firstMove = false;
			if (sb.pos.y() < 90) break;
		}
		assertNotNull("a web was placed", web);
		assertTrue("stayed on the platform: " + sb.pos, sb.pos.y() >= 99.9 && sb.pos.x() - 0.3 < 1);
		assertTrue(log.recent(256).stream().anyMatch(e -> e.summary().equals("knockback cancel: cobweb")));
		assertEquals(1, a.utilityCounts()[8]);
	}

	/** With only a water bucket: looks down and empties it on the floor under the feet before the edge. */
	@Test
	public void agentEmptiesAWaterBucketInThePath() {
		Fixtures.FakeWorld w = platform();
		DecisionLog log = new DecisionLog(256);
		Agent a = new Agent(new AgentConfig(), log);
		a.start(0, 3);
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(4, Fixtures.WATER_BUCKET);
		sb.pos = new Vec3d(-1.5, 100, 0.5);
		sb.yaw = 90;
		sb.pitch = 20;
		sb.onGround = true;
		double vx = 0.9, vy = 0.2;
		boolean used = false;
		for (int t = 1; t <= 12 && !used; t++) {
			sb.vel = new Vec3d(vx, vy, 0);
			ControlIntent in = a.tick(Fixtures.snapshot(t, sb.build(), w));
			if (in.rotation() != null) {
				sb.yaw = in.rotation().yaw();
				sb.pitch = in.rotation().pitch();
			}
			if (in.inventoryOp() instanceof InventoryOp.Select sel) sb.selected = sel.hotbar();
			if (in.useOnce() && sb.inv.get(sb.selected).id().equals("minecraft:water_bucket")) {
				PlacementEngine.RayHit h = PlacementEngine.viewRay(w, sb.pos.add(0, 1.62, 0), Angles.direction(sb.yaw, sb.pitch),
						4.8, false);
				assertNotNull(h);
				assertEquals("top face of the floor", 1, h.face());
				assertEquals(99, h.pos().y());
				assertTrue("before the edge: " + h.pos(), h.pos().x() <= 0);
				used = true;
			}
			sb.pos = sb.pos.add(vx, sb.onGround ? vy : vy, 0);
			sb.onGround = false;
			vy = (vy - 0.08) * 0.98;
			vx *= t == 1 ? 0.546 : 0.91;
		}
		assertTrue("the bucket was used", used);
		assertTrue(log.recent(256).stream().anyMatch(e -> e.summary().equals("knockback cancel: water")));
	}

	@Test
	public void switchedOffMeansNoCancel() {
		Fixtures.FakeWorld w = platform();
		AgentConfig c = new AgentConfig();
		c.useKnockbackCancel = false;
		Agent a = new Agent(c, new DecisionLog(64));
		a.start(0, 3);
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(4, Fixtures.COBWEBS);
		sb.pos = new Vec3d(-3.5, 100.2, 0.5);
		sb.vel = new Vec3d(0.9, 0.2, 0);
		sb.onGround = false;
		ControlIntent in = a.tick(Fixtures.snapshot(1, sb.build(), w));
		assertFalse(in.label(), in.label().contains("knockback cancel"));
	}

	private static boolean overlaps(Vec3d feet, Pos c) {
		return c.x() + 1 > feet.x() - 0.3 && c.x() < feet.x() + 0.3 && c.z() + 1 > feet.z() - 0.3 && c.z() < feet.z() + 0.3
				&& c.y() + 1 > feet.y() && c.y() < feet.y() + 1.8;
	}
}
