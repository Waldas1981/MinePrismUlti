package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.agent.Agent;
import io.github.waldas1981.mineprism.core.agent.CobwebEscape;
import io.github.waldas1981.mineprism.core.agent.ControlIntent;
import io.github.waldas1981.mineprism.core.agent.PlacementTactics;
import io.github.waldas1981.mineprism.core.blocks.BlockTraits;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.diag.DecisionLog;
import io.github.waldas1981.mineprism.core.inventory.InventoryOp;
import io.github.waldas1981.mineprism.core.math.Angles;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.EntityView;
import io.github.waldas1981.mineprism.core.model.ItemDescriptor;
import io.github.waldas1981.mineprism.core.model.Snapshot;
import io.github.waldas1981.mineprism.core.model.TargetTracker;
import io.github.waldas1981.mineprism.core.nav.Pos;
import io.github.waldas1981.mineprism.core.place.PlacedSources;
import io.github.waldas1981.mineprism.core.place.PlacementEngine;
import java.util.List;
import org.junit.Test;

/** Placement engine, placed-source verification and the fluid/cobweb tactics (fixed seeds, no Minecraft). */
public class PlacementTest {
	private static final Vec3d EYE = new Vec3d(0.5, 65.62, 0.5);

	@Test
	public void raycastHitsFloorTopFaceAndSkipsFluids() {
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		PlacementEngine.RayHit h = PlacementEngine.viewRay(w, EYE, new Vec3d(0, -1, 0), 4.5, false);
		assertNotNull(h);
		assertEquals(new Pos(0, 63, 0), h.pos());
		assertEquals(PlacementEngine.UP, h.face());
		// A water source in between is transparent for Fluid.NONE rays but stops a SOURCE_ONLY ray.
		w.source(0, 64, 0, Fixtures.FakeWorld.WATER);
		assertEquals(new Pos(0, 63, 0), PlacementEngine.viewRay(w, EYE, new Vec3d(0, -1, 0), 4.5, false).pos());
		assertEquals(new Pos(0, 64, 0), PlacementEngine.viewRay(w, EYE, new Vec3d(0, -1, 0), 4.5, true).pos());
	}

	@Test
	public void plansTopFacePlacementWithinReachAndRejectsHiddenFaces() {
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Pos target = new Pos(2, 64, 0);
		PlacementEngine.Placement p = PlacementEngine.plan(w, EYE, new Vec3d(0, 0, 1), 4.5, List.of(target),
				q -> PlacementEngine.blockPlaceable(w, q));
		assertNotNull(p);
		assertEquals(new Pos(2, 63, 0), p.support());
		assertEquals(PlacementEngine.UP, p.face());
		assertEquals(target, PlacementEngine.offset(p.support(), p.face()));
		assertTrue(p.distance() <= 4.5);
		// The hit point really is on that face as seen from the eye.
		PlacementEngine.RayHit h = PlacementEngine.raycast(w, EYE, p.hit().add(0, -0.05, 0), false);
		assertEquals(p.support(), h.pos());
		// A wall between eye and target hides every usable face.
		w.set(1, 64, 0, Fixtures.FakeWorld.STONE).set(1, 65, 0, Fixtures.FakeWorld.STONE).set(1, 66, 0,
				Fixtures.FakeWorld.STONE);
		assertEquals(null, PlacementEngine.plan(w, EYE, null, 4.5, List.of(target), q -> PlacementEngine.blockPlaceable(w, q)));
		// Out of reach.
		Fixtures.FakeWorld open = new Fixtures.FakeWorld();
		assertEquals(null, PlacementEngine.plan(open, EYE, null, 4.5, List.of(new Pos(6, 64, 0)),
				q -> PlacementEngine.blockPlaceable(open, q)));
	}

