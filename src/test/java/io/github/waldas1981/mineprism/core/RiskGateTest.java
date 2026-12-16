package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.agent.Agent;
import io.github.waldas1981.mineprism.core.agent.DeathMemory;
import io.github.waldas1981.mineprism.core.agent.RiskGate;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.diag.DecisionLog;
import io.github.waldas1981.mineprism.core.math.Box;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.EntityView;
import io.github.waldas1981.mineprism.core.model.ItemDescriptor;
import io.github.waldas1981.mineprism.core.model.Snapshot;
import org.junit.Test;

/**
 * Risk gate (worst 3 s of damage vs health before closing in) and death lessons ("don't die the same way twice").
 * Numbers: a diamond sword (7, speed 1.6) lands 4 full-charge crits of 10.5 in 60 ticks; against no armour that is
 * 42, against 20 armour / 8 toughness 4 × 3.2 = 12.8, against 20 armour / 0 toughness 4 × 4.3 = 17.2.
 */
public class RiskGateTest {
	static EntityView foe(int id, Vec3d pos, double armor, double absorption) {
		return new EntityView(id, "Foe" + id, EntityView.Kind.PLAYER, pos, Vec3d.ZERO, Box.ofCenterFeet(pos, 0.6, 1.8), 1.62,
				20, 20, absorption, armor, true, false, false, false, false, 0, false, false, Fixtures.sword("diamond", 7),
				ItemDescriptor.EMPTY, 180, 0);
	}

	static EntityView crystal(int id, Vec3d pos) {
		return new EntityView(id, "End Crystal", EntityView.Kind.END_CRYSTAL, pos, Vec3d.ZERO, Box.ofCenterFeet(pos, 2, 2),
				1, 1, 1, 0, 0, true, false, false, false, false, 0, false, false, ItemDescriptor.EMPTY, ItemDescriptor.EMPTY, 0,
				0);
	}

	static Fixtures.SelfBuilder naked() {
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder();
		sb.slot(0, Fixtures.sword("diamond", 7));
		return sb;
	}

	static Fixtures.SelfBuilder armoured() {
		Fixtures.SelfBuilder sb = naked();
		sb.armor = 20;
		sb.toughness = 8;
		return sb;
	}

	static RiskGate.Result assess(Fixtures.SelfBuilder sb, boolean exit, DeathMemory lessons, EntityView target,
			EntityView... others) {
		EntityView[] all = new EntityView[others.length + 1];
		all[0] = target;
		System.arraycopy(others, 0, all, 1, others.length);
		Snapshot snap = Fixtures.snapshot(1, sb.build(), new Fixtures.FakeWorld(), all);
		return RiskGate.assess(snap, target, exit, lessons);
	}

	static final Vec3d TEN = new Vec3d(0.5, 64, 10.5);

	@Test
	public void evenFightsGo() {
		RiskGate.Result r = assess(armoured(), true, null, foe(2, TEN, 20, 0));
		assertEquals(r.summary(), RiskGate.Verdict.GO, r.verdict());
		assertEquals(12.8, r.worstCase(), 0.1);
		assertTrue(r.summary(), r.reasons().get(0).equals("margin ok"));
		// Without toughness the margin fails (17.2 × 1.5 > 20), but the mirror match is a tied damage race: go.
		Fixtures.SelfBuilder sb = armoured();
		sb.toughness = 0;
		r = assess(sb, true, null, foe(2, TEN, 20, 0));
		assertEquals(r.summary(), RiskGate.Verdict.GO, r.verdict());
		assertTrue(r.summary(), r.reasons().get(0).startsWith("we win the damage race"));
	}

	@Test
	public void aFightThatKillsIsHeldOffWhileThereIsAWayOut() {
		RiskGate.Result r = assess(naked(), true, null, foe(2, TEN, 20, 0));
		assertEquals(r.summary(), RiskGate.Verdict.RETREAT, r.verdict());
		assertEquals(42, r.worstCase(), 0.1);
		assertTrue(r.summary(), r.reasons().get(0).equals("the worst case kills"));
		// Cornered: no exit, so fighting is the best option left.
		r = assess(naked(), false, null, foe(2, TEN, 20, 0));
		assertEquals(r.summary(), RiskGate.Verdict.GO, r.verdict());
		assertTrue(r.summary(), r.reasons().get(0).startsWith("no exit"));
	}

