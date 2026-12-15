package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.agent.Agent;
import io.github.waldas1981.mineprism.core.agent.ControlIntent;
import io.github.waldas1981.mineprism.core.agent.EdgeClutch;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.inventory.InventoryOp;
import io.github.waldas1981.mineprism.core.model.ItemDescriptor;
import io.github.waldas1981.mineprism.core.diag.DecisionLog;
import io.github.waldas1981.mineprism.core.math.Angles;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.nav.Pos;
import io.github.waldas1981.mineprism.core.place.PlacementEngine;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/**
 * The agent's block clutch in a closed loop: a small vanilla-like physics loop (gravity 0.08, drag 0.98/0.91,
 * landing on block tops, blocked by solid cells, sneaking stops walking off an edge) applies the agent's rotation,
 * hotbar selection, movement keys and block clicks. A click places a block only where vanilla would: the face
 * planned is the face the agent's own gate saw under the crosshair. This is a model, not Minecraft; the real-client
 * check is game-test scenario 24.
 */
public class EdgeClutchAgentTest {
	public static final class Run {
		public final List<Pos> placed = new ArrayList<>();
		boolean landed;
		int landTick;
		double landY = Double.NaN;
		public boolean fellIntoVoid;
		Agent agent;
		DecisionLog log;
		Fixtures.SelfBuilder sb;
	}

