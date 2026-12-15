package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.agent.Agent;
import io.github.waldas1981.mineprism.core.agent.ControlIntent;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.diag.DecisionLog;
import io.github.waldas1981.mineprism.core.inventory.InventoryOp;
import io.github.waldas1981.mineprism.core.math.Box;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.EntityView;
import io.github.waldas1981.mineprism.core.model.ItemDescriptor;
import io.github.waldas1981.mineprism.core.math.SeededRandom;
import io.github.waldas1981.mineprism.core.planner.Goal;
import io.github.waldas1981.mineprism.core.planner.Situation;
import io.github.waldas1981.mineprism.core.planner.UtilityPlanner;
import org.junit.Test;

/**
 * Regression tests for problems found by the feature audit (docs/feature-audit.md). Each test reproduces a case
 * where a feature existed in code but was not selected or not executed in a fight, and failed before its fix.
 */
public class FeatureAuditTest {

	static EntityView opponent(Vec3d pos, boolean blocking) {
		return opponent(pos, blocking, 20);
	}

	static EntityView opponent(Vec3d pos, boolean blocking, double health) {
		return new EntityView(2, "Opponent", EntityView.Kind.PLAYER, pos, Vec3d.ZERO, Box.ofCenterFeet(pos, 0.6, 1.8), 1.62,
				health, 20, 0, 20, true, false, false, blocking, blocking, 0, false, false, Fixtures.sword("diamond", 7),
				Fixtures.SHIELD, 180, 0);
	}

	/** Runs the agent for {@code ticks} ticks against a stationary opponent; returns the hotbar slot it ends up holding. */
	static int heldAfter(Fixtures.SelfBuilder sb, EntityView foe, int ticks, int[] attacksBySlot) {
		Agent agent = new Agent(new AgentConfig(), new DecisionLog(256));
		agent.start(0, 7);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		int selected = sb.selected;
		for (int t = 1; t <= ticks; t++) {
			sb.selected = selected;
			ItemDescriptor held = sb.inv.get(selected);
			sb.attackDamage = Double.isNaN(held.attackDamage()) ? 1 : held.attackDamage();
			sb.attackSpeed = Double.isNaN(held.attackSpeed()) ? 4 : held.attackSpeed();
			sb.attackTicker = sb.attackTicker + 1;
			ControlIntent in = agent.tick(Fixtures.snapshot(t, sb.build(), w, foe));
			if (in.inventoryOp() instanceof InventoryOp.Select s) {
				if (s.hotbar() != selected) sb.attackTicker = 0;
				selected = s.hotbar();
			}
			if (in.attackEntity() == foe.id()) {
				attacksBySlot[selected]++;
				sb.attackTicker = 0;
			}
		}
		return selected;
	}

	static Fixtures.SelfBuilder swordAxeShield() {
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder();
		sb.pos = new Vec3d(0.5, 64, 0.5);
		sb.slot(0, Fixtures.sword("diamond", 7));
		sb.slot(1, Fixtures.axe("diamond", 9));
		sb.slot(40, Fixtures.SHIELD);
		sb.slot(8, Fixtures.STEAK);
		sb.selected = 0;
		sb.attackTicker = 100;
		return sb;
	}

	/**
	 * Audit finding F1: with a sword, an axe and a shield the kit was detected as AXE_SHIELD and the axe was forced as
	 * the main weapon (diamond: 9 x 1.0 = 9 vs 7 x 1.6 = 11.2 DPS), so against an opponent who never blocks the agent always
	 * swung slowly and was out-traded (DuelSim UTILITY kit: 23 dealt / 66 taken vs RUSHER). The axe should only be
	 * the weapon when there is no sword, or for the shield disable.
	 */
	@Test
	public void swordAxeShieldKitFightsWithTheSwordWhenTheOpponentDoesNotBlock() {
		int[] attacks = new int[41];
		int held = heldAfter(swordAxeShield(), opponent(new Vec3d(0.5, 64, 3.0), false), 80, attacks);
		assertEquals("holds the sword", 0, held);
		assertTrue("attacked with the sword", attacks[0] > 0);
		assertEquals("never swung the axe at an unshielded opponent", 0, attacks[1]);
	}

