package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.agent.Agent;
import io.github.waldas1981.mineprism.core.agent.TargetSelector;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.diag.DecisionLog;
import io.github.waldas1981.mineprism.core.math.Box;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.EntityView;
import io.github.waldas1981.mineprism.core.model.ItemDescriptor;
import io.github.waldas1981.mineprism.core.model.Snapshot;
import io.github.waldas1981.mineprism.core.practice.PracticeSession;
import io.github.waldas1981.mineprism.core.practice.PracticeSession.Observation;
import io.github.waldas1981.mineprism.core.practice.PracticeSession.Outcome;
import io.github.waldas1981.mineprism.core.practice.PracticeSetup;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;

/** Practice mode: drill commands, target restriction to practice mobs, and every end condition of a drill. */
public class PracticeTest {
	private static EntityView mob(int id, String name, EntityView.Kind kind, Vec3d pos) {
		return new EntityView(id, name, kind, pos, Vec3d.ZERO, Box.ofCenterFeet(pos, 0.6, 1.95), 1.74, 20, 20, 0, 2, true,
				false, false, false, false, 0, false, false, ItemDescriptor.EMPTY, ItemDescriptor.EMPTY, 0, 0);
	}

	// ---- commands ----

	@Test
	public void mobFightSummonsNamedTaggedMobsInFrontOfThePlayer() {
		PracticeSetup s = new PracticeSetup();
		s.opponent = PracticeSetup.Opponent.HUSK;
		s.count = 3;
		s.mobAi = false;
		s.armor = PracticeSetup.Armor.DIAMOND;
		s.kit = PracticeSetup.Kit.NONE;
		List<String> c = s.mobFightCommands("Steve");
		assertEquals("kill @e[tag=mineprism_practice]", c.get(0));
		List<String> summons = c.stream().filter(x -> x.contains("summon")).toList();
		assertEquals(3, summons.size());
		assertEquals("execute as Steve at @s rotated ~ 0 run summon minecraft:husk ^-2.0 ^ ^6 {Tags:[\"mineprism_practice\"],"
				+ "CustomName:\"MinePrism Dummy\",CustomNameVisible:1b,PersistenceRequired:1b,NoAI:1b}", summons.get(0));
		assertTrue(summons.get(1).contains(" ^0.0 ^ ^6 "));
		assertTrue(summons.get(2).contains(" ^2.0 ^ ^6 "));
		assertEquals(4, c.stream().filter(x -> x.startsWith("item replace entity @e[tag=mineprism_practice] armor.")
				&& x.contains("minecraft:diamond_")).count());
		assertTrue(c.contains("effect give @e[tag=mineprism_practice] minecraft:fire_resistance infinite 0 true"));
		assertFalse("kit NONE gives nothing", c.stream().anyMatch(x -> x.startsWith("give")));
	}

	@Test
	public void movingMobsHaveNoNoAiTagAndCountIsClamped() {
		PracticeSetup s = new PracticeSetup();
		s.count = 9;
		s.timeLimitSeconds = 1;
		s.validate();
		assertEquals(3, s.count);
		assertEquals(10, s.timeLimitSeconds);
		s.count = 1;
		List<String> c = s.mobFightCommands("Alex");
		String summon = c.stream().filter(x -> x.contains("summon")).findFirst().orElseThrow();
		assertTrue(summon.contains("summon minecraft:zombie ^0.0 ^ ^6 "));
		assertFalse(summon.contains("NoAI"));
	}

	@Test
	public void kitsAreAdditiveGiveCommands() {
		PracticeSetup s = new PracticeSetup();
		s.kit = PracticeSetup.Kit.SWORD;
		assertTrue(s.kitCommands("P").contains("give P minecraft:diamond_sword"));
		assertFalse(s.kitCommands("P").contains("give P minecraft:water_bucket"));
		s.kit = PracticeSetup.Kit.CLUTCH;
		assertTrue(s.kitCommands("P").contains("give P minecraft:water_bucket"));
		assertTrue(s.kitCommands("P").contains("give P minecraft:cobblestone 64"));
		s.kit = PracticeSetup.Kit.FULL;
		List<String> full = s.kitCommands("P");
		assertTrue(full.contains("give P minecraft:mace"));
		assertTrue(full.contains("give P minecraft:cobweb 8"));
		assertTrue(full.stream().allMatch(x -> x.startsWith("give P minecraft:")));
		assertFalse("nothing clears the inventory", full.stream().anyMatch(x -> x.startsWith("clear")));
	}