	@Test
	public void whatCanBeFixedInTimeIsFixedFirst() {
		Fixtures.SelfBuilder sb = naked();
		sb.slot(5, Fixtures.TOTEM);
		RiskGate.Result r = assess(sb, true, null, foe(2, TEN, 20, 0));
		assertEquals(r.summary(), RiskGate.Verdict.PREPARE, r.verdict());
		assertTrue(r.summary(), r.reasons().get(0).contains("totem"));
		// 6 m away there is no time to prepare: hold off.
		r = assess(sb, true, null, foe(2, new Vec3d(0.5, 64, 6.5), 20, 0));
		assertEquals(r.summary(), RiskGate.Verdict.RETREAT, r.verdict());
		// A totem already in hand turns the lethal hit into 1 health: go.
		sb.slot(5, ItemDescriptor.EMPTY);
		sb.slot(40, Fixtures.TOTEM);
		r = assess(sb, true, null, foe(2, TEN, 20, 0));
		assertEquals(r.summary(), RiskGate.Verdict.GO, r.verdict());
		assertTrue(r.totemInHand());
		// A golden apple for absorption, with time to eat it.
		Fixtures.SelfBuilder g = naked();
		g.slot(6, Fixtures.GAPPLE);
		r = assess(g, true, null, foe(2, TEN, 20, 0));
		assertEquals(r.summary(), RiskGate.Verdict.PREPARE, r.verdict());
		assertTrue(r.summary(), r.reasons().get(0).contains("golden apple"));
	}

	@Test
	public void aCrystalPutNextToUsCountsOursNextToThemDoesNot() {
		RiskGate.Result r = assess(armoured(), true, null, foe(2, TEN, 20, 0), crystal(9, new Vec3d(0.5, 64, 2.5)));
		assertEquals(r.summary(), RiskGate.Verdict.RETREAT, r.verdict());
		assertTrue(r.summary(), r.summary().contains("explosive in range"));
		EntityView near = foe(2, new Vec3d(0.5, 64, 6.5), 20, 0);
		r = assess(armoured(), true, null, near, crystal(9, new Vec3d(0.5, 64, 5.0)));
		assertEquals(r.summary(), RiskGate.Verdict.GO, r.verdict());
		assertTrue(r.summary(), !r.summary().contains("explosive"));
	}

	@Test
	public void stackedRisksTurnShortOfTheMarginIntoAHold() {
		// 20 armour, no toughness, opponent with 10 absorption: 17.2 worst, race lost (30/17.2 > 20/17.2), not lethal.
		Fixtures.SelfBuilder sb = armoured();
		sb.toughness = 0;
		RiskGate.Result r = assess(sb, true, null, foe(2, TEN, 20, 10));
		assertEquals(r.summary(), RiskGate.Verdict.GO, r.verdict());
		assertTrue(r.summary(), r.reasons().get(0).equals("short of the margin"));
		sb.food = 6;
		sb.slot(37, ItemDescriptor.builder("minecraft:diamond_leggings").count(1, 1).durability(450, 495)
				.armor("legs", 6, 2).build());
		r = assess(sb, true, null, foe(2, TEN, 20, 10));
		assertEquals(r.summary(), RiskGate.Verdict.RETREAT, r.verdict());
		assertTrue(r.summary(), r.summary().contains("food 6") && r.summary().contains("armour under 20 %"));
	}

	@Test
	public void deathCausesAreClassifiedFromTheLastLivingTick() {
		double inf = Double.POSITIVE_INFINITY;
		assertEquals(DeathMemory.Cause.VOID, DeathMemory.classify(new DeathMemory.Clues(true, 40, false, false, 3, inf, 1, 3)));
		assertEquals(DeathMemory.Cause.LAVA_FIRE,
				DeathMemory.classify(new DeathMemory.Clues(false, 0, true, true, 2, inf, 0, inf)));
		assertEquals(DeathMemory.Cause.EXPLOSION,
				DeathMemory.classify(new DeathMemory.Clues(false, 0, false, false, 9, 3.0, 1, 4)));
		assertEquals(DeathMemory.Cause.FALL, DeathMemory.classify(new DeathMemory.Clues(false, 23, false, false, 6, inf, 1, 3)));
		assertEquals(DeathMemory.Cause.OUTNUMBERED,
				DeathMemory.classify(new DeathMemory.Clues(false, 0, false, false, 4, inf, 2, 3)));
		assertEquals(DeathMemory.Cause.MELEE, DeathMemory.classify(new DeathMemory.Clues(false, 1.2, false, false, 4, inf, 1, 3)));
		assertEquals(DeathMemory.Cause.UNKNOWN, DeathMemory.classify(new DeathMemory.Clues(false, 0, false, false, 4, inf, 0, inf)));
	}