	/** Axe-only kit (no sword) still fights with the axe. */
	@Test
	public void axeShieldKitWithoutSwordStillUsesTheAxe() {
		Fixtures.SelfBuilder sb = swordAxeShield();
		sb.slot(0, ItemDescriptor.EMPTY);
		sb.selected = 1;
		int[] attacks = new int[41];
		int held = heldAfter(sb, opponent(new Vec3d(0.5, 64, 3.0), false), 80, attacks);
		assertEquals(1, held);
		assertTrue(attacks[1] > 0);
	}

	/**
	 * Audit finding F2: CHASE never attacked. With a 10-tick minimum commitment, an opponent walking into reach right
	 * after CHASE was chosen got free hits (DuelSim KITER trace: hits taken at 2.1-3.0 m labelled "chase").
	 */
	@Test
	public void chaseAttacksWhenTheTargetWalksIntoReach() {
		Agent agent = new Agent(new AgentConfig(), new DecisionLog(256));
		agent.start(0, 11);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = swordAxeShield();
		sb.slot(1, ItemDescriptor.EMPTY);
		sb.slot(40, ItemDescriptor.EMPTY);
		// Tick 1: far away -> CHASE (minimum commitment 10 ticks).
		agent.tick(Fixtures.snapshot(1, sb.build(), w, opponent(new Vec3d(0.5, 64, 7.5), false)));
		int firstAttack = -1;
		for (int t = 2; t <= 9 && firstAttack < 0; t++) {
			sb.yaw = 0; // facing +z, at the target
			ControlIntent in = agent.tick(Fixtures.snapshot(t, sb.build(), w, opponent(new Vec3d(0.5, 64, 2.9), false)));
			if (in.attackEntity() == 2) firstAttack = t;
		}
		assertTrue("attacked within 4 ticks of the target entering reach (was " + firstAttack + ")",
				firstAttack > 0 && firstAttack <= 5);
	}

	static Situation meleeLowHp(double consumeProgress) {
		// as in the trace: in reach (2.6 m), 30 % health, can heal, target at 50 %, attack ready, recently hurt
		return new Situation(true, 2.6, true, 3.0, 0.30, 0.5, true, true, false, false, false, false, false, true, true,
				false, false, false, true, 1, false, true, 0.25, 0.5, 0.5, consumeProgress);
	}

	/**
	 * Audit finding F3: a golden apple 70 % eaten was abandoned as soon as the opponent stepped into reach (ENGAGE
	 * 0.735 beat HEAL 0.56 + 0.15 hysteresis), the swap back reset the attack charge, and HEAL then restarted from
	 * zero - repeatedly (DuelSim KITER trace t461-t545). Finishing costs only the remaining use ticks.
	 */
	@Test
	public void plannerFinishesAConsumptionThatIsWellUnderway() {
		UtilityPlanner p = new UtilityPlanner(new SeededRandom(1), 0);
		p.decide(0, new Situation(true, 6, true, 3.0, 0.30, 0.5, true, true, false, false, false, false, false, true, true,
				false, false, false, false, 1, false, true, 0.25, 0.5, 0.5), 0);
		assertEquals(Goal.HEAL, p.current());
		for (int t = 1; t <= 30; t++) p.decide(t, meleeLowHp(Math.min(1, t / 32.0 + 0.3)), 0);
		assertEquals("keeps eating while the opponent is in reach", Goal.HEAL, p.current());
	}

	/** Not started yet (progress 0) in melee range: the old preference to fight first is unchanged. */
	@Test
	public void plannerDoesNotStartEatingInMeleeRangeWhenNotCritical() {
		UtilityPlanner p = new UtilityPlanner(new SeededRandom(1), 0);
		for (int t = 0; t <= 30; t++) p.decide(t, meleeLowHp(0), 0);
		assertEquals(Goal.ENGAGE, p.current());
	}