	@Test
	public void fallAndEdgeDrillsAlwaysBringAClutchItem() {
		PracticeSetup s = new PracticeSetup();
		s.kit = PracticeSetup.Kit.NONE;
		List<String> fall = s.fallCommands("P");
		assertTrue(fall.contains("give P minecraft:water_bucket"));
		assertEquals("execute as P at @s run tp @s ~ ~25 ~", fall.get(fall.size() - 1));
		List<String> edge = s.edgeCommands("P", 10, 64, -3);
		assertTrue(edge.contains("give P minecraft:cobblestone 16"));
		assertTrue(edge.contains("fill 9 93 -4 11 93 -2 minecraft:stone"));
		assertTrue(edge.contains("tp P 11.3 94 -2.5 90 10"));
		assertEquals("fill 4 89 -9 16 96 3 minecraft:air", PracticeSetup.edgeCleanupCommand(10, 64, -3));
		s.kit = PracticeSetup.Kit.CLUTCH;
		assertEquals(1, s.fallCommands("P").stream().filter(x -> x.contains("water_bucket")).count());
	}

	@Test
	public void playerNamesThatCouldInjectCommandTextAreRefused() {
		assertTrue(PracticeSetup.validPlayerName("Steve_123"));
		assertFalse(PracticeSetup.validPlayerName("a b"));
		assertFalse(PracticeSetup.validPlayerName("x\" run kill @e"));
		assertFalse(PracticeSetup.validPlayerName("abcdefghijklmnopq"));
		assertFalse(PracticeSetup.validPlayerName(null));
	}

	// ---- targeting ----

	@Test
	public void practiceTargetModeFightsOnlyPracticeMobs() {
		AgentConfig c = new AgentConfig();
		c.targetMode = AgentConfig.TargetMode.PRACTICE_DUMMY;
		var self = new Fixtures.SelfBuilder().build();
		EntityView player = Fixtures.player(2, "Friend", new Vec3d(1.5, 64, 0.5), 20);
		EntityView wild = mob(3, "Zombie", EntityView.Kind.HOSTILE, new Vec3d(2.5, 64, 0.5));
		EntityView dummy = mob(4, PracticeSetup.DUMMY_NAME, EntityView.Kind.HOSTILE, new Vec3d(6.5, 64, 0.5));
		EntityView golem = mob(5, PracticeSetup.DUMMY_NAME, EntityView.Kind.NEUTRAL, new Vec3d(9.5, 64, 0.5));
		EntityView fakePlayer = Fixtures.player(6, PracticeSetup.DUMMY_NAME, new Vec3d(1.0, 64, 0.5), 20);
		Snapshot s = Fixtures.snapshot(1, self, new Fixtures.FakeWorld(), player, wild, dummy, golem, fakePlayer);
		assertFalse(TargetSelector.eligible(player, c, s));
		assertFalse(TargetSelector.eligible(wild, c, s));
		assertFalse("a player named like a dummy is never a practice target", TargetSelector.eligible(fakePlayer, c, s));
		assertTrue(TargetSelector.eligible(dummy, c, s));
		assertTrue("neutral practice mobs (iron golem) count too", TargetSelector.eligible(golem, c, s));
		assertEquals(4, TargetSelector.select(s, c, -1).id());
		c.targetMode = AgentConfig.TargetMode.NEAREST_LIVING;
		assertEquals("NEAREST_LIVING would pick the closest player", 6, TargetSelector.select(s, c, -1).id());
	}

