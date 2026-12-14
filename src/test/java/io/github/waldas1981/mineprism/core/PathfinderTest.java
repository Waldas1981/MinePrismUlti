package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.nav.AStarPathfinder;
import io.github.waldas1981.mineprism.core.nav.PathWorld;
import io.github.waldas1981.mineprism.core.nav.Pos;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;

public class PathfinderTest {
	/** Test world: floor at y=0 (stand at y=1) everywhere unless removed; walls/hazards configurable. */
	static final class Grid implements PathWorld {
		final Set<Pos> solid = new HashSet<>();
		final Map<Pos, Double> hazard = new HashMap<>();
		int minX = -20, maxX = 20, minZ = -20, maxZ = 20;
		int revision;

		Grid floor() {
			for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++) solid.add(new Pos(x, 0, z));
			return this;
		}

		@Override
		public boolean isPassable(int x, int y, int z) {
			return !solid.contains(new Pos(x, y, z));
		}

		@Override
		public boolean isStandable(int x, int y, int z) {
			return solid.contains(new Pos(x, y, z));
		}

		@Override
		public double hazardCost(int x, int y, int z) {
			return hazard.getOrDefault(new Pos(x, y, z), 0.0);
		}

		@Override
		public boolean isLoaded(int x, int z) {
			return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
		}
	}

	@Test
	public void straightLine() {
		Grid g = new Grid().floor();
		var r = AStarPathfinder.defaults().find(g, new Pos(0, 1, 0), AStarPathfinder.Goal.near(new Pos(5, 1, 0), 0));
		assertTrue(r.reachedGoal());
		assertEquals(6, r.path().size());
	}

	@Test
	public void goesAroundWall() {
		Grid g = new Grid().floor();
		for (int z = -5; z <= 5; z++) {
			g.solid.add(new Pos(2, 1, z));
			g.solid.add(new Pos(2, 2, z));
		}
		var r = AStarPathfinder.defaults().find(g, new Pos(0, 1, 0), AStarPathfinder.Goal.near(new Pos(4, 1, 0), 0));
		assertTrue(r.reachedGoal());
		for (Pos p : r.path()) assertFalse("path enters wall at " + p, p.x() == 2 && Math.abs(p.z()) <= 5);
	}

	@Test
	public void stepsUpOneBlockButNotTwo() {
		Grid g = new Grid().floor();
		// one-block step at x=3
		for (int z = -20; z <= 20; z++) for (int x = 3; x <= 20; x++) g.solid.add(new Pos(x, 1, z));
		var r = AStarPathfinder.defaults().find(g, new Pos(0, 1, 0), AStarPathfinder.Goal.near(new Pos(5, 2, 0), 0));
		assertTrue(r.reachedGoal());
		// two-block wall: unreachable without building
		Grid g2 = new Grid().floor();
		for (int z = -20; z <= 20; z++) for (int x = 3; x <= 20; x++) {
			g2.solid.add(new Pos(x, 1, z));
			g2.solid.add(new Pos(x, 2, z));
		}
		var r2 = AStarPathfinder.defaults().find(g2, new Pos(0, 1, 0), AStarPathfinder.Goal.near(new Pos(5, 3, 0), 0));
		assertFalse(r2.reachedGoal());
	}

	@Test
	public void avoidsForbiddenHazard() {
		Grid g = new Grid().floor();
		for (int z = -1; z <= 1; z++) g.hazard.put(new Pos(2, 1, z), Double.POSITIVE_INFINITY); // lava strip
		var r = AStarPathfinder.defaults().find(g, new Pos(0, 1, 0), AStarPathfinder.Goal.near(new Pos(4, 1, 0), 0));
		assertTrue(r.reachedGoal());
		for (Pos p : r.path()) assertFalse(p.x() == 2 && Math.abs(p.z()) <= 1);
	}

	@Test
	public void noCornerCutting() {
		Grid g = new Grid().floor();
		g.solid.add(new Pos(1, 1, 0));
		g.solid.add(new Pos(1, 2, 0));
		var r = AStarPathfinder.defaults().find(g, new Pos(0, 1, 0), AStarPathfinder.Goal.near(new Pos(1, 1, 1), 0));
		assertTrue(r.reachedGoal());
		assertEquals("must walk around the corner, not diagonally through it", 3, r.path().size());
	}

	@Test
	public void budgetReturnsPartialPath() {
		Grid g = new Grid().floor();
		g.minX = -500;
		g.maxX = 500;
		for (int x = -500; x <= 500; x++) for (int z = -20; z <= 20; z++) g.solid.add(new Pos(x, 0, z));
		var pf = new AStarPathfinder(50, 4, 3, 0.6);
		var r = pf.find(g, new Pos(0, 1, 0), AStarPathfinder.Goal.near(new Pos(400, 1, 0), 0));
		assertFalse(r.reachedGoal());
		assertTrue(r.budgetExhausted());
		assertTrue("partial path makes progress", r.found() && r.path().get(r.path().size() - 1).x() > 0);
	}

	@Test
	public void unloadedChunksNeverPlanned() {
		Grid g = new Grid().floor();
		var r = AStarPathfinder.defaults().find(g, new Pos(0, 1, 0), AStarPathfinder.Goal.near(new Pos(30, 1, 0), 0));
		assertFalse(r.reachedGoal());
		for (Pos p : r.path()) assertTrue(p.x() <= 20);
	}

	@Test
	public void replanAfterWorldChange() {
		Grid g = new Grid().floor();
		var pf = AStarPathfinder.defaults();
		List<Pos> first = pf.find(g, new Pos(0, 1, 0), AStarPathfinder.Goal.near(new Pos(6, 1, 0), 0)).path();
		assertEquals(7, first.size());
		// a block appears on the path; the follower invalidates and replans
		g.solid.add(new Pos(3, 1, 0));
		g.solid.add(new Pos(3, 2, 0));
		var second = pf.find(g, new Pos(0, 1, 0), AStarPathfinder.Goal.near(new Pos(6, 1, 0), 0));
		assertTrue(second.reachedGoal());
		assertFalse(second.path().contains(new Pos(3, 1, 0)));
	}

	@Test
	public void fleeGoal() {
		Grid g = new Grid().floor();
		var r = AStarPathfinder.defaults().find(g, new Pos(0, 1, 0), AStarPathfinder.Goal.awayFrom(new Pos(-2, 1, 0), 8));
		assertTrue(r.reachedGoal());
		Pos end = r.path().get(r.path().size() - 1);
		assertTrue(Math.hypot(end.x() + 2, end.z()) >= 8);
	}

	@Test
	public void dropsDownWithFallPenalty() {
		Grid g = new Grid();
		// platform at y=5 for x<=0, ground at y=0 elsewhere
		for (int x = -20; x <= 20; x++) for (int z = -20; z <= 20; z++) {
			g.solid.add(new Pos(x, 0, z));
			if (x <= 0) for (int y = 1; y <= 5; y++) g.solid.add(new Pos(x, y, z));
		}
		var r = AStarPathfinder.defaults().find(g, new Pos(0, 6, 0), AStarPathfinder.Goal.near(new Pos(3, 1, 0), 0));
		assertFalse("5-block drop exceeds maxDrop=4", r.reachedGoal());
		var pf = new AStarPathfinder(3000, 6, 3, 0.6);
		assertTrue(pf.find(g, new Pos(0, 6, 0), AStarPathfinder.Goal.near(new Pos(3, 1, 0), 0)).reachedGoal());
	}
}