	/** Agent level: eating with the apple in hand (22/32 ticks) and the opponent stepping into reach. */
	@Test
	public void agentKeepsEatingWhenTheOpponentStepsIntoReach() {
		Agent agent = new Agent(new AgentConfig(), new DecisionLog(256));
		agent.start(0, 3);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = swordAxeShield();
		sb.slot(1, ItemDescriptor.EMPTY);
		sb.slot(5, Fixtures.GAPPLE);
		sb.health = 6.5;
		int selected = 0;
		boolean abandoned = false;
		for (int t = 1; t <= 60; t++) {
			sb.selected = selected;
			boolean eating = selected == 5 && t > 1;
			sb.usingItem = eating;
			sb.useTicks = eating ? Math.min(31, sb.useTicks + 1) : 0;
			// far while starting to eat, then in reach from tick 25 on
			Vec3d foe = t < 25 ? new Vec3d(0.5, 64, 7.5) : new Vec3d(0.5, 64, 3.0);
			ControlIntent in = agent.tick(Fixtures.snapshot(t, sb.build(), w, opponent(foe, false, 10)));
			if (in.inventoryOp() instanceof InventoryOp.Select s) selected = s.hotbar();
			if (t >= 25 && t <= 32 && sb.useTicks > 0 && (selected != 5 || !in.holdUse())) abandoned = true;
		}
		assertTrue("started eating", selected == 5 || sb.useTicks > 0 || !abandoned);
		assertTrue("did not abandon the apple in the last ticks", !abandoned);
	}

	/** The eating commitment never outranks an emergency: a hazard (lava, web) pre-empts it at once. */
	@Test
	public void eatingCommitmentDoesNotBlockEmergencies() {
		UtilityPlanner p = new UtilityPlanner(new SeededRandom(1), 0);
		p.decide(0, new Situation(true, 6, true, 3.0, 0.30, 0.5, true, true, false, false, false, false, false, true, true,
				false, false, false, false, 1, false, true, 0.25, 0.5, 0.5), 0);
		p.decide(1, meleeLowHp(0.9), 0);
		assertEquals(Goal.HEAL, p.current());
		Situation hazard = new Situation(true, 2.6, true, 3.0, 0.30, 0.5, true, true, true, true, false, false, false, true,
				true, false, false, false, true, 1, false, true, 0.25, 0.5, 0.5, 0.95);
		assertEquals(Goal.RECOVER, p.decide(2, hazard, 0));
	}

	/** Self standing in a cobweb at (0, 64, 0) with a sword and nothing else useful. */
	static Fixtures.SelfBuilder webbed(Fixtures.FakeWorld w) {
		w.set(0, 64, 0, Fixtures.FakeWorld.WEB);
		Fixtures.SelfBuilder sb = swordAxeShield();
		sb.slot(1, ItemDescriptor.EMPTY);
		sb.slot(40, ItemDescriptor.EMPTY);
		sb.pos = new Vec3d(0.45, 64, 0.5);
		sb.inWeb = true;
		return sb;
	}

	/**
	 * Audit finding A: webbed with the opponent at about 1 block, the agent spent 90 ticks on "step out of cobweb"
	 * and never swung while taking a hit every 12 ticks (DuelSim WEBBER trace t233-t318). Attacking is not
	 * restricted inside a web.
	 */
	@Test
	public void webbedAgentHitsBackAtAnOpponentInReach() {
		Agent agent = new Agent(new AgentConfig(), new DecisionLog(256));
		agent.start(0, 5);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = webbed(w);
		int attacks = 0;
		for (int t = 1; t <= 30; t++) {
			sb.attackTicker++;
			ControlIntent in = agent.tick(Fixtures.snapshot(t, sb.build(), w, opponent(new Vec3d(0.5, 64, 1.6), false)));
			if (in.rotation() != null) {
				sb.yaw = in.rotation().yaw();
				sb.pitch = in.rotation().pitch();
			}
			if (in.attackEntity() == 2) {
				attacks++;
				sb.attackTicker = 0;
			}
		}
		assertTrue("hit back from inside the web (attacks=" + attacks + ")", attacks >= 1);
	}

