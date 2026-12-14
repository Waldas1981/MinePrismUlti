package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.agent.Agent;
import io.github.waldas1981.mineprism.core.agent.ControlIntent;
import io.github.waldas1981.mineprism.core.agent.ShieldBreaker;
import io.github.waldas1981.mineprism.core.combat.SplashAim;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.diag.DecisionLog;
import io.github.waldas1981.mineprism.core.diag.LatencyProfiler;
import io.github.waldas1981.mineprism.core.inventory.HotbarLayout;
import io.github.waldas1981.mineprism.core.inventory.InventoryOp;
import io.github.waldas1981.mineprism.core.inventory.InventoryPlanner;
import io.github.waldas1981.mineprism.core.inventory.ItemRole;
import io.github.waldas1981.mineprism.core.math.Box;
import io.github.waldas1981.mineprism.core.math.SeededRandom;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.EntityView;
import io.github.waldas1981.mineprism.core.model.ItemDescriptor;
import io.github.waldas1981.mineprism.core.model.SelfView;
import java.util.List;
import java.util.Optional;
import org.junit.Test;

/** Shield pressure, splash-potion aim, hotbar layout, combo detection and the latency profiler. */
public class TacticsTest {
	static EntityView blocker(boolean blocking) {
		Vec3d pos = new Vec3d(0.5, 64, 2.5);
		return new EntityView(2, "Blocker", EntityView.Kind.PLAYER, pos, Vec3d.ZERO, Box.ofCenterFeet(pos, 0.6, 1.8), 1.62,
				20, 20, 0, 10, true, false, false, blocking, blocking, 0, false, false, ItemDescriptor.EMPTY,
				Fixtures.SHIELD, 180, 0);
	}

	@Test
	public void shieldBreakerVerifiesTheDisableBeforeTheSwordFollowUp() {
		ShieldBreaker sb = new ShieldBreaker(new SeededRandom(3));
		long t = 0;
		sb.observe(t++, blocker(true), true, 0);
		assertEquals(ShieldBreaker.Phase.WAIT, sb.phase());
		sb.observe(t++, blocker(true), true, 0);
		assertTrue(sb.wantAxe());
		sb.onAxeHit(t);
		long hit = t;
		sb.observe(t++, blocker(true), true, 0); // still up on the hit tick
		sb.observe(t++, blocker(false), true, 0); // lowered right after: disabled (observed)
		assertTrue(sb.followUp(t));
		assertEquals(1, sb.disables());
		assertTrue(sb.takeEvent().startsWith("shield disabled (verified"));
		assertFalse("window is an estimate of 100 ticks", sb.followUp(hit + ShieldBreaker.DISABLE_TICKS));
	}

	@Test
	public void shieldBreakerReportsFailureAndIgnoresBaitedShields() {
		ShieldBreaker sb = new ShieldBreaker(new SeededRandom(3));
		long t = 0;
		sb.observe(t++, blocker(true), true, 0);
		sb.observe(t++, blocker(true), true, 0);
		sb.onAxeHit(t);
		for (int i = 0; i < 8; i++) sb.observe(t++, blocker(true), true, 0);
		assertEquals(1, sb.failures());
		assertEquals(ShieldBreaker.Phase.IDLE, sb.phase());

		// Bait: shield goes up and down every tick → never reaches the HIT phase.
		ShieldBreaker bait = new ShieldBreaker(new SeededRandom(5));
		for (int i = 0; i < 40; i++) {
			bait.observe(i, blocker(i % 2 == 0), true, 4);
			assertFalse("baited into the axe swap at tick " + i, bait.wantAxe());
		}
	}

	@Test
	public void splashAimLandsAtOwnFeetWhenStillAndWhileRetreating() {
		SplashAim.Solution still = SplashAim.aimAtSelf(new Vec3d(0.5, 64, 0.5), 1.62, Vec3d.ZERO, true, 30);
		assertNotNull(still);
		assertEquals(90, still.pitch(), 1e-9);
		assertTrue(still.miss() < 0.05);
		// Moving away at sprint speed (~0.28 blocks/tick): the inherited velocity carries the potion along.
		SplashAim.Solution moving = SplashAim.aimAtSelf(new Vec3d(0.5, 64, 0.5), 1.62, new Vec3d(0, 0, 0.28), true, 0);
		assertNotNull(moving);
		assertTrue("predicted miss " + moving.miss(), moving.miss() < 1.0);
		assertEquals(0, moving.yaw(), 1e-6); // thrown in the movement direction (+z = yaw 0)
	}