	/** Runs up to {@code ticks} ticks; stops when the player has stood still for 10 ticks after landing. */
	public static Run run(Fixtures.FakeWorld w, Fixtures.SelfBuilder sb, AgentConfig c, int ticks, boolean stopOnLanding) {
		Run r = new Run();
		r.log = new DecisionLog(512);
		r.agent = new Agent(c, r.log);
		r.agent.start(0, 1);
		r.sb = sb;
		double vx = sb.vel.x(), vy = sb.vel.y(), vz = sb.vel.z();
		for (int t = 1; t <= ticks; t++) {
			sb.vel = new Vec3d(vx, vy, vz);
			ControlIntent in = r.agent.tick(Fixtures.snapshot(t, sb.build(), w));
			if (in.rotation() != null) {
				sb.yaw = in.rotation().yaw();
				sb.pitch = in.rotation().pitch();
			}
			if (in.inventoryOp() instanceof InventoryOp.Select sel) sb.selected = sel.hotbar();
			ItemDescriptor held = sb.inv.get(sb.selected);
			if (Boolean.getBoolean("mineprism.test.edgeTrace")) { // -Dmineprism.test.edgeTrace=true prints every tick
				System.out.printf("t=%d pos=%.2f,%.2f,%.2f v=%.2f,%.2f g=%s yaw=%.1f pitch=%.1f sel=%d label=%s use=%s/%d%n", t,
						sb.pos.x(), sb.pos.y(), sb.pos.z(), vx, vy, sb.onGround, sb.yaw, sb.pitch, sb.selected, in.label(),
						in.useOnBlock(), in.useOnFace());
			}
			if (in.useOnBlock() != null && held.id().equals("minecraft:cobblestone")) {
				Pos target = PlacementEngine.offset(in.useOnBlock(), in.useOnFace());
				assertTrue("support must exist", w.isStandable(in.useOnBlock().x(), in.useOnBlock().y(), in.useOnBlock().z()));
				assertTrue("target must be empty", w.isPassable(target.x(), target.y(), target.z()));
				w.set(target.x(), target.y(), target.z(), Fixtures.FakeWorld.STONE);
				r.placed.add(target);
			}
			// Movement.
			if (sb.onGround && vy > 0) {
				// A hit taken while standing: vanilla moves first, then applies the friction chosen before the move
				// (the block's 0.546, since the player was on the ground), and is airborne from now on.
				Vec3d next = sb.pos.add(vx, vy, vz);
				if (blocked(w, new Vec3d(next.x(), sb.pos.y(), next.z()))) {
					next = new Vec3d(sb.pos.x(), next.y(), sb.pos.z());
					vx = vz = 0;
				}
				sb.pos = next;
				sb.onGround = false;
				vy = (vy - 0.08) * 0.98;
				vx *= 0.546;
				vz *= 0.546;
			} else if (sb.onGround) {
				Vec3d dir = Vec3d.ZERO;
				if (in.forward()) dir = dir.add(Angles.direction(sb.yaw, 0));
				if (in.back()) dir = dir.sub(Angles.direction(sb.yaw, 0));
				if (in.right()) dir = dir.add(Angles.direction(sb.yaw + 90, 0));
				if (in.left()) dir = dir.add(Angles.direction(sb.yaw - 90, 0));
				dir = dir.horizontal();
				double speed = in.sneak() ? 0.04 : 0.1;
				Vec3d step = dir.length() > 0 ? dir.normalize().scale(speed) : Vec3d.ZERO;
				// Knockback still sliding on the ground.
				step = step.add(vx, 0, vz);
				Vec3d next = sb.pos.add(step.x(), 0, step.z());
				boolean supported = Math.abs(EdgeClutch.groundUnderBox(w, next, next.y() + 0.01, 1) - next.y()) < 0.05;
				if (!blocked(w, next) && (supported || !in.sneak())) sb.pos = next;
				vx *= 0.546;
				vz *= 0.546;
				double g = EdgeClutch.groundUnderBox(w, sb.pos, sb.pos.y() + 0.01, 48);
				if (Double.isNaN(g) || sb.pos.y() - g > 0.05) {
					sb.onGround = false; // walked or slid off
					vy = 0;
				}
			} else {
				Vec3d next = sb.pos.add(vx, vy, vz);
				if (blocked(w, new Vec3d(next.x(), sb.pos.y(), next.z()))) {
					next = new Vec3d(sb.pos.x(), next.y(), sb.pos.z());
					vx = vz = 0;
				}
				double g = EdgeClutch.groundUnderBox(w, next, Math.max(sb.pos.y(), next.y()) + 0.01, 48);
				if (!Double.isNaN(g) && next.y() <= g && vy <= 0) {
					sb.pos = new Vec3d(next.x(), g, next.z());
					sb.onGround = true;
					vy = 0;
					vx = vz = 0;
					if (!r.landed) {
						r.landed = true;
						r.landY = g;
						r.landTick = t;
					}
					sb.fallDistance = 0;
				} else {
					if (vy < 0) sb.fallDistance -= vy;
					sb.pos = next;
					vy = (vy - 0.08) * 0.98;
					vx *= 0.91;
					vz *= 0.91;
				}
			}
			if (sb.pos.y() < 40) {
				r.fellIntoVoid = true;
				return r;
			}
			if (stopOnLanding && r.landed && sb.onGround && t >= r.landTick + 3) return r; // agent sees the landing
		}
		return r;
	}

	/** True when the player's box at {@code feet} overlaps a solid cell (above the feet level). */
	static boolean blocked(Fixtures.FakeWorld w, Vec3d feet) {
		for (int x = (int) Math.floor(feet.x() - 0.3); x <= (int) Math.floor(feet.x() + 0.3 - 1e-9); x++) {
			for (int z = (int) Math.floor(feet.z() - 0.3); z <= (int) Math.floor(feet.z() + 0.3 - 1e-9); z++) {
				for (int y = (int) Math.floor(feet.y() + 1e-3); y <= (int) Math.floor(feet.y() + 1.799); y++) {
					if (!w.isPassable(x, y, z)) return true;
				}
			}
		}
		return false;
	}

	public static Fixtures.SelfBuilder player(Vec3d pos, Vec3d vel, boolean onGround, double yaw) {
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(4, Fixtures.BLOCKS);
		sb.pos = pos;
		sb.vel = vel;
		sb.onGround = onGround;
		sb.yaw = yaw;
		sb.pitch = 10;
		return sb;
	}