	@Test
	public void fluidTargetsRespectSourcesAndReplaceability() {
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		w.source(3, 64, 0, Fixtures.FakeWorld.WATER);
		w.set(4, 64, 0, Fixtures.FakeWorld.WATER); // flowing
		assertFalse(PlacementEngine.fluidPlaceable(w, new Pos(3, 64, 0), true));
		assertTrue(PlacementEngine.fluidPlaceable(w, new Pos(4, 64, 0), true));
		assertFalse(PlacementEngine.fluidPlaceable(w, new Pos(4, 64, 0), false)); // lava into water: no
		assertFalse(PlacementEngine.fluidPlaceable(w, new Pos(0, 63, 0), true)); // solid
		assertTrue(PlacementEngine.fluidPlaceable(w, new Pos(0, 65, 0), true)); // air
	}

	@Test
	public void placedSourcesVerifyPlacementFailureAndRecovery() {
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		PlacedSources ps = new PlacedSources();
		Pos p = new Pos(1, 64, 0);
		ps.expect(PlacedSources.Kind.WATER, p, "test", 0, 100, 1);
		// Nothing happened in the world: fails after the confirmation window.
		for (int t = 1; t <= PlacedSources.CONFIRM_TICKS + 1; t++) ps.update(w, t, new int[] {1, 0, 0});
		assertEquals(PlacedSources.Status.FAILED, ps.entries().get(0).status());
		assertEquals(1, ps.failedCount());

		PlacedSources ok = new PlacedSources();
		PlacedSources.Entry e = ok.expect(PlacedSources.Kind.WATER, p, "test", 0, 100, 1);
		w.source(1, 64, 0, Fixtures.FakeWorld.WATER);
		// Block present but the bucket still full: not yet confirmed (could be someone else's water).
		ok.update(w, 1, new int[] {1, 0, 0});
		assertEquals(PlacedSources.Status.PENDING, e.status());
		ok.update(w, 2, new int[] {0, 0, 0});
		assertEquals(PlacedSources.Status.CONFIRMED, e.status());
		assertEquals(e, ok.recoverable(w, PlacedSources.Kind.WATER, EYE, 4.5));
		ok.recovering(e, 3, 0);
		w.clear(1, 64, 0);
		ok.update(w, 4, new int[] {1, 0, 0});
		assertEquals(PlacedSources.Status.RECOVERED, e.status());
		assertEquals(1, ok.recoveredCount());

		// Flowing water cannot be picked up: not recoverable.
		PlacedSources fl = new PlacedSources();
		PlacedSources.Entry f = fl.expect(PlacedSources.Kind.WATER, new Pos(2, 64, 0), "test", 0, 100, 1);
		w.set(2, 64, 0, Fixtures.FakeWorld.WATER);
		fl.update(w, 1, new int[] {0, 0, 0});
		assertEquals(PlacedSources.Status.CONFIRMED, f.status());
		assertEquals(null, fl.recoverable(w, PlacedSources.Kind.WATER, EYE, 4.5));
	}

	@Test
	public void pickupAimNeedsAnUnobstructedSource() {
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		w.source(2, 64, 0, Fixtures.FakeWorld.WATER);
		assertNotNull(PlacementEngine.pickupAim(w, EYE, 4.5, new Pos(2, 64, 0)));
		w.set(1, 64, 0, Fixtures.FakeWorld.STONE).set(1, 65, 0, Fixtures.FakeWorld.STONE).set(1, 66, 0,
				Fixtures.FakeWorld.STONE);
		assertEquals(null, PlacementEngine.pickupAim(w, EYE, 4.5, new Pos(2, 64, 0)));
	}

	private static PlacementTactics tactics(AgentConfig c) {
		return new PlacementTactics(c, new PlacedSources());
	}

	@Test
	public void webEscapePutsWaterAboveTheWebAndNeverInTheNether() {
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		w.set(0, 64, 0, Fixtures.FakeWorld.WEB);
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.WATER_BUCKET);
		sb.inWeb = true;
		sb.pitch = 80;
		PlacementTactics.Plan p = tactics(new AgentConfig()).webEscape(Fixtures.snapshot(1, sb.build(), w), 1);
		assertNotNull(p);
		assertEquals(new Pos(0, 65, 0), p.target()); // above the web: flows down into it
		assertEquals(new Pos(0, 64, 0), p.useOnBlock()); // clicking the web's top face (it has an outline)
		assertEquals(PlacementEngine.UP, p.face());
		assertEquals(PlacedSources.Kind.WATER, p.kind());