	@Test
	public void hotbarLayoutParsesAndSortsOnlyWhenAllowed() {
		ItemRole[] layout = HotbarLayout.parse("sword, axe ,water,-,bogus,web,heal,gapple,pearl,food,extra");
		assertEquals(9, layout.length);
		assertEquals(ItemRole.SWORD, layout[0]);
		assertEquals(ItemRole.AXE, layout[1]);
		assertEquals(ItemRole.WATER_BUCKET, layout[2]);
		assertEquals(null, layout[3]);
		assertEquals(null, layout[4]);
		assertEquals(ItemRole.COBWEB, layout[5]);

		Fixtures.SelfBuilder b = new Fixtures.SelfBuilder();
		b.slot(4, Fixtures.sword("diamond", 7)).slot(20, Fixtures.WATER_BUCKET);
		SelfView s = b.build();
		InventoryPlanner.Needs sortOff = new InventoryPlanner.Needs(null, List.of(ItemRole.MELEE), false, null, false, 0.9,
				layout, false);
		assertEquals(Optional.empty(), InventoryPlanner.next(s, sortOff, true));
		InventoryPlanner.Needs sortOn = new InventoryPlanner.Needs(null, List.of(ItemRole.MELEE), false, null, false, 0.9,
				layout, true);
		Optional<InventoryOp> op = InventoryPlanner.next(s, sortOn, true);
		assertEquals(Optional.of(new InventoryOp.Swap(4, 0)), op);
		// Fetching a needed item from the main inventory goes to its reserved slot.
		InventoryPlanner.Needs hold = new InventoryPlanner.Needs(null, List.of(ItemRole.MELEE), false,
				ItemRole.WATER_BUCKET, false, 0.9, layout, false);
		assertEquals(Optional.of(new InventoryOp.Swap(20, 2)), InventoryPlanner.next(s, hold, true));
	}

	@Test
	public void latencyProfilerPercentiles() {
		LatencyProfiler p = new LatencyProfiler(100, 2_000_000);
		for (int i = 1; i <= 100; i++) p.record(i * 100_000L); // 0.1 .. 10 ms
		LatencyProfiler.Stats s = p.stats();
		assertEquals(100, s.samples());
		assertEquals(5.0, s.p50Ms(), 1e-9);
		assertEquals(9.5, s.p95Ms(), 1e-9);
		assertEquals(10.0, s.maxMs(), 1e-9);
		assertEquals(80, s.overBudget());
	}