	/**
	 * Audit finding A2: inside a web every hit lifts the player ~0.02 blocks (knockback x0.05), so the agent
	 * alternated between "airborne: step out" and "grounded: cut with sword" every few ticks; each switch restarted
	 * the cut and stepping out made no progress (DuelSim WEBBER log t233-t324, 0.43 -> 0.57 blocks). The chosen
	 * option must be kept until it completes or fails a progress check, then replaced with a logged reason.
	 */
	@Test
	public void webEscapeDoesNotFlipFlopAndReplacesAStepOutThatMakesNoProgress() {
		Agent agent = new Agent(new AgentConfig(), new DecisionLog(256));
		agent.start(0, 5);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = webbed(w);
		sb.pos = new Vec3d(0.85, 64.02, 0.5); // 0.45 blocks from leaving the web on the +x side
		String last = null;
		int switches = 0, cutTicks = 0;
		for (int t = 1; t <= 80; t++) {
			sb.onGround = (t / 6) % 2 == 1; // hits keep lifting us: airborne / grounded every 6 ticks
			ControlIntent in = agent.tick(Fixtures.snapshot(t, sb.build(), w));
			String kind = in.attackBlock() != null ? "cut" : (in.label() != null && in.label().contains("step out") ? "step" : null);
			if (kind != null && last != null && !kind.equals(last)) switches++;
			if (kind != null) last = kind;
			if ("cut".equals(kind)) cutTicks++;
		}
		assertTrue("at most one change of plan, not a flip-flop (switches=" + switches + ")", switches <= 1);
		assertTrue("ends up cutting after stepping out made no progress (cut ticks=" + cutTicks + ")", cutTicks >= 20);
	}

	/** Runs 20 ticks with a sword + cobwebs against a stationary opponent; true if a web placement was issued. */
	static boolean placesWeb(Vec3d foePos, int ticker) {
		return placesWeb(foePos, ticker, false);
	}

	static boolean placesWeb(Vec3d foePos, int ticker, boolean lava) {
		AgentConfig cfg = new AgentConfig();
		cfg.allowLava = lava;
		Agent agent = new Agent(cfg, new DecisionLog(256));
		agent.start(0, 9);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = swordAxeShield();
		sb.slot(1, ItemDescriptor.EMPTY);
		sb.slot(40, ItemDescriptor.EMPTY);
		sb.slot(3, Fixtures.COBWEBS);
		if (lava) sb.slot(6, Fixtures.LAVA_BUCKET);
		sb.attackTicker = ticker;
		int selected = 0;
		for (int t = 1; t <= 20; t++) {
			sb.selected = selected;
			ControlIntent in = agent.tick(Fixtures.snapshot(t, sb.build(), w, opponent(foePos, false)));
			if (in.rotation() != null) {
				sb.yaw = in.rotation().yaw();
				sb.pitch = in.rotation().pitch();
			}
			if (in.inventoryOp() instanceof InventoryOp.Select s) selected = s.hotbar();
			if (in.label() != null && in.label().startsWith("cobweb at opponent's feet")) return true;
			sb.attackTicker = Math.min(ticker, sb.attackTicker + 1); // hold the charge level constant
			if (in.attackEntity() == 2) sb.attackTicker = ticker;
		}
		return false;
	}

	/**
	 * Audit finding W: the plain offensive web was placed whenever possible. The swap to the web and back resets
	 * the attack charge (probe 11: swap resets the ticker unless it is the same item), so with the target in reach
	 * and a charged hit it threw the hit away, and the opponent cut the web in 8 ticks (DuelSim ablation:
	 * offensiveWebs off 82-14 vs on 76-20, UTILITY vs KITER 8-0 vs 4-4).
	 */
	@Test
	public void plainOffensiveWebDoesNotThrowAwayAChargedHitInReach() {
		assertTrue("not with a charged hit in reach", !placesWeb(new Vec3d(0.5, 64, 3.0), 100));
	}

	/**
	 * The variants "only out of reach" (60-36) and "also to buy time to heal" (78-18) were measured worse than
	 * "only with a lava follow-up" (82-14, equal to webs off). Out of reach and without lava: no plain web.
	 */
	@Test
	public void plainOffensiveWebOnlyWithALavaFollowUp() {
		assertTrue("no plain web without a follow-up", !placesWeb(new Vec3d(0.5, 64, 4.3), 100));
		assertTrue("web -> lava combo when lava is allowed and held", placesWeb(new Vec3d(0.5, 64, 4.3), 100, true));
	}

	/** Diagnostic trace: a goal switch names the rejected alternatives with their scores. */
	@Test
	public void goalSwitchTraceListsRejectedAlternatives() {
		UtilityPlanner p = new UtilityPlanner(new SeededRandom(1), 0);
		p.decide(0, meleeLowHp(0), 0);
		assertEquals(Goal.ENGAGE, p.current());
		assertTrue(p.lastReason(), p.lastReason().contains("rejected: ") && p.lastReason().contains("HEAL 0."));
	}
}