	@Test
	public void knockedOffThePlatformTheAgentCatchesItselfWithBlocks() {
		Fixtures.FakeWorld w = EdgeClutchTest.platform();
		// Vanilla-strength knockback (0.4 horizontal, 0.36 up) east off the east edge (x = 1) over the void, facing
		// the attacker (west, yaw 90), looking almost level: two blocks have to be built outward in time.
		Run r = run(w, player(new Vec3d(0.3, 100.0, 0.5), new Vec3d(0.4, 0.36, 0), false, 90), new AgentConfig(), 80, true);
		assertFalse("must not fall into the void; placed " + r.placed, r.fellIntoVoid);
		assertTrue("landed on something", r.landed);
		assertTrue("blocks were placed: " + r.placed, !r.placed.isEmpty());
		assertTrue("landed on the platform level, y=" + r.landY, r.landY >= 99.99);
		assertTrue(r.log.recent(512).stream().anyMatch(e -> e.summary().startsWith("block clutch: catch")));
		assertEquals(1, r.agent.blockClutchCounts()[0]);
		assertEquals(1, r.agent.blockClutchCounts()[2]);
	}

	/**
	 * The real case from the client game test: the hit arrives while standing (on the ground, 0.36 up). One wall block
	 * on the floor would be flown over, so the agent must catch beyond the edge instead.
	 */
	@Test
	public void hitWhileStandingAtTheEdgeIsCaughtNotWalled() {
		for (double x : new double[] {-1.0, 0.0, 0.3}) {
			Run r = run(EdgeClutchTest.platform(), player(new Vec3d(x, 100.0, 0.5), new Vec3d(0.4, 0.36, 0), true, 90),
					new AgentConfig(), 80, true);
			assertFalse("x=" + x + ": must not fall into the void; placed " + r.placed, r.fellIntoVoid);
			assertTrue("x=" + x + ": landed on the platform level, y=" + r.landY, r.landY >= 99.99);
			assertFalse("x=" + x + ": no useless wall on the floor: " + r.placed, r.placed.contains(new Pos(1, 100, 0)));
		}
	}

	/** Corner block clutch: knocked diagonally off the platform's south-east corner, the catch goes out diagonally. */
	@Test
	public void diagonalKnockbackOffTheCornerIsCaught() {
		Fixtures.FakeWorld w = EdgeClutchTest.platform(); // x -5..0, z -3..3: corner cell (0, 99, 3)
		Run r = run(w, player(new Vec3d(0.3, 100.0, 3.3), new Vec3d(0.28, 0.36, 0.28), false, 135), new AgentConfig(), 80, true);
		assertFalse("must not fall into the void; placed " + r.placed, r.fellIntoVoid);
		assertTrue("blocks were placed: " + r.placed, !r.placed.isEmpty());
		assertTrue("built beyond the corner: " + r.placed, r.placed.stream().anyMatch(q -> q.x() >= 1 || q.z() >= 4));
		assertTrue("landed on the platform level, y=" + r.landY, r.landY >= 99.99);
	}

	@Test
	public void withoutBlocksOrWithTheSwitchOffItFalls() {
		Fixtures.FakeWorld w = EdgeClutchTest.platform();
		Fixtures.SelfBuilder noBlocks = player(new Vec3d(0.6, 100.0, 0.5), new Vec3d(0.45, 0.36, 0), false, 90);
		noBlocks.slot(4, ItemDescriptor.EMPTY);
		assertTrue(run(w, noBlocks, new AgentConfig(), 80, true).fellIntoVoid);
		AgentConfig off = new AgentConfig();
		off.useBlockClutch = false;
		Run r = run(EdgeClutchTest.platform(), player(new Vec3d(0.6, 100.0, 0.5), new Vec3d(0.45, 0.36, 0), false, 90), off,
				80, true);
		assertTrue(r.fellIntoVoid);
		assertTrue(r.placed.isEmpty());
		AgentConfig noPlace = new AgentConfig();
		noPlace.allowBlockPlacement = false;
		assertTrue(run(EdgeClutchTest.platform(), player(new Vec3d(0.6, 100.0, 0.5), new Vec3d(0.45, 0.36, 0), false, 90),
				noPlace, 80, true).fellIntoVoid);
	}