	@Test
	public void comboIsDetectedAfterThreeUnansweredHits() {
		AgentConfig c = new AgentConfig();
		DecisionLog log = new DecisionLog(256);
		Agent a = new Agent(c, log);
		a.start(0, 9);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6));
		for (int t = 1; t <= 45; t++) {
			sb.hurtTime = (t % 15 == 1) ? 10 : Math.max(0, sb.hurtTime - 1); // hit at t = 1, 16, 31
			sb.attackTicker = 0; // we never get a charged hit off
			EntityView e = Fixtures.player(2, "E", new Vec3d(0.5, 64, 2.0), 20);
			a.tick(Fixtures.snapshot(t, sb.build(), w, e));
		}
		assertTrue(a.comboed());
		assertEquals(1, a.combosDetected());
	}

	@Test
	public void splashHealIsThrownAndItsEffectVerified() {
		AgentConfig c = new AgentConfig();
		DecisionLog log = new DecisionLog(512);
		Agent a = new Agent(c, log);
		a.start(0, 4);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(2, Fixtures.SPLASH_HEAL);
		sb.health = 6;
		boolean thrown = false, verified = false;
		int thrownAt = -1;
		for (int t = 1; t < 120 && !verified; t++) {
			EntityView e = Fixtures.player(2, "E", new Vec3d(0.5, 64, 9), 20);
			ControlIntent i = a.tick(Fixtures.snapshot(t, sb.build(), w, e));
			if (i.rotation() != null) {
				sb.yaw = i.rotation().yaw();
				sb.pitch = i.rotation().pitch();
			}
			if (i.inventoryOp() instanceof InventoryOp.Select s) sb.selected = s.hotbar();
			if (i.useOnce() && sb.inv.get(sb.selected).id().equals("minecraft:splash_potion")) {
				thrown = true;
				thrownAt = t;
				sb.slot(sb.selected, ItemDescriptor.EMPTY);
			}
			if (thrown && t == thrownAt + 6) sb.health = 14; // the potion lands
			for (DecisionLog.Entry en : log.recent(3)) verified |= en.summary().equals("splash heal took effect");
		}
		assertTrue("potion thrown", thrown);
		assertTrue("health gain verified", verified);
	}

	/** Regression: melee spacing used to steer straight at an opponent standing in (our) lava. */
	@Test
	public void meleeNeverStepsIntoLavaNextToTheOpponent() {
		AgentConfig c = new AgentConfig();
		c.useStrafing = true;
		io.github.waldas1981.mineprism.core.agent.Agent a = new io.github.waldas1981.mineprism.core.agent.Agent(c,
				new io.github.waldas1981.mineprism.core.diag.DecisionLog(64));
		a.start(0, 5);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		// Opponent stands at the centre of a 5x5 lava pool (its flow), i.e. inside our melee hover band.
		for (int x = -2; x <= 2; x++) for (int z = 0; z <= 4; z++) if (x != 0 || z != 2) w.set(x, 64, z, Fixtures.FakeWorld.LAVA);
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("diamond", 7));
		Vec3d pos = new Vec3d(0.5, 64, -1.5);
		for (int t = 1; t <= 200; t++) {
			sb.pos = pos;
			sb.attackTicker = t;
			io.github.waldas1981.mineprism.core.agent.ControlIntent in = a.tick(Fixtures.snapshot(t, sb.build(), w,
					Fixtures.player(2, "E", new Vec3d(0.5, 64, 2.5), 20)));
			if (in.rotation() != null) {
				sb.yaw = in.rotation().yaw();
				sb.pitch = in.rotation().pitch();
			}
			Vec3d d = io.github.waldas1981.mineprism.core.agent.Movement.keysToDirection(sb.yaw, in.forward(), in.back(),
					in.left(), in.right());
			pos = pos.add(d.scale(0.2));
			int cx = (int) Math.floor(pos.x()), cz = (int) Math.floor(pos.z());
			assertTrue("walked into lava at tick " + t + " (" + in.label() + ") pos " + pos,
					!w.traitsAt(cx, 64, cz).lava());
		}
	}

	private static boolean clutches(String dimension) {
		io.github.waldas1981.mineprism.core.agent.Agent a = new io.github.waldas1981.mineprism.core.agent.Agent(
				new AgentConfig(), new io.github.waldas1981.mineprism.core.diag.DecisionLog(64));
		a.start(0, 9);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.WATER_BUCKET);
		sb.dimension = dimension;
		sb.onGround = false;
		double y = 80;
		for (int t = 1; t <= 60; t++) {
			sb.pos = new Vec3d(0.5, y, 0.5);
			sb.fallDistance = 80 - y;
			sb.vel = new Vec3d(0, -0.8, 0);
			io.github.waldas1981.mineprism.core.agent.ControlIntent in = a.tick(Fixtures.snapshot(t, sb.build(), w));
			if (in.rotation() != null) {
				sb.yaw = in.rotation().yaw();
				sb.pitch = in.rotation().pitch();
			}
			if (in.useOnce()) return true;
			y = Math.max(64, y - 0.6);
			if (y == 64) break;
		}
		return false;
	}

	@Test
	public void waterClutchInTheOverworldButNotWhereWaterEvaporates() {
		assertTrue("clutch expected in the Overworld", clutches("minecraft:overworld"));
		assertTrue("no clutch in the Nether: the water would evaporate and empty the bucket",
				!clutches("minecraft:the_nether"));
	}
}
