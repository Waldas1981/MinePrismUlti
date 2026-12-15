package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.agent.EdgeClutch;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.SelfView;
import io.github.waldas1981.mineprism.core.nav.Pos;
import org.junit.Test;

/** Block clutches (user clutch list #1–10, #66–69, #83): prediction and placement planning. */
public class EdgeClutchTest {
	/** A 6×7 stone platform (top at y = 100) for x in [-5, 0], with nothing below it. */
	public static Fixtures.FakeWorld platformPublic() {
		return platform();
	}

	static Fixtures.FakeWorld platform() {
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		w.voidWorld = true;
		w.fill(-5, 99, -3, 0, 99, 3, Fixtures.FakeWorld.STONE);
		return w;
	}

	static SelfView self(Vec3d pos, Vec3d vel, boolean onGround, double yaw, double pitch) {
		Fixtures.SelfBuilder b = new Fixtures.SelfBuilder().slot(0, Fixtures.BLOCKS);
		b.pos = pos;
		b.vel = vel;
		b.onGround = onGround;
		b.yaw = yaw;
		b.pitch = pitch;
		return b.build();
	}

	@Test
	public void standingStillOnThePlatformIsSafe() {
		SelfView s = self(new Vec3d(-2.5, 100, 0.5), Vec3d.ZERO, true, 0, 0);
		assertEquals(EdgeClutch.Kind.NONE, EdgeClutch.plan(platform(), s, 4.5, 1, 4).kind());
	}

	@Test
	public void predictionFindsTheVoidAndAFallOntoTheFloor() {
		Fixtures.FakeWorld w = platform();
		EdgeClutch.Landing off = EdgeClutch.predict(w, new Vec3d(0.7, 100.3, 0.5), new Vec3d(0.5, 0.25, 0), false, 0);
		assertTrue(off.voidBelow());
		EdgeClutch.Landing hop = EdgeClutch.predict(w, new Vec3d(-3.5, 100, 0.5), new Vec3d(0, 0.42, 0), false, 0);
		assertEquals(100.0, hop.ground(), 1e-9);
		assertEquals(0, hop.damage());
	}

	@Test
	public void knockbackOverTheEdgeIsCaughtWithABlockExtension() {
		// Hit outward (+x, yaw -90 looks east) while standing at the edge: lifted 0.25, 0.5 blocks/tick sideways.
		SelfView s = self(new Vec3d(0.7, 100.3, 0.5), new Vec3d(0.5, 0.25, 0), false, -90, 60);
		EdgeClutch.Plan p = EdgeClutch.plan(platform(), s, 4.5, 1, 4);
		assertEquals(p.reason(), EdgeClutch.Kind.CATCH, p.kind());
		assertNotNull(p.first());
		// Built outward from the platform's east face at the platform's level; the first block touches the platform.
		Pos first = p.chain().get(0);
		assertEquals(new Pos(1, 99, 0), first);
		assertEquals(0, p.first().support().x());
		for (Pos c : p.chain()) assertEquals(99, c.y());
		assertTrue("chain " + p.chain(), p.chain().size() >= 2 && p.chain().size() <= 4);
		assertEquals(100.0, p.landingY(), 1e-9);
	}

	@Test
	public void smallKnockbackNeedsOneBlock() {
		SelfView s = self(new Vec3d(0.75, 100.2, 0.5), new Vec3d(0.12, 0.3, 0), false, -90, 70);
		EdgeClutch.Plan p = EdgeClutch.plan(platform(), s, 4.5, 1, 4);
		assertEquals(p.reason(), EdgeClutch.Kind.CATCH, p.kind());
		assertEquals(p.chain().toString(), 1, p.chain().size());
		assertEquals(new Pos(1, 99, 0), p.chain().get(0));
	}

