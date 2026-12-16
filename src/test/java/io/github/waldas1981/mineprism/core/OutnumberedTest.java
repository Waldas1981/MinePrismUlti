package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.agent.Agent;
import io.github.waldas1981.mineprism.core.agent.ControlIntent;
import io.github.waldas1981.mineprism.core.agent.Outnumbered;
import io.github.waldas1981.mineprism.core.agent.TargetSelector;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.diag.DecisionLog;
import io.github.waldas1981.mineprism.core.inventory.InventoryOp;
import io.github.waldas1981.mineprism.core.math.SeededRandom;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.EntityView;
import io.github.waldas1981.mineprism.core.model.ItemDescriptor;
import io.github.waldas1981.mineprism.core.model.Snapshot;
import io.github.waldas1981.mineprism.core.planner.Goal;
import io.github.waldas1981.mineprism.core.planner.Situation;
import io.github.waldas1981.mineprism.core.planner.UtilityPlanner;
import org.junit.Test;

/** 1v2 play (user clutch list #87, #88, #94, #95). */
public class OutnumberedTest {
	static final ItemDescriptor SNOWBALLS = ItemDescriptor.builder("minecraft:snowball").count(16, 16).build();

	static AgentConfig config(boolean on) {
		AgentConfig c = new AgentConfig();
		c.targetMode = AgentConfig.TargetMode.NEAREST_PLAYER;
		c.outnumberedTactics = on;
		return c;
	}

	@Test
	public void focusPicksTheOneThatDiesFirst() {
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder();
		EntityView near = Fixtures.player(2, "Near", new Vec3d(0.5, 64, 3.5), 20);
		EntityView weak = Fixtures.player(3, "Weak", new Vec3d(4.5, 64, 4.5), 5);
		Snapshot s = Fixtures.snapshot(1, sb.build(), new Fixtures.FakeWorld(), near, weak);
		assertEquals(2, Outnumbered.count(s, config(true)));
		assertEquals("outnumbered: the weak one", 3, TargetSelector.select(s, config(true), -1).id());
		assertEquals("switched off: the nearest", 2, TargetSelector.select(s, config(false), -1).id());
		// One opponent alone is never re-ranked.
		Snapshot one = Fixtures.snapshot(1, sb.build(), new Fixtures.FakeWorld(), near);
		assertEquals(2, TargetSelector.select(one, config(true), -1).id());
	}

	@Test
	public void lineUpStepGoesRoundTheTargetAwayFromTheSecond() {
		Vec3d self = new Vec3d(0, 64, 0), target = new Vec3d(0, 64, 3);
		Vec3d second = new Vec3d(3, 64, 0); // to our right (east), target ahead (south)
		assertEquals(90, Outnumbered.screenAngle(self, target, second), 1e-6);
		Vec3d step = Outnumbered.lineUpStep(self, target, second);
		assertTrue("move west, away from the second, to hide behind the target: " + step, step.x() < -0.9);
		assertEquals(0, step.z(), 1e-6);
		// Already lined up: the second right behind the target.
		assertEquals(0, Outnumbered.lineUpStep(self, target, new Vec3d(0.5, 64, 7)).length(), 1e-9);
	}