		sb.dimension = "minecraft:the_nether";
		assertEquals("water evaporates in the Nether", null,
				tactics(new AgentConfig()).webEscape(Fixtures.snapshot(1, sb.build(), w), 1));
		sb.dimension = "minecraft:overworld";
		AgentConfig off = new AgentConfig();
		off.allowWater = false;
		assertEquals(null, tactics(off).webEscape(Fixtures.snapshot(1, sb.build(), w), 1));
	}

	@Test
	public void lavaOffenceKeepsDistanceAndAvoidsOwnPath() {
		AgentConfig c = new AgentConfig();
		c.allowLava = true;
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.LAVA_BUCKET);
		sb.pitch = 30;
		EntityView near = Fixtures.player(2, "E", new Vec3d(0.5, 64, 2.5), 20);
		assertEquals("too close to place lava safely", null,
				tactics(c).lavaOffence(Fixtures.snapshot(1, sb.build(), w, near), near, null, List.of(), 1));
		// 3 blocks straight ahead: Overworld lava flows 3 blocks (drop-off 2), it could reach our feet.
		EntityView three = Fixtures.player(2, "E", new Vec3d(0.5, 64, 3.6), 20);
		assertEquals("flow could reach our cell", null,
				tactics(c).lavaOffence(Fixtures.snapshot(1, sb.build(), w, three), three, null, List.of(), 1));
		EntityView far = Fixtures.player(2, "E", new Vec3d(0.5, 64, 4.6), 20);
		PlacementTactics.Plan p = tactics(c).lavaOffence(Fixtures.snapshot(1, sb.build(), w, far), far, null, List.of(), 1);
		assertNotNull(p);
		assertEquals(new Pos(0, 64, 4), p.target());
		assertTrue(Math.abs(p.target().x()) + Math.abs(p.target().z()) > 3);
		// Our own route passes the cell: no lava there.
		assertEquals(null, tactics(c).lavaOffence(Fixtures.snapshot(1, sb.build(), w, far), far, null,
				List.of(new Pos(0, 64, 3), new Pos(0, 64, 4)), 1));
		// Nether: lava flows 7 blocks, so a source 5 blocks away (Manhattan) is refused there but fine here.
		Fixtures.SelfBuilder nether = new Fixtures.SelfBuilder().slot(0, Fixtures.LAVA_BUCKET);
		nether.pitch = 30;
		nether.dimension = "minecraft:the_nether";
		EntityView diag = Fixtures.player(2, "E", new Vec3d(2.5, 64, 3.5), 20);
		assertEquals(null, tactics(c).lavaOffence(Fixtures.snapshot(1, nether.build(), w, diag), diag, null, List.of(), 1));
		assertNotNull("same geometry is fine in the Overworld",
				tactics(c).lavaOffence(Fixtures.snapshot(1, sb.build(), w, diag), diag, null, List.of(), 1));
		// Permission off by default.
		assertEquals(null, tactics(new AgentConfig()).lavaOffence(Fixtures.snapshot(1, sb.build(), w, far), far, null,
				List.of(), 1));
	}

	@Test
	public void webOffenceTargetsPredictedFeetNotOwnCells() {
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.COBWEBS);
		sb.pitch = 30;
		TargetTracker tr = new TargetTracker(2);
		EntityView e0 = Fixtures.player(2, "E", new Vec3d(0.5, 64, 2.5), 20);
		tr.observe(0, e0, sb.pos);
		EntityView e1 = Fixtures.player(2, "E", new Vec3d(0.5, 64, 2.6), new Vec3d(0, 0, 0.1), 20, 0);
		tr.observe(1, e1, sb.pos);
		PlacementTactics.Plan p = tactics(new AgentConfig()).webOffence(Fixtures.snapshot(1, sb.build(), w, e1), e1, tr,
				List.of(), 1, false);
		assertNotNull(p);
		assertEquals(PlacedSources.Kind.COBWEB, p.kind());
		assertTrue("never in our own cells", Math.abs(p.target().z()) >= 1);
		// Opponent already in a web: no chaining.
		w.set(0, 64, 2, Fixtures.FakeWorld.WEB);
		assertEquals(null, tactics(new AgentConfig()).webOffence(Fixtures.snapshot(1, sb.build(), w, e0), e0, null,
				List.of(), 1, false));
	}

	/**
	 * Closed loop: the agent is stuck in a cobweb with a target nearby. A tiny simulator applies its intents the
	 * way vanilla would (rotation, hotbar selection, bucket use on the clicked face, water flowing down destroys
	 * the web, empty bucket picks up a source). Checks the whole chain: place → verified → web removed → water
	 * picked up again → verified.
	 */
	@Test
	public void closedLoopWebEscapeWithWaterAndRecovery() {
		AgentConfig c = new AgentConfig();
		c.targetMode = AgentConfig.TargetMode.NEAREST_PLAYER;
		c.allowInventoryMoves = true;
		DecisionLog log = new DecisionLog(512);
		Agent a = new Agent(c, log);
		a.start(0, 42);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		w.set(0, 64, 0, Fixtures.FakeWorld.WEB);
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6))
				.slot(3, Fixtures.WATER_BUCKET);
		boolean placed = false, removed = false, recovered = false;
		for (int t = 1; t < 200 && !recovered; t++) {
			sb.inWeb = "minecraft:cobweb".equals(w.traitsAt(0, 64, 0).id()) || "minecraft:cobweb".equals(w.traitsAt(0, 65, 0).id());
			EntityView enemy = Fixtures.player(2, "Enemy", new Vec3d(0.5, 64, 7.5), 20);
			Snapshot snap = Fixtures.snapshot(t, sb.build(), w, enemy);
			ControlIntent i = a.tick(snap);
			if (i.rotation() != null) {
				sb.yaw = i.rotation().yaw();
				sb.pitch = i.rotation().pitch();
			}
			if (i.inventoryOp() instanceof InventoryOp.Select s) sb.selected = s.hotbar();
			ItemDescriptor held = sb.inv.get(sb.selected);
			Vec3d dir = Angles.direction(sb.yaw, sb.pitch);
			if (i.useOnBlock() != null && held.id().equals("minecraft:water_bucket")) {
				PlacementEngine.RayHit h = PlacementEngine.viewRay(w, sb.build().eye(), dir, 4.5, false);
				assertEquals("used only with the crosshair on the planned block", i.useOnBlock(), h.pos());
				Pos target = PlacementEngine.offset(h.pos(), h.face());
				w.source(target.x(), target.y(), target.z(), Fixtures.FakeWorld.WATER);
				// Water flows down: the web below is destroyed and becomes flowing water.
				if ("minecraft:cobweb".equals(w.traitsAt(target.x(), target.y() - 1, target.z()).id())) {
					w.set(target.x(), target.y() - 1, target.z(), Fixtures.FakeWorld.WATER);
				}
				sb.slot(sb.selected, Fixtures.BUCKET);
				placed = true;
			}
			if (i.useOnFluid() != null && held.id().equals("minecraft:bucket")) {
				PlacementEngine.RayHit h = PlacementEngine.viewRay(w, sb.build().eye(), dir, 4.5, true);
				assertEquals(i.useOnFluid(), h.pos());
				w.clear(h.pos().x(), h.pos().y(), h.pos().z());
				w.clear(h.pos().x(), h.pos().y() - 1, h.pos().z()); // flowing water drains
				sb.slot(sb.selected, Fixtures.WATER_BUCKET);
			}
			for (DecisionLog.Entry e : log.recent(5)) {
				if (e.tick() == t && e.summary().contains("removed by water (verified")) removed = true;
				if (e.tick() == t && e.summary().contains("water recovered")) recovered = true;
			}
		}
		assertTrue("water placed", placed);
		assertTrue("web removal verified", removed);
		assertTrue("water recovered and verified", recovered);
		assertEquals(1, a.sources().confirmedCount());
		assertEquals(1, a.sources().recoveredCount());
		assertEquals(0, a.sources().failedCount());
	}

	@Test
	public void lavaIsTakenBackAfterItsTimeToLive() {
		AgentConfig c = new AgentConfig();
		c.allowLava = true;
		c.lavaRetrieveTicks = 20;
		PlacedSources ps = new PlacedSources();
		PlacementTactics pt = new PlacementTactics(c, ps);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Pos cell = new Pos(0, 64, 3);
		ps.expect(PlacedSources.Kind.LAVA, cell, "lava at opponent's feet", 0, 20, 1);
		BlockTraits lava = Fixtures.FakeWorld.LAVA;
		w.source(0, 64, 3, lava);
		ps.update(w, 1, new int[] {0, 0, 0});
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.BUCKET);
		EntityView inLava = Fixtures.player(2, "E", new Vec3d(0.5, 64, 3.5), 20);
		assertEquals("opponent still standing in it", null, pt.retrieve(Fixtures.snapshot(5, sb.build(), w, inLava), inLava, 5));
		PlacementTactics.Plan p = pt.retrieve(Fixtures.snapshot(25, sb.build(), w, inLava), inLava, 25);
		assertNotNull("time to live reached", p);
		assertEquals(cell, p.useOnFluid());
		assertEquals(PlacedSources.Kind.LAVA, p.kind());
	}

	/**
	 * Vanilla 26.3: cobwebs are solid for fluids (Blocks.COBWEB forceSolidOn), so water cannot clear them. The
	 * agent must not waste the bucket; it cuts the web with shears (preferred) or a sword instead.
	 */
	/** Runs the agent until it attacks a block (or 60 ticks pass), applying rotations and hotbar selections. */
	private static Pos runUntilCut(Agent a, Fixtures.SelfBuilder sb, Fixtures.FakeWorld w, EntityView enemy) {
		for (int t = 1; t < 60; t++) {
			ControlIntent i = enemy == null ? a.tick(Fixtures.snapshot(t, sb.build(), w))
					: a.tick(Fixtures.snapshot(t, sb.build(), w, enemy));
			assertTrue("no water use expected", i.useOnBlock() == null);
			if (i.rotation() != null) {
				sb.yaw = i.rotation().yaw();
				sb.pitch = i.rotation().pitch();
			}
			if (i.inventoryOp() instanceof InventoryOp.Select s) sb.selected = s.hotbar();
			if (i.attackBlock() != null) return i.attackBlock();
		}
		return null;
	}

	private static boolean logged(DecisionLog log, String text) {
		for (DecisionLog.Entry e : log.recent(512)) if ((e.summary() + " " + e.facts()).contains(text)) return true;
		return false;
	}

	@Test
	public void withoutWaterTheWebIsCutWithShearsAndTheReasonIsLogged() {
		AgentConfig c = new AgentConfig();
		c.targetMode = AgentConfig.TargetMode.NEAREST_PLAYER;
		DecisionLog log = new DecisionLog(512);
		Agent a = new Agent(c, log);
		a.start(0, 7);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		w.set(0, 64, 0, Fixtures.FakeWorld.WEB);
		// Surrounded by stone at head height so stepping out is impossible: tools are the only way.
		for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) w.set(d[0], 64, d[1], Fixtures.FakeWorld.STONE);
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6))
				.slot(5, ItemDescriptor.builder("minecraft:shears").count(1, 1).build());
		sb.inWeb = true;
		PlacementTactics pt = tactics(c);
		assertEquals(null, pt.webEscape(Fixtures.snapshot(1, sb.build(), w), 1));
		assertEquals("no water bucket", pt.webWaterReason());
		assertEquals(new Pos(0, 64, 0), runUntilCut(a, sb, w, Fixtures.player(2, "E", new Vec3d(0.5, 64, 9.5), 20)));
		assertEquals("shears preferred over the sword", 5, sb.selected);
		assertTrue(logged(log, "cobweb escape: shears"));
		assertTrue("the decision says why water was not used", logged(log, "water: no water bucket"));
		assertTrue("and why the sword lost", logged(log, "sword ~9t (costs 2 durability per web)"));
	}

	@Test
	public void emptyBucketNetherLavaAndModdedServersAreExplainedNotAttempted() {
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		w.set(0, 64, 0, Fixtures.FakeWorld.WEB);
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(3, Fixtures.BUCKET);
		sb.inWeb = true;
		sb.pitch = 80;
		PlacementTactics pt = tactics(new AgentConfig());
		assertEquals(null, pt.webEscape(Fixtures.snapshot(1, sb.build(), w), 1));
		assertEquals("bucket is empty", pt.webWaterReason());

		sb.slot(3, Fixtures.WATER_BUCKET);
		sb.dimension = "minecraft:the_nether";
		assertEquals(null, pt.webEscape(Fixtures.snapshot(1, sb.build(), w), 1));
		assertTrue(pt.webWaterReason(), pt.webWaterReason().startsWith("water evaporates here"));
		sb.dimension = "minecraft:overworld";

		w.websWashedAway = false; // a server/data pack that removed cobweb from washed_away_by_fluids
		assertEquals(null, pt.webEscape(Fixtures.snapshot(1, sb.build(), w), 1));
		assertEquals("these webs are not washed away by water here", pt.webWaterReason());
		w.websWashedAway = true;

		// Lava beside every candidate cell: water + lava makes stone around the player, so no water.
		w.source(0, 66, 0, Fixtures.FakeWorld.LAVA);
		for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) w.source(d[0] * 2, 64, d[1] * 2, Fixtures.FakeWorld.LAVA);
		assertEquals(null, pt.webEscape(Fixtures.snapshot(1, sb.build(), w), 1));
		assertEquals("lava next to every water cell", pt.webWaterReason());
	}

	@Test
	public void cobwebEscapeRankingIsWaterFirstAndPearlOnlyUnderThreat() {
		// Water available: wins against grounded shears (8 vs 9 ticks) and against a sword.
		CobwebEscape.Choice c = CobwebEscape.choose(new CobwebEscape.Inputs(1, true, true, true, true, 1.0, true, null,
				Double.NaN, true, true, true));
		assertEquals(CobwebEscape.Option.WATER_FLOW, c.option());
		assertEquals(CobwebEscape.Option.SHEARS, c.ranked().get(1).option());
		// No water, airborne (mining 5x slower), a free side 0.8 blocks away: walking out is faster than cutting.
		c = CobwebEscape.choose(new CobwebEscape.Inputs(1, false, true, false, true, 1.0, false, "no water bucket", 0.8,
				true, true, false));
		assertEquals(CobwebEscape.Option.STEP_OUT, c.option());
		assertTrue(c.explain(), c.explain().contains("pearl: kept for emergencies"));
		// Grounded, sword only: the sword beats a 32-tick walk.
		c = CobwebEscape.choose(new CobwebEscape.Inputs(1, true, true, false, true, 1.0, false, "x", 0.8, false, false,
				false));
		assertEquals(CobwebEscape.Option.SWORD, c.option());
		// Nearly broken sword is not used; block breaking off; boxed in; threat close: the pearl.
		c = CobwebEscape.choose(new CobwebEscape.Inputs(2, false, false, true, true, 0.01, false, "x", Double.NaN, true,
				true, true));
		assertEquals(CobwebEscape.Option.PEARL, c.option());
		assertTrue(c.explain().contains("cutting: block breaking disabled"));
		// Nothing at all.
		c = CobwebEscape.choose(new CobwebEscape.Inputs(1, true, false, false, false, 1, false, "x", Double.NaN, false,
				false, true));
		assertEquals(CobwebEscape.Option.NONE, c.option());
	}

	@Test
	public void stepOutFindsTheNearestFreeSideAndAvoidsEdgesAndWebs() {
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		w.set(0, 64, 0, Fixtures.FakeWorld.WEB);
		w.set(0, 65, 0, Fixtures.FakeWorld.WEB);
		w.set(-1, 64, 0, Fixtures.FakeWorld.WEB); // west webbed
		w.set(0, 64, 1, Fixtures.FakeWorld.STONE); // south blocked
		w.set(1, 63, 0, BlockTraits.AIR); // east is a hole: no stepping off an edge
		w.set(1, 62, 0, BlockTraits.AIR);
		w.set(1, 61, 0, BlockTraits.AIR);
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder();
		sb.pos = new Vec3d(0.4, 64, 0.5);
		CobwebEscape.StepOut o = CobwebEscape.stepOut(w, sb.build().box());
		assertNotNull(o);
		assertEquals(0, o.direction().x(), 1e-9);
		assertEquals(-1, o.direction().z(), 1e-9); // north is the only free side
		assertEquals(0.8, o.distance(), 0.01);
		w.set(0, 64, -1, Fixtures.FakeWorld.STONE);
		assertEquals(null, CobwebEscape.stepOut(w, sb.build().box()));
	}

	/** Regression (real client, scenario 11): a click at the very edge of a face missed into the neighbour block. */
	@Test
	public void clicksOnlyWellInsideThePlannedFace() {
		Pos floor = new Pos(0, 99, 4);
		assertTrue(PlacementEngine.insideFace(floor, PlacementEngine.UP, new Vec3d(0.5, 100, 4.5), PlacementEngine.FACE_MARGIN));
		assertFalse("edge hit (z=4.93) is refused", PlacementEngine.insideFace(floor, PlacementEngine.UP,
				new Vec3d(0.5, 100, 4.93), PlacementEngine.FACE_MARGIN));
		assertFalse(PlacementEngine.insideFace(floor, PlacementEngine.UP, new Vec3d(0.05, 100, 4.5), PlacementEngine.FACE_MARGIN));
		Pos wall = new Pos(2, 64, 0);
		assertTrue(PlacementEngine.insideFace(wall, PlacementEngine.WEST, new Vec3d(2, 64.5, 0.5), PlacementEngine.FACE_MARGIN));
		assertFalse(PlacementEngine.insideFace(wall, PlacementEngine.WEST, new Vec3d(2, 64.97, 0.5), PlacementEngine.FACE_MARGIN));
	}

	@Test
	public void fluidWatchFlagsOnlyFreshForeignSources() {
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		// A natural lake (already there on the first scan) and our own placement must never count as hostile.
		for (int x = -4; x <= -3; x++) for (int z = -1; z <= 1; z++) w.source(x, 64, z, Fixtures.FakeWorld.WATER);
		w.source(-1, 64, 0, Fixtures.FakeWorld.WATER); // with the lake, (-2,64,0) gets two source neighbours
		PlacedSources src = new PlacedSources();
		io.github.waldas1981.mineprism.core.place.FluidWatch fw = new io.github.waldas1981.mineprism.core.place.FluidWatch();
		assertTrue(fw.scan(w, new Pos(0, 64, 0), 0, src).isEmpty());
		w.source(2, 64, 0, Fixtures.FakeWorld.WATER);
		assertTrue("rate-limited", fw.scan(w, new Pos(0, 64, 0), 2, src).isEmpty());
		List<String> ev = fw.scan(w, new Pos(0, 64, 0), 5, src);
		assertEquals(ev.toString(), 1, ev.size());
		assertTrue(ev.get(0).startsWith("hostile water appeared at 2,64,0"));
		// Own placement: registered first, so not hostile.
		src.expect(PlacedSources.Kind.LAVA, new Pos(0, 64, 3), "offence", 9, 400, 1);
		w.source(0, 64, 3, Fixtures.FakeWorld.LAVA);
		// Infinite-water refill next to two sources: not a placement.
		w.source(-2, 64, 0, Fixtures.FakeWorld.WATER);
		assertTrue(fw.scan(w, new Pos(0, 64, 0), 10, src).isEmpty());
		assertEquals(1, fw.hostileSeen());
		assertNotNull(src.hostileSource(w, PlacedSources.Kind.WATER, EYE, 4.5));
		assertEquals("own entries are not offered as hostile", null, src.hostileSource(w, PlacedSources.Kind.LAVA, EYE, 4.5));
		assertEquals("hostile entries are not offered as own", null, src.recoverable(w, PlacedSources.Kind.WATER, EYE, 4.5));
		assertEquals("hostile entries do not count toward the own-lava limit", 1, src.active(PlacedSources.Kind.LAVA));
	}

	@Test
	public void stolenWaterWashesTheWebStuckWithOnlyAnEmptyBucket() {
		AgentConfig c = new AgentConfig();
		c.targetMode = AgentConfig.TargetMode.NEAREST_PLAYER;
		DecisionLog log = new DecisionLog(512);
		Agent a = new Agent(c, log);
		a.start(0, 21);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		w.set(0, 64, 0, Fixtures.FakeWorld.WEB);
		for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}}) w.set(d[0], 64, d[1], Fixtures.FakeWorld.STONE); // no walking out
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(3, Fixtures.BUCKET);
		boolean drained = false, washed = false;
		for (int t = 1; t < 300 && !washed; t++) {
			if (t == 6) w.source(0, 64, -2, Fixtures.FakeWorld.WATER); // the opponent's water appears 2 blocks north
			sb.inWeb = "minecraft:cobweb".equals(w.traitsAt(0, 64, 0).id());
			ControlIntent i = a.tick(Fixtures.snapshot(t, sb.build(), w, Fixtures.player(2, "Enemy", new Vec3d(0.5, 64, 9.5), 20)));
			if (i.rotation() != null) {
				sb.yaw = i.rotation().yaw();
				sb.pitch = i.rotation().pitch();
			}
			if (i.inventoryOp() instanceof InventoryOp.Select sel) sb.selected = sel.hotbar();
			ItemDescriptor held = sb.inv.get(sb.selected);
			Vec3d dir = Angles.direction(sb.yaw, sb.pitch);
			if (i.useOnFluid() != null && held.id().equals("minecraft:bucket")) {
				PlacementEngine.RayHit h = PlacementEngine.viewRay(w, sb.build().eye(), dir, 4.5, true);
				assertEquals(i.useOnFluid(), h.pos());
				w.clear(h.pos().x(), h.pos().y(), h.pos().z());
				sb.slot(sb.selected, Fixtures.WATER_BUCKET);
			}
			if (i.useOnBlock() != null && held.id().equals("minecraft:water_bucket")) {
				PlacementEngine.RayHit h = PlacementEngine.viewRay(w, sb.build().eye(), dir, 4.5, false);
				Pos target = PlacementEngine.offset(h.pos(), h.face());
				w.source(target.x(), target.y(), target.z(), Fixtures.FakeWorld.WATER);
				if ("minecraft:cobweb".equals(w.traitsAt(target.x(), target.y() - 1, target.z()).id())) {
					w.set(target.x(), target.y() - 1, target.z(), Fixtures.FakeWorld.WATER); // flow washes the web
				}
				sb.slot(sb.selected, Fixtures.BUCKET);
			}
			for (DecisionLog.Entry e : log.recent(6)) {
				if (e.tick() == t && e.summary().startsWith("hostile water drained")) drained = true;
				if (e.tick() == t && e.summary().contains("removed by water (verified")) washed = true;
			}
		}
		assertTrue("hostile water drained and verified", drained);
		assertTrue("stolen water washed the web away", washed);
		assertEquals(1, a.sources().drainedCount());
	}
}