	@Test
	public void practiceTargetModeSurvivesSaveAndLoad() throws java.io.IOException {
		AgentConfig c = new AgentConfig();
		c.targetMode = AgentConfig.TargetMode.PRACTICE_DUMMY;
		java.io.StringWriter w = new java.io.StringWriter();
		c.save(w);
		AgentConfig back = AgentConfig.load(new java.io.StringReader(w.toString()));
		assertEquals(AgentConfig.TargetMode.PRACTICE_DUMMY, back.targetMode);
	}

	// ---- sessions ----

	private static PracticeSession session(PracticeSetup.Drill drill) {
		PracticeSetup s = new PracticeSetup();
		s.drill = drill;
		s.timeLimitSeconds = 30;
		return new PracticeSession(s, 100, 20f, 64.0, Map.of("attacks", 5L), Map.of());
	}

	@Test
	public void mobFightIsWonWhenTheMobsAppearedAndAllDied() {
		PracticeSession p = session(PracticeSetup.Drill.MOB_FIGHT);
		p.update(new Observation(101, 20, false, 64, true, false, 0));
		assertEquals("mobs not there yet is not a win", Outcome.RUNNING, p.outcome());
		p.update(new Observation(103, 20, false, 64, true, false, 2));
		p.update(new Observation(200, 15, false, 64, true, false, 1));
		assertTrue(p.running());
		p.update(new Observation(260, 16, false, 64, true, false, 0));
		assertEquals(Outcome.WON, p.outcome());
		Map<String, Long> after = new LinkedHashMap<>();
		after.put("attacks", 17L);
		after.put("w-taps", 0L);
		List<String> r = p.report(after, Map.of("melee", 12L));
		assertTrue(r.get(0), r.get(0).startsWith("Practice mob fight: WON - 2 practice mobs defeated"));
		assertTrue(r.get(1), r.get(1).contains("Time 8.0 s. Health 20.0 -> 16.0 (lowest 15.0)"));
		assertEquals("Technique counters: attacks x12.", r.get(2));
		assertEquals("Actions: melee x12.", r.get(3));
	}

	@Test
	public void mobFightWithoutMobsIsASetupFailureAndDeathAndTimeEndIt() {
		PracticeSession p = session(PracticeSetup.Drill.MOB_FIGHT);
		p.update(new Observation(150, 20, false, 64, true, false, 0));
		assertTrue(p.running());
		p.update(new Observation(161, 20, false, 64, true, false, 0));
		assertEquals(Outcome.SETUP_FAILED, p.outcome());

		PracticeSession d = session(PracticeSetup.Drill.MOB_FIGHT);
		d.update(new Observation(110, 20, false, 64, true, false, 1));
		d.update(new Observation(300, 0, true, 64, true, false, 1));
		assertEquals(Outcome.DIED, d.outcome());

		PracticeSession t = session(PracticeSetup.Drill.MOB_FIGHT);
		t.update(new Observation(110, 20, false, 64, true, false, 1));
		t.update(new Observation(700, 20, false, 64, true, false, 1));
		assertTrue(t.running());
		t.update(new Observation(701, 20, false, 64, true, false, 1));
		assertEquals(Outcome.TIME_UP, t.outcome());
	}

	@Test
	public void fallDrillNeedsTheTeleportThenSurvivesAfterSettling() {
		PracticeSession p = session(PracticeSetup.Drill.FALL_CLUTCH);
		p.update(new Observation(101, 20, false, 64, true, false, 0));
		assertTrue("still on the ground before the teleport", p.running());
		p.update(new Observation(102, 20, false, 89, false, false, 0));
		long t = 103;
		for (double y = 88; y > 64; y -= 2) p.update(new Observation(t++, 20, false, y, false, false, 0));
		assertTrue(p.running());
		for (int i = 0; i < 15; i++) p.update(new Observation(t++, 20, false, 64, false, true, 0));
		assertTrue("15 ticks in water is the settle time", p.running());
		p.update(new Observation(t, 20, false, 64, false, true, 0));
		assertEquals(Outcome.SURVIVED, p.outcome());
		assertTrue(p.report(Map.of(), Map.of()).get(0).contains("landed after 25 blocks"));

		PracticeSession none = session(PracticeSetup.Drill.FALL_CLUTCH);
		none.update(new Observation(161, 20, false, 64, true, false, 0));
		assertEquals(Outcome.SETUP_FAILED, none.outcome());
	}