	@Test
	public void theSameDeathTwiceIsMadeHarder() {
		DeathMemory m = new DeathMemory();
		// Armoured mirror with toughness: margin ok (20 >= 12.8 x 1.5). Opponent has 10 absorption so the race is lost.
		Fixtures.SelfBuilder sb = armoured();
		sb.slot(6, Fixtures.GAPPLE);
		assertEquals(RiskGate.Verdict.GO, assess(sb, true, m, foe(2, TEN, 20, 10)).verdict());
		m.record(new DeathMemory.Clues(false, 0, false, false, 3, Double.POSITIVE_INFINITY, 1, 3)); // melee
		assertEquals(1.75, m.margin(), 1e-9);
		RiskGate.Result r = assess(sb, true, m, foe(2, TEN, 20, 10));
		assertEquals(r.summary(), RiskGate.Verdict.PREPARE, r.verdict());
		// Outnumbered: a second enemy at 9 m (half weight) keeps it non-lethal (19.2 < 20) and short of the margin.
		Fixtures.SelfBuilder plain = armoured();
		DeathMemory fresh = new DeathMemory();
		EntityView second = foe(3, new Vec3d(9.5, 64, 0.5), 20, 0);
		assertEquals(RiskGate.Verdict.GO, assess(plain, true, fresh, foe(2, TEN, 20, 0), second).verdict());
		fresh.record(new DeathMemory.Clues(false, 0, false, false, 3, Double.POSITIVE_INFINITY, 2, 3));
		r = assess(plain, true, fresh, foe(2, TEN, 20, 0), second);
		assertEquals(r.summary(), RiskGate.Verdict.RETREAT, r.verdict());
		assertTrue(r.summary(), r.reasons().get(0).contains("outnumbered"));
		// Explosions weigh more after each explosive death (max 2x).
		DeathMemory e = new DeathMemory();
		assertEquals(1.0, e.blastWeight(), 1e-9);
		for (int i = 0; i < 3; i++) e.record(new DeathMemory.Clues(false, 0, false, false, 3, 2, 1, 3));
		assertEquals(2.0, e.blastWeight(), 1e-9);
		assertEquals("explosion 3", e.summary());
	}

	@Test
	public void theAgentHoldsOffALethalFightAndRemembersHowItDied() {
		DecisionLog log = new DecisionLog(512);
		Agent agent = new Agent(new AgentConfig(), log);
		agent.start(0, 5);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = naked();
		String label = null;
		for (int t = 1; t <= 5; t++) label = agent.tick(Fixtures.snapshot(t, sb.build(), w, foe(2, TEN, 20, 0))).label();
		assertTrue(label, label != null && label.startsWith("disengage"));
		assertTrue(log.recent(512).stream().anyMatch(e -> e.summary().equals("risk gate: retreat")
				&& e.facts().contains("the worst case kills")));
		assertEquals(1, agent.riskCounts()[0]);
		// Death: the last living tick was in lava, so the autopsy says lava.
		sb.inLava = true;
		sb.onFire = true;
		sb.health = 3;
		agent.tick(Fixtures.snapshot(6, sb.build(), w, foe(2, TEN, 20, 0)));
		sb.health = 0;
		agent.tick(Fixtures.snapshot(7, sb.build(), w, foe(2, TEN, 20, 0)));
		agent.tick(Fixtures.snapshot(8, sb.build(), w, foe(2, TEN, 20, 0)));
		assertEquals(1, agent.deathMemory().count(DeathMemory.Cause.LAVA_FIRE));
		assertEquals(1, agent.deathMemory().total());
		assertTrue(log.recent(512).stream().anyMatch(e -> e.summary().equals("death autopsy: lava fire")));
		// The lessons survive a restart.
		agent.start(100, 6);
		assertEquals(1, agent.deathMemory().total());

		// With the gate off the same fight is chased.
		AgentConfig off = new AgentConfig();
		off.riskGate = false;
		Agent other = new Agent(off, new DecisionLog(64));
		other.start(0, 5);
		Fixtures.SelfBuilder sb2 = naked();
		for (int t = 1; t <= 5; t++) label = other.tick(Fixtures.snapshot(t, sb2.build(), w, foe(2, TEN, 20, 0))).label();
		assertTrue(label, label == null || !label.startsWith("disengage"));
	}
}
