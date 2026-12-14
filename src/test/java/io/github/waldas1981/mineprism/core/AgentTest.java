package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.agent.Agent;
import io.github.waldas1981.mineprism.core.agent.ControlIntent;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.diag.DecisionLog;
import io.github.waldas1981.mineprism.core.inventory.InventoryOp;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.EntityView;
import io.github.waldas1981.mineprism.core.model.SelfView;
import io.github.waldas1981.mineprism.core.planner.Goal;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class AgentTest {
	private static Agent agent(AgentConfig c) {
		return new Agent(c, new DecisionLog(256));
	}

	private static Fixtures.SelfBuilder armed() {
		Fixtures.SelfBuilder b = new Fixtures.SelfBuilder();
		b.slot(0, Fixtures.sword("diamond", 7));
		return b;
	}

	@Test
	public void stoppedOrPausedAgentProducesNeutralIntent() {
		Agent a = agent(new AgentConfig());
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		EntityView enemy = Fixtures.player(2, "Enemy", new Vec3d(0.5, 64, 3), 20);
		assertTrue(a.tick(Fixtures.snapshot(1, armed().build(), w, enemy)).isNeutral());
		a.start(1, 5);
		assertFalse(a.tick(Fixtures.snapshot(2, armed().build(), w, enemy)).isNeutral());
		a.pause(3, "test");
		assertTrue(a.tick(Fixtures.snapshot(4, armed().build(), w, enemy)).isNeutral());
		a.resume(5);
		a.stop(6, "test");
		assertEquals(Agent.State.STOPPED, a.state());
		assertTrue(a.tick(Fixtures.snapshot(7, armed().build(), w, enemy)).isNeutral());
	}

	@Test
	public void attacksChargedTargetInReachWhenAimed() {
		AgentConfig c = new AgentConfig();
		c.useCrits = false;
		c.useStrafing = false;
		Agent a = agent(c);
		a.start(0, 11);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = armed();
		boolean attacked = false;
		double yaw = 0, pitch = 0;
		for (int t = 1; t < 60 && !attacked; t++) {
			sb.yaw = yaw;
			sb.pitch = pitch;
			EntityView enemy = Fixtures.player(2, "Enemy", new Vec3d(0.5, 64, 3.0), 20);
			ControlIntent i = a.tick(Fixtures.snapshot(t, sb.build(), w, enemy));
			if (i.rotation() != null) {
				yaw = i.rotation().yaw();
				pitch = i.rotation().pitch();
			}
			if (i.attackEntity() == 2) attacked = true;
		}
		assertTrue("agent should land an attack within 60 ticks", attacked);
		assertEquals(Goal.ENGAGE, a.goal());
	}

	@Test
	public void doesNotSwingIntoInvulnerabilityFramesOrUncharged() {
		AgentConfig c = new AgentConfig();
		c.useCrits = false;
		c.useStrafing = false;
		Agent a = agent(c);
		a.start(0, 11);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = armed();
		sb.yaw = 0;
		sb.pitch = 20; // already looking at the target's body
		for (int t = 1; t < 40; t++) {
			EntityView enemy = Fixtures.player(2, "Enemy", new Vec3d(0.5, 64, 2.5), Vec3d.ZERO, 20, 8);
			ControlIntent i = a.tick(Fixtures.snapshot(t, sb.build(), w, enemy));
			assertEquals("hurtTime 8 → no attack", -1, i.attackEntity());
		}
		sb.attackTicker = 2; // not charged
		for (int t = 40; t < 60; t++) {
			EntityView enemy = Fixtures.player(2, "Enemy", new Vec3d(0.5, 64, 2.5), 20);
			ControlIntent i = a.tick(Fixtures.snapshot(t, sb.build(), w, enemy));
			assertEquals("uncharged → no attack", -1, i.attackEntity());
		}
	}

	@Test
	public void foreignScreenAndDeathAreHandled() {
		AgentConfig c = new AgentConfig();
		Agent a = agent(c);
		a.start(0, 1);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = armed();
		sb.screenOpen = true;
		ControlIntent i = a.tick(Fixtures.snapshot(1, sb.build(), w, Fixtures.player(2, "E", new Vec3d(0.5, 64, 3), 20)));
		assertTrue("no input while a screen is open", i.isNeutral());
		assertEquals(Agent.State.RUNNING, a.state());
		sb.screenOpen = false;
		sb.health = 0;
		i = a.tick(Fixtures.snapshot(2, sb.build(), w));
		assertTrue(i.isNeutral());
		assertEquals("stopOnDeath default", Agent.State.STOPPED, a.state());
	}

	@Test
	public void chasesDistantTargetAlongPath() {
		Agent a = agent(new AgentConfig());
		a.start(0, 2);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		// Wall between us and the target forces a path.
		for (int x = -3; x <= 3; x++) for (int y = 64; y <= 66; y++) w.set(x, y, 5, Fixtures.FakeWorld.STONE);
		w.losBlocked = true;
		ControlIntent i = a.tick(Fixtures.snapshot(1, armed().build(), w, Fixtures.player(2, "E", new Vec3d(0.5, 64, 15), 20)));
		assertEquals(Goal.CHASE, a.goal());
		assertTrue(i.forward() || i.left() || i.right());
		assertTrue(a.replans() >= 1);
	}

	@Test
	public void movesTotemToOffhandBeforeFightingAndFreezesMovementDuringClick() {
		AgentConfig c = new AgentConfig();
		c.totemPolicy = AgentConfig.TotemPolicy.ALWAYS_OFFHAND;
		Agent a = agent(c);
		a.start(0, 3);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = armed();
		sb.slot(20, Fixtures.TOTEM);
		ControlIntent found = null;
		for (int t = 1; t < 30 && found == null; t++) {
			ControlIntent i = a.tick(Fixtures.snapshot(t, sb.build(), w, Fixtures.player(2, "E", new Vec3d(0.5, 64, 12), 20)));
			if (i.inventoryOp() instanceof InventoryOp.Swap) found = i;
		}
		assertNotNull(found);
		assertEquals(new InventoryOp.Swap(20, 40), found.inventoryOp());
		assertFalse(found.forward() || found.back() || found.left() || found.right() || found.jump());
	}

	@Test
	public void sameSeedSameIntents() {
		assertEquals(trace(77), trace(77));
	}

	private static List<String> trace(long seed) {
		Agent a = agent(new AgentConfig());
		a.start(0, seed);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = armed();
		List<String> out = new ArrayList<>();
		double yaw = 0, pitch = 0;
		for (int t = 1; t < 120; t++) {
			sb.yaw = yaw;
			sb.pitch = pitch;
			sb.attackTicker = t % 15;
			double ex = Math.sin(t / 10.0) * 3;
			EntityView enemy = Fixtures.player(2, "E", new Vec3d(ex, 64, 4), 20);
			ControlIntent i = a.tick(Fixtures.snapshot(t, sb.build(), w, enemy));
			if (i.rotation() != null) {
				yaw = i.rotation().yaw();
				pitch = i.rotation().pitch();
			}
			out.add(i.toString());
		}
		return out;
	}

	@Test
	public void healsWhenLowAndOutOfReach() {
		Agent a = agent(new AgentConfig());
		a.start(0, 4);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = armed();
		sb.slot(1, Fixtures.GAPPLE);
		sb.health = 6;
		boolean held = false;
		for (int t = 1; t < 30; t++) {
			SelfView s = sb.build();
			ControlIntent i = a.tick(Fixtures.snapshot(t, s, w, Fixtures.player(2, "E", new Vec3d(0.5, 64, 12), 20)));
			if (i.inventoryOp() instanceof InventoryOp.Select sel) sb.selected = sel.hotbar();
			if (i.holdUse()) held = true;
		}
		assertEquals(Goal.HEAL, a.goal());
		assertTrue("should select the golden apple and hold use", held);
		assertEquals(1, sb.selected);
	}
}
