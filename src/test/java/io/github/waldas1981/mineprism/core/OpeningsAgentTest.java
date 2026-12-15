package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.agent.Agent;
import io.github.waldas1981.mineprism.core.agent.ControlIntent;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.diag.DecisionLog;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.CombatEvent;
import io.github.waldas1981.mineprism.core.model.EntityView;
import io.github.waldas1981.mineprism.core.planner.Goal;
import io.github.waldas1981.mineprism.core.tactics.OpeningStats;
import io.github.waldas1981.mineprism.core.tactics.Openings;
import org.junit.Test;

/** The openings inside the running agent: toggles, master switch, survival priority, event input, latency. */
public class OpeningsAgentTest {
	private static final int ID = 2;

	private static Fixtures.SelfBuilder armed(double health) {
		Fixtures.SelfBuilder b = new Fixtures.SelfBuilder();
		b.slot(0, Fixtures.sword("diamond", 7));
		b.slot(1, Fixtures.GAPPLE);
		b.health = health;
		return b;
	}

	/** A low opponent with a visible totem who popped one at tick 5; runs {@code ticks} ticks. */
	private static Agent fightAfterTotemPop(AgentConfig c, double ourHealth, int ticks, DecisionLog log) {
		Agent a = new Agent(c, log);
		a.start(0, 3);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = armed(ourHealth);
		for (int t = 1; t <= ticks; t++) {
			EntityView foe = new EntityView(ID, "Enemy", EntityView.Kind.PLAYER, new Vec3d(0.5, 64, 3), Vec3d.ZERO,
					io.github.waldas1981.mineprism.core.math.Box.ofCenterFeet(new Vec3d(0.5, 64, 3), 0.6, 1.8), 1.62, 2, 20, 0,
					10, true, false, false, false, false, 0, false, false, Fixtures.sword("diamond", 7), Fixtures.TOTEM, 180, 0);
			if (t == 5) a.observe(CombatEvent.of(t, CombatEvent.Kind.TOTEM_POP, ID, foe.pos()));
			ControlIntent in = a.tick(Fixtures.snapshot(t, sb.build(), w, foe));
			if (in.rotation() != null) {
				sb.yaw = in.rotation().yaw();
				sb.pitch = in.rotation().pitch();
			}
		}
		return a;
	}

	@Test
	public void totemPopIsObservedAndActedOnWithinOneTick() {
		DecisionLog log = new DecisionLog(512);
		Agent a = fightAfterTotemPop(new AgentConfig(), 20, 12, log);
		assertEquals(1, a.fightMemory().totemsPopped());
		OpeningStats.Counter c = a.openingStats().get(Openings.TOTEM);
		assertNotNull(c);
		assertTrue(c.episodes >= 1);
		assertTrue(c.actedEpisodes >= 1);
		assertTrue("acted on within a tick of detection, was " + c.meanLatency(), c.meanLatency() <= 1.0);
		assertTrue(log.recent(512).stream().anyMatch(e -> e.summary().startsWith("opening #64")));
	}

	@Test
	public void disabledTechniqueIsDetectedButNotActedOn() {
		AgentConfig c = new AgentConfig();
		c.setTechniqueEnabled("totem-follow-up", false);
		Agent a = fightAfterTotemPop(c, 20, 12, new DecisionLog(512));
		OpeningStats.Counter t = a.openingStats().get(Openings.TOTEM);
		assertTrue(t.episodes >= 1);
		assertEquals(0, t.actedEpisodes);
		assertNotEquals(Integer.valueOf(Openings.TOTEM), a.activeOpening() == null ? null : a.activeOpening().id());
	}

	@Test
	public void masterSwitchOffMeansNoOpenings() {
		AgentConfig c = new AgentConfig();
		c.useOpenings = false;
		Agent a = fightAfterTotemPop(c, 20, 12, new DecisionLog(512));
		assertTrue(a.openingStats().all().isEmpty());
		assertNull(a.activeOpening());
	}

	@Test
	public void survivalGoalsAreNotOverriddenByAnOpening() {
		// We are nearly dead with a gapple in the hotbar: healing/escaping must win over the totem follow-up.
		Agent a = fightAfterTotemPop(new AgentConfig(), 3, 12, new DecisionLog(512));
		assertNotEquals(Goal.ENGAGE, a.goal());
		OpeningStats.Counter t = a.openingStats().get(Openings.TOTEM);
		assertTrue("openings are only evaluated inside engage", t == null || t.actedEpisodes == 0);
	}

	@Test
	public void techniqueTogglesPersist() {
		AgentConfig c = new AgentConfig();
		c.setTechniqueEnabled("whiff-punish", false);
		c.setTechniqueEnabled("force-pearl", false);
		c.setTechniqueEnabled("whiff-punish", true);
		AgentConfig back = new AgentConfig();
		back.read(c.toProperties());
		assertTrue(back.techniqueEnabled("whiff-punish"));
		assertTrue(!back.techniqueEnabled("force-pearl"));
		assertTrue(back.techniqueEnabled("unknown-id"));
	}

	/**
	 * 26.3 (probe round 16): LivingEntity.applyItemBlocking -> Player.blockUsingItem disables the shield whenever a
	 * living attacker's blocked hit dealt damage and its weapon has disable_blocking_for_seconds > 0. Attack charge
	 * does not matter, so waiting for a full axe charge (about 18 t after the swap) wastes most shield windows.
	 * Reproduced in DuelSim: zero shield disables against a shield-holding opponent before the fix.
	 */
	@Test
	public void justSwappedAxeStillSwingsAtARaisedShield() {
		Agent a = new Agent(new AgentConfig(), new DecisionLog(256));
		a.start(0, 3);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder();
		sb.slot(0, Fixtures.axe("diamond", 9));
		sb.slot(1, Fixtures.sword("diamond", 7));
		sb.slot(40, Fixtures.SHIELD);
		sb.selected = 0;
		sb.attackDamage = 9;
		sb.attackSpeed = 1.0;
		int axeSwings = 0;
		for (int t = 1; t <= 40; t++) {
			sb.attackTicker = 2; // just swapped: strength about 0.13 for an axe
			EntityView foe = new EntityView(ID, "Enemy", EntityView.Kind.PLAYER, new Vec3d(0.5, 64, 3), Vec3d.ZERO,
					io.github.waldas1981.mineprism.core.math.Box.ofCenterFeet(new Vec3d(0.5, 64, 3), 0.6, 1.8), 1.62, 20, 20, 0,
					20, true, false, false, true, true, 0, false, false, Fixtures.sword("diamond", 7), Fixtures.SHIELD, 180, 0);
			ControlIntent in = a.tick(Fixtures.snapshot(t, sb.build(), w, foe));
			if (in.rotation() != null) {
				sb.yaw = in.rotation().yaw();
				sb.pitch = in.rotation().pitch();
			}
			if (in.attackEntity() == ID && sb.selected == 0) axeSwings++;
			if (in.inventoryOp() instanceof io.github.waldas1981.mineprism.core.inventory.InventoryOp.Select sel) {
				sb.selected = sel.hotbar();
				boolean axe = sb.selected == 0;
				sb.attackDamage = axe ? 9 : 7;
				sb.attackSpeed = axe ? 1.0 : 1.6;
			}
		}
		assertTrue("the axe never swung at the raised shield while under-charged", axeSwings >= 1);
	}
}