	@Test
	public void blocksInTheMainInventoryOnlyAreNotUsedMidFall() {
		// Moving blocks into the hotbar takes inventory clicks: not done while falling.
		Fixtures.SelfBuilder sb = player(new Vec3d(0.6, 100.0, 0.5), new Vec3d(0.45, 0.36, 0), false, 90);
		sb.slot(4, ItemDescriptor.EMPTY).slot(20, Fixtures.BLOCKS);
		Run r = run(EdgeClutchTest.platform(), sb, new AgentConfig(), 80, true);
		assertTrue(r.fellIntoVoid);
	}

	@Test
	public void strandedOnTheCatchBlockItBridgesBackSneaking() {
		Fixtures.FakeWorld w = EdgeClutchTest.platform();
		w.set(3, 99, 0, Fixtures.FakeWorld.STONE); // a lone block 2 cells east of the platform edge
		Fixtures.SelfBuilder sb = player(new Vec3d(3.5, 100.0, 0.5), Vec3d.ZERO, true, -90);
		Run r = run(w, sb, new AgentConfig(), 200, false);
		assertFalse(r.fellIntoVoid);
		assertEquals("bridged back to the platform", List.of(new Pos(2, 99, 0), new Pos(1, 99, 0)), r.placed);
		assertFalse("connected to land: no longer stranded", EdgeClutch.stranded(w, sb.build(), 3));
		assertEquals(2, r.agent.blockClutchCounts()[3]);
	}

	/**
	 * Success matrix over where the hit lands (x from 1.5 blocks inside the edge to 0.6 = box overhanging), how strong
	 * it is (0.25–0.45 blocks/tick horizontal, 0.36 up) and where the bot was looking (pitch 10 or 45). Measured
	 * 2026-12-14: 34 of 48 caught (see docs/test-report.md); the floor below guards against regressions. Misses are
	 * strong knockback taken right at the edge, where 2–3 blocks must be built outward within ~11 ticks.
	 */
	@Test
	public void catchRateMatrix() {
		assertCatchRate(false, 34);
	}

	/** The same matrix with the hit taken while standing (vanilla's usual case: friction applies after the 1st move). */
	@Test
	public void catchRateMatrixHitWhileStanding() {
		assertCatchRate(true, 38);
	}

	private static void assertCatchRate(boolean standing, int floor) {
		int ok = 0, total = 0;
		StringBuilder misses = new StringBuilder();
		for (double kb : new double[] {0.25, 0.32, 0.4, 0.45}) {
			for (double x : new double[] {-1.5, -1.0, -0.5, 0.0, 0.3, 0.6}) {
				for (double pitch : new double[] {10, 45}) {
					if (standing && x > 0.3) continue; // standing with the centre past x = 0.8 is not possible
					Fixtures.SelfBuilder p = player(new Vec3d(x, 100.0, 0.5), new Vec3d(kb, 0.36, 0), standing, 90);
					p.pitch = pitch;
					Run r = run(EdgeClutchTest.platform(), p, new AgentConfig(), 80, true);
					total++;
					if (!r.fellIntoVoid) ok++;
					else misses.append(String.format(java.util.Locale.ROOT, " kb%.2f/x%.1f/p%.0f", kb, x, pitch));
				}
			}
		}
		System.out.println("block clutch catch matrix" + (standing ? " (hit while standing)" : "") + ": " + ok + "/" + total
				+ " caught; missed:" + misses);
		assertTrue(ok + "/" + total + " caught; missed:" + misses, ok >= floor);
	}

	@Test
	public void ordinaryJumpsOnTheFloorNeverPlaceBlocks() {
		Fixtures.FakeWorld w = EdgeClutchTest.platform();
		Run r = run(w, player(new Vec3d(-2.5, 100.0, 0.5), new Vec3d(0.1, 0.42, 0), false, 90), new AgentConfig(), 40, false);
		assertTrue(r.placed.isEmpty());
		assertFalse(r.fellIntoVoid);
	}
}