	@Test
	public void agentStrafesToLineThemUp() {
		Agent a = new Agent(config(true), new DecisionLog(256));
		a.start(0, 41);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6));
		EntityView target = Fixtures.player(2, "Target", new Vec3d(0.5, 64, 3.0), 8);
		EntityView second = Fixtures.player(3, "Second", new Vec3d(5.5, 64, 0.5), 20);
		boolean west = false;
		for (int t = 1; t <= 20; t++) {
			ControlIntent in = a.tick(Fixtures.snapshot(t, sb.build(), w, target, second));
			if (in.rotation() != null) {
				sb.yaw = in.rotation().yaw();
				sb.pitch = in.rotation().pitch();
			}
			if (in.inventoryOp() instanceof InventoryOp.Select sel) sb.selected = sel.hotbar();
			// Facing the target (south, yaw ~0): "left" (+x local) is east, "right" is west.
			if (Math.abs(sb.yaw) < 30 && in.right() && !in.left()) west = true;
		}
		assertTrue("a line-up was started", a.utilityCounts()[9] >= 1);
		assertTrue("strafed west, away from the second opponent", west);
	}

	@Test
	public void agentSnowballsTheSecondWhileItsHitRecharges() {
		Agent a = new Agent(config(true), new DecisionLog(256));
		a.start(0, 43);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(3, SNOWBALLS);
		sb.attackTicker = 0; // just swung: about 12 ticks to recharge
		EntityView target = Fixtures.player(2, "Target", new Vec3d(0.5, 64, 2.8), 8);
		boolean thrown = false;
		for (int t = 1; t <= 12 && !thrown; t++) {
			EntityView second = Fixtures.player(3, "Second", new Vec3d(8.5 - 0.2 * t, 64, 0.5), new Vec3d(-0.2, 0, 0), 20, 0);
			ControlIntent in = a.tick(Fixtures.snapshot(t, sb.build(), w, target, second));
			if (in.rotation() != null) {
				sb.yaw = in.rotation().yaw();
				sb.pitch = in.rotation().pitch();
			}
			if (in.inventoryOp() instanceof InventoryOp.Select sel) sb.selected = sel.hotbar();
			if (in.useOnce() && sb.inv.get(sb.selected).id().equals("minecraft:snowball")) {
				assertTrue("aimed east at the second, not at the target: yaw " + sb.yaw, sb.yaw < -45 && sb.yaw > -135);
				thrown = true;
			}
		}
		assertTrue("snowball thrown at the second opponent", thrown);
		assertTrue(a.utilityCounts()[10] >= 1);
	}

	/** Cobweb split (#89): the second opponent closing in gets a web at its feet; the target does not. */
	@Test
	public void agentWebsTheSecondAsItClosesIn() {
		assertEquals("web placed under the second", 1, webSplitRun(true));
		assertEquals("switched off: no web (no lava follow-up)", 0, webSplitRun(false));
	}

	static int webSplitRun(boolean on) {
		DecisionLog log = new DecisionLog(512);
		Agent a = new Agent(config(on), log);
		a.start(0, 44);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(4, Fixtures.COBWEBS);
		EntityView target = Fixtures.player(2, "Target", new Vec3d(0.5, 64, 2.8), 8);
		int webs = 0;
		for (int t = 1; t <= 30; t++) {
			// The second walks in from the east, slowly, and is 4 blocks away after a few ticks.
			double x = Math.max(2.6, 6.5 - 0.15 * t);
			EntityView second = Fixtures.player(3, "Second", new Vec3d(x, 64, 0.5), new Vec3d(x > 2.6 ? -0.15 : 0, 0, 0), 20, 0);
			ControlIntent in = a.tick(Fixtures.snapshot(t, sb.build(), w, target, second));
			if (in.inventoryOp() instanceof InventoryOp.Select sel) sb.selected = sel.hotbar();
			if (in.useOnBlock() != null && sb.inv.get(sb.selected).id().equals("minecraft:cobweb")) {
				int cx = (int) Math.floor(x);
				assertEquals("support under the second", cx, in.useOnBlock().x(), 1);
				assertEquals(63, in.useOnBlock().y());
				webs++;
				break;
			}
			if (in.rotation() != null) {
				sb.yaw = in.rotation().yaw();
				sb.pitch = in.rotation().pitch();
			}
		}
		if (webs > 0) assertTrue(log.recent(512).stream().anyMatch(e -> e.summary().equals("1v2: cobweb the second")));
		return webs;
	}

	/** Pearl split (#88): at critical health with two enemies near, escaping beats healing in place. */
	@Test
	public void criticalAndOutnumberedEscapes() {
		UtilityPlanner p = new UtilityPlanner(new SeededRandom(1), 0);
		assertEquals(Goal.ESCAPE, p.decide(0, sit(2), 0));
		p.reset(100);
		assertNotEquals(Goal.ESCAPE, p.decide(200, sit(1), 0));
	}

	static Situation sit(int enemies) {
		return new Situation(true, 3, true, 3.0, 0.2, 1.0, true, true, false, false, false, false, false, true, false,
				false, false, false, false, enemies, false, true, 0.3, 0.45, 0.5);
	}
}