	@Test
	public void edgeDrillHitsOnceAfterStandingThenJudgesCatchOrFall() {
		PracticeSession p = session(PracticeSetup.Drill.EDGE_KNOCKBACK);
		assertEquals(94.0, p.platformTop(), 1e-9);
		long t = 101;
		p.update(new Observation(t++, 20, false, 64, true, false, 0)); // teleport not applied yet
		for (int i = 0; i < 10; i++) {
			p.update(new Observation(t++, 20, false, 94, true, false, 0));
			assertFalse("no hit before 10 ticks standing", p.takeKnockback());
		}
		p.update(new Observation(t++, 20, false, 94, true, false, 0));
		assertTrue(p.takeKnockback());
		assertFalse("the hit is applied once", p.takeKnockback());
		for (int i = 0; i < 12; i++) p.update(new Observation(t++, 20, false, 93.5 - i * 0.2, false, false, 0));
		for (int i = 0; i < 16; i++) p.update(new Observation(t++, 20, false, 92.0, true, false, 0));
		assertEquals(Outcome.SURVIVED, p.outcome());
		assertTrue(p.report(Map.of(), Map.of()).get(0).contains("caught 2.0 blocks below the platform"));

		PracticeSession f = session(PracticeSetup.Drill.EDGE_KNOCKBACK);
		t = 101;
		for (int i = 0; i < 11; i++) f.update(new Observation(t++, 20, false, 94, true, false, 0));
		assertTrue(f.takeKnockback());
		for (double y = 93.8; f.running() && y > 80; y -= 0.5) f.update(new Observation(t++, 20, false, y, false, false, 0));
		assertEquals(Outcome.FELL, f.outcome());

		PracticeSession never = session(PracticeSetup.Drill.EDGE_KNOCKBACK);
		never.update(new Observation(161, 20, false, 64, true, false, 0));
		assertEquals(Outcome.SETUP_FAILED, never.outcome());
	}

	@Test
	public void abortEndsOnlyARunningSession() {
		PracticeSession p = session(PracticeSetup.Drill.MOB_FIGHT);
		p.abort(140, "ended from the panel");
		assertEquals(Outcome.ABORTED, p.outcome());
		p.update(new Observation(150, 0, true, 64, true, false, 0));
		assertEquals("a finished session ignores later ticks", Outcome.ABORTED, p.outcome());
		assertTrue(p.report(Map.of(), Map.of()).get(0).endsWith("ABORTED - ended from the panel"));
	}

	// ---- counters ----

	@Test
	public void actionKeysGroupTheDecisionLogByTechnique() {
		assertEquals("block clutch", DecisionLog.actionKey("Block clutch: catch (2 blocks)"));
		assertEquals("w-tap", DecisionLog.actionKey("w-tap"));
		assertEquals("opening #68 force gapple", DecisionLog.actionKey("opening #68 force gapple -> press"));
		assertEquals("?", DecisionLog.actionKey(""));
		DecisionLog log = new DecisionLog(16);
		log.add(1, DecisionLog.Kind.ACTION, "melee: crit", "x", Double.NaN);
		log.add(2, DecisionLog.Kind.ACTION, "melee: normal", "x", Double.NaN);
		log.add(3, DecisionLog.Kind.INFO, "melee: ignored", "x", Double.NaN);
		assertEquals(Long.valueOf(2), log.actionCounts().get("melee"));
		assertEquals(1, log.actionCounts().size());
	}

	@Test
	public void agentTechniqueCountersStartAtZeroAndNameEveryTechnique() {
		Agent a = new Agent(new AgentConfig(), new DecisionLog(64));
		Map<String, Long> m = a.techniqueCounters();
		for (String k : List.of("attacks", "crit swings", "w-taps", "s-taps", "jump resets", "block clutches",
				"cobweb fall clutches", "trident throws", "shields disabled")) {
			assertNotNull(k, m.get(k));
			assertEquals(k, Long.valueOf(0), m.get(k));
		}
		assertNull(m.get("nonexistent"));
	}
}