	@Test
	public void maxChainLimitsHowFarOutTheCatchMayReach() {
		SelfView s = self(new Vec3d(0.7, 100.3, 0.5), new Vec3d(0.5, 0.25, 0), false, -90, 60);
		EdgeClutch.Plan one = EdgeClutch.plan(platform(), s, 4.5, 1, 1);
		assertTrue(one.kind() == EdgeClutch.Kind.NONE || one.chain().size() == 1);
	}

	@Test
	public void slidingKnockbackOnTheFloorGetsAWallBeforeTheEdge() {
		// Hit hard enough (east, small lift) to fly over the edge at x = 1; a block on the floor in the path stops it.
		// (Sliding on the ground alone stops within ~3.5 blocks: ground friction 0.546 per tick.)
		SelfView s = self(new Vec3d(-3.5, 100.2, 0.5), new Vec3d(0.9, 0.2, 0), false, -90, 50);
		EdgeClutch.Landing l = EdgeClutch.predict(platform(), s.pos(), s.velocity(), s.onGround(), 0);
		assertTrue("prediction should leave the platform", l.voidBelow());
		EdgeClutch.Plan p = EdgeClutch.plan(platform(), s, 4.5, 1, 4);
		assertEquals(p.reason(), EdgeClutch.Kind.WALL, p.kind());
		Pos c = p.chain().get(0);
		assertEquals(100, c.y());
		assertTrue(c.x() <= 0 && c.x() > -3);
		assertEquals(99, p.first().support().y()); // clicked on the floor's top face
	}

	@Test
	public void strandedOnALoneBlockBridgesBackToTheNearestLand() {
		Fixtures.FakeWorld w = platform();
		w.set(3, 99, 0, Fixtures.FakeWorld.STONE); // the block the catch left us on, 2 cells from the platform
		SelfView s = self(new Vec3d(3.5, 100, 0.5), Vec3d.ZERO, true, 90, 75);
		assertTrue(EdgeClutch.stranded(w, s, 3));
		Pos land = EdgeClutch.nearestLand(w, s, 6);
		assertEquals(new Pos(0, 99, 0), land);
		EdgeClutch.Plan step = EdgeClutch.bridgeStep(w, s, land, 4.5);
		assertEquals(EdgeClutch.Kind.BRIDGE, step.kind());
		assertEquals(new Pos(2, 99, 0), step.chain().get(0));
		// From the middle of the block its west face cannot be seen: sneak to the edge first (first == null).
		assertEquals(null, step.first());
		SelfView atEdge = self(new Vec3d(2.75, 100, 0.5), Vec3d.ZERO, true, 90, 75);
		step = EdgeClutch.bridgeStep(w, atEdge, land, 4.5);
		assertNotNull("at the edge, looking west and down at the block's west face", step.first());
		assertEquals(new Pos(3, 99, 0), step.first().support());
		// On the platform itself nothing is stranded.
		assertTrue(!EdgeClutch.stranded(w, self(new Vec3d(-2.5, 100, 0.5), Vec3d.ZERO, true, 0, 0), 3));
	}

	@Test
	public void fallingPastTheEdgeLevelCatchesLowerOnlyIfSomethingSupportsIt() {
		// Already 0.5 below the platform top, drifting east: no support at y = 98 on a one-block-thick platform.
		SelfView s = self(new Vec3d(1.2, 99.5, 0.5), new Vec3d(0.1, -0.3, 0), false, -90, 60);
		EdgeClutch.Plan none = EdgeClutch.plan(platform(), s, 4.5, 1, 4);
		assertEquals(EdgeClutch.Kind.NONE, none.kind());
		// With a thicker cliff (stone down to y = 95) the side of the cliff supports a catch at y = 97 or 98.
		Fixtures.FakeWorld cliff = platform();
		cliff.fill(-5, 95, -3, 0, 98, 3, Fixtures.FakeWorld.STONE);
		EdgeClutch.Plan p = EdgeClutch.plan(cliff, s, 4.5, 1, 4);
		assertEquals(p.reason(), EdgeClutch.Kind.CATCH, p.kind());
		assertTrue(p.chain().get(p.chain().size() - 1).y() >= 96);
	}
}
