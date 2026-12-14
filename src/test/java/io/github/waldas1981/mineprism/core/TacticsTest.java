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

	/** Falls from y=80 with a mace in hand and a water bucket; returns {clutched, attacked} and fills the log. */
	private static boolean[] maceFall(Vec3d enemyPos, DecisionLog log) {
		AgentConfig c = new AgentConfig();
		c.targetMode = AgentConfig.TargetMode.NEAREST_PLAYER;
		Agent a = new Agent(c, log);
		a.start(0, 13);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		ItemDescriptor mace = ItemDescriptor.builder("minecraft:mace").count(1, 1).durability(0, 500).weapon(6, 0.6)
				.enchants(java.util.Map.of("minecraft:density", 3)).build();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, mace).slot(1, Fixtures.WATER_BUCKET);
		sb.onGround = false;
		sb.attackTicker = 100;
		boolean clutched = false, attacked = false;
		double y = 80, vy = 0;
		for (int t = 1; t <= 80 && y > 64; t++) {
			sb.pos = new Vec3d(0.5, y, 0.5);
			sb.fallDistance = 80 - y;
			sb.vel = new Vec3d(0, vy, 0);
			EntityView enemy = Fixtures.player(2, "Enemy", enemyPos, 20);
			ControlIntent in = a.tick(Fixtures.snapshot(t, sb.build(), w, enemy));
			if (in.rotation() != null) {
				sb.yaw = in.rotation().yaw();
				sb.pitch = in.rotation().pitch();
			}
			if (in.inventoryOp() instanceof InventoryOp.Select sel) sb.selected = sel.hotbar();
			ItemDescriptor held = sb.inv.get(sb.selected);
			if (in.useOnce() && held.id().equals("minecraft:water_bucket")) clutched = true;
			if (in.attackEntity() == 2 && held.id().equals("minecraft:mace")) attacked = true;
			y = Math.max(64, y + vy);
			vy = (vy - 0.08) * 0.98;
		}
		return new boolean[] {clutched, attacked};
	}

	@Test
	public void maceSmashReplacesTheClutchOnlyWhenTheTargetIsReachable() {
		DecisionLog log = new DecisionLog(256);
		boolean[] r = maceFall(new Vec3d(0.5, 64, 1.6), log);
		assertTrue("the smash should be attempted", r[1]);
		assertFalse("no water clutch when the smash connects (it cancels the fall damage)", r[0]);
		assertTrue(log.recent(256).stream().anyMatch(e -> e.summary().equals("mace: go for the smash, no clutch")));

		log = new DecisionLog(256);
		r = maceFall(new Vec3d(12.5, 64, 12.5), log);
		assertTrue("an unreachable target means a miss: clutch", r[0]);
		assertTrue(log.recent(256).stream().anyMatch(e -> e.summary().equals("mace: smash will miss, clutch")
				&& e.facts().contains("out of reach")));
	}

	@Test
	public void maceSafetyFallModel() {
		// From rest, vanilla gravity/drag: 16 blocks takes 21 ticks (y sum of (v-0.08)*0.98 steps).
		int n = io.github.waldas1981.mineprism.core.combat.MaceSafety.ticksToLand(80, 0, 64, 200);
		assertTrue("ticks " + n, n >= 20 && n <= 23);
		assertEquals(0, io.github.waldas1981.mineprism.core.combat.MaceSafety.fallDamage(3), 1e-9);
		assertEquals(13, io.github.waldas1981.mineprism.core.combat.MaceSafety.fallDamage(16), 1e-9);
		Box target = Box.ofCenterFeet(new Vec3d(0.5, 64, 1.6), 0.6, 1.8);
		var ok = io.github.waldas1981.mineprism.core.combat.MaceSafety.assess(new Vec3d(0.5, 72, 0.5), new Vec3d(0, -1, 0),
				1.62, 8, 64, target, 3.0, 0);
		assertTrue(ok.describe(), ok.smashLikely());
		assertEquals(16, ok.landingFall(), 1e-9);
		var far = io.github.waldas1981.mineprism.core.combat.MaceSafety.assess(new Vec3d(0.5, 72, 0.5), new Vec3d(0, -1, 0),
				1.62, 8, 64, Box.ofCenterFeet(new Vec3d(10.5, 64, 10.5), 0.6, 1.8), 3.0, 0);
		assertFalse(far.describe(), far.smashLikely());
		assertTrue(far.missDistance() > 5);
	}

	@Test
	public void actionMetricsMeasureFailureRateAndReactionLatency() {
		io.github.waldas1981.mineprism.core.diag.ActionMetrics m = new io.github.waldas1981.mineprism.core.diag.ActionMetrics();
		assertTrue(Double.isNaN(m.failedActionRate()));
		for (int i = 0; i < 4; i++) m.action();
		m.failure();
		assertEquals(0.25, m.failedActionRate(), 1e-9);
		m.trigger("web", 100);
		m.trigger("web", 103); // already open: the first tick counts
		assertEquals(5, m.respond("web", 105));
		assertEquals(-1, m.respond("web", 106)); // nothing open
		m.trigger("web", 200);
		m.lapse("web");
		assertEquals(1, m.samples("web"));
		assertTrue(m.summary(), m.summary().contains("react web: median 5 t, max 5 t (n=1), 1 unanswered"));

		// End to end: an agent stuck in a web with shears reacts within its humanlike delay, and it is measured.
		AgentConfig c = new AgentConfig();
		c.targetMode = AgentConfig.TargetMode.NEAREST_PLAYER;
		Agent a = new Agent(c, new DecisionLog(256));
		a.start(0, 5);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		w.set(0, 64, 0, Fixtures.FakeWorld.WEB);
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, ItemDescriptor.builder("minecraft:shears").count(1, 1).build());
		sb.inWeb = true;
		for (int t = 1; t <= 40 && a.metrics().samples("web") == 0; t++) {
			ControlIntent in = a.tick(Fixtures.snapshot(t, sb.build(), w));
			if (in.rotation() != null) {
				sb.yaw = in.rotation().yaw();
				sb.pitch = in.rotation().pitch();
			}
		}
		assertEquals(1, a.metrics().samples("web"));
		double med = a.metrics().medianTicks("web");
		// Humanlike: never before the configured minimum reaction time, and not much later than the maximum plus aim travel.
		assertTrue("reaction " + med + " ticks", med >= c.reactionTicksMin && med <= c.reactionTicksMax + 15);
		assertTrue(a.metrics().actions() >= 1);
	}
}
