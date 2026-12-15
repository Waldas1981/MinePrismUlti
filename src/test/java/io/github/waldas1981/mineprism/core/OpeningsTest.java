package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.CombatEvent;
import io.github.waldas1981.mineprism.core.model.EntityView;
import io.github.waldas1981.mineprism.core.model.FightMemory;
import io.github.waldas1981.mineprism.core.model.ItemDescriptor;
import io.github.waldas1981.mineprism.core.model.SelfView;
import io.github.waldas1981.mineprism.core.tactics.OpeningStats;
import io.github.waldas1981.mineprism.core.tactics.Openings;
import io.github.waldas1981.mineprism.core.tactics.Openings.Act;
import io.github.waldas1981.mineprism.core.tactics.Openings.Opening;
import java.util.List;
import org.junit.Test;

/** Detect / verify / act / confirm for the timing (#56-#65) and resource (#66-#69) openings. */
public class OpeningsTest {
	private static final int ID = 7;

	private static SelfView self(double health, int hurtTime) {
		Fixtures.SelfBuilder b = new Fixtures.SelfBuilder();
		b.health = health;
		b.hurtTime = hurtTime;
		return b.build();
	}

	/** Opponent at distance {@code z} in front (our feet at 0.5, 64, 0.5). */
	private static EntityView foe(double z, double health, boolean onGround, boolean blocking, boolean using,
			ItemDescriptor main, ItemDescriptor off, Vec3d vel) {
		Vec3d pos = new Vec3d(0.5, 64, 0.5 + z);
		return new EntityView(ID, "Foe", EntityView.Kind.PLAYER, pos, vel, io.github.waldas1981.mineprism.core.math.Box.ofCenterFeet(pos,
				0.6, 1.8), 1.62, health, 20, 0, 10, onGround, false, false, blocking, using, 0, false, false, main, off, 180, 0);
	}

	private static EntityView foe(double z) {
		return foe(z, 20, true, false, false, ItemDescriptor.EMPTY, ItemDescriptor.EMPTY, Vec3d.ZERO);
	}

	private static List<Opening> eval(long tick, SelfView s, EntityView t, FightMemory m, int readyIn, int theirReadyIn,
			double strafe, double expectedHit) {
		return Openings.evaluate(new Openings.Inputs(tick, s, t, m, 3.0, readyIn, theirReadyIn, strafe, t.velocity(), expectedHit,
				false));
	}

	private static Opening find(List<Opening> l, int id) {
		for (Opening o : l) if (o.id() == id) return o;
		return null;
	}

	@Test
	public void whiffIsJudgedOnlyAfterTheSwingMissed() {
		FightMemory m = new FightMemory();
		SelfView s = self(20, 0);
		EntityView far = foe(4.6);
		m.observe(100, far, s);
		m.onEvent(CombatEvent.of(100, CombatEvent.Kind.SWING, ID, far.pos()), far, s);
		// not yet judged
		assertNull(find(eval(101, s, far, m, 0, 0, 0, 5), Openings.WHIFF));
		for (long t = 101; t <= 103; t++) m.observe(t, far, s);
		Opening o = find(eval(103, s, far, m, 0, 0, 0, 5), Openings.WHIFF);
		assertNotNull(o);
		assertEquals(Act.PRESS, o.act());
		assertTrue(o.confidence() < 1);
		// expires
		assertNull(find(eval(115, s, far, m, 0, 0, 0, 5), Openings.WHIFF));
	}

	@Test
	public void aSwingThatHurtUsIsNotAWhiff() {
		FightMemory m = new FightMemory();
		EntityView far = foe(3.4);
		m.observe(100, far, self(20, 0));
		m.onEvent(CombatEvent.of(100, CombatEvent.Kind.SWING, ID, far.pos()), far, self(20, 0));
		m.observe(101, far, self(18, 10)); // our hurt animation restarted
		m.observe(103, far, self(18, 8));
		assertEquals(0, m.whiffsSeen());
		// in-reach swing that did not hurt us (blocked, or invulnerability) is not judged a miss either
		FightMemory m2 = new FightMemory();
		EntityView near = foe(2.0);
		m2.onEvent(CombatEvent.of(100, CombatEvent.Kind.SWING, ID, near.pos()), near, self(20, 0));
		m2.observe(103, near, self(20, 0));
		assertEquals(0, m2.whiffsSeen());
	}

	@Test
	public void swingFromAnotherEntityIsIgnored() {
		FightMemory m = new FightMemory();
		EntityView far = foe(4.6);
		m.onEvent(CombatEvent.of(100, CombatEvent.Kind.SWING, 99, far.pos()), far, self(20, 0));
		m.observe(104, far, self(20, 0));
		assertEquals(0, m.swingsSeen());
	}

	@Test
	public void landTimingNeedsLandingChargeAndReach() {
		FightMemory m = new FightMemory();
		SelfView s = self(20, 0);
		m.observe(10, foe(2.2, 20, false, false, false, ItemDescriptor.EMPTY, ItemDescriptor.EMPTY, new Vec3d(0, -0.3, 0)), s);
		EntityView landed = foe(2.2);
		m.observe(11, landed, s);
		assertEquals(Act.STRIKE_READY, find(eval(11, s, landed, m, 0, 0, 0, 5), Openings.LAND).act());
		assertNull("not charged", find(eval(11, s, landed, m, 3, 0, 0, 5), Openings.LAND));
		assertNull("too old", find(eval(14, s, landed, m, 0, 0, 0, 5), Openings.LAND));
	}

	@Test
	public void gapplePunishUsesObservedUseDurationAndEnds() {
		FightMemory m = new FightMemory();
		SelfView s = self(20, 0);
		EntityView eating = foe(3.5, 10, true, false, true, Fixtures.GAPPLE, ItemDescriptor.EMPTY, Vec3d.ZERO);
		m.observe(50, foe(3.5), s);
		for (long t = 51; t <= 52; t++) m.observe(t, eating, s);
		assertNull("needs >= 3 ticks of observed use", find(eval(52, s, eating, m, 0, 0, 0, 5), Openings.GAPPLE));
		m.observe(54, eating, s);
		Opening o = find(eval(54, s, eating, m, 0, 0, 0, 5), Openings.GAPPLE);
		assertNotNull(o);
		assertTrue(o.expires() <= 51 + FightMemory.DEFAULT_CONSUME_TICKS);
		// finished eating with a visible absorption rise: counted as an observed gapple, opening gone
		EntityView done = new EntityView(ID, "Foe", EntityView.Kind.PLAYER, eating.pos(), Vec3d.ZERO, eating.box(), 1.62, 12, 20, 4,
				10, true, false, false, false, false, 0, false, false, Fixtures.GAPPLE, ItemDescriptor.EMPTY, 180, 0);
		m.observe(83, done, s);
		assertEquals(1, m.gapplesObserved());
		assertNull(find(eval(83, s, done, m, 0, 0, 0, 5), Openings.GAPPLE));
		// a 2-tick flick of the use key with no absorption change is not counted
		FightMemory m2 = new FightMemory();
		m2.observe(1, eating, s);
		m2.observe(3, foe(3.5), s);
		assertEquals(0, m2.gapplesObserved());
	}

	@Test
	public void pearlFollowPrefersObservedLandingOverPrediction() {
		FightMemory m = new FightMemory();
		SelfView s = self(20, 0);
		EntityView t = foe(3);
		m.onEvent(new CombatEvent(200, CombatEvent.Kind.PEARL_THROWN, -1, t.eye(), new Vec3d(0, 0.5, 1.2)), t, s);
		Opening predicted = find(eval(201, s, t, m, 0, 0, 0, 5), Openings.PEARL);
		assertNotNull(predicted);
		assertEquals(Act.INTERCEPT, predicted.act());
		assertTrue(predicted.moveTo().z() > t.pos().z() + 5);
		m.onEvent(CombatEvent.of(230, CombatEvent.Kind.PEARL_LANDED, -1, new Vec3d(0.5, 64, 30)), t, s);
		Opening observed = find(eval(231, s, t, m, 0, 0, 0, 5), Openings.PEARL);
		assertTrue(observed.confidence() > predicted.confidence());
		assertEquals(30, observed.moveTo().z(), 1e-9);
		// once they have landed and are visible again, the opening ends (normal chase) instead of running to an empty spot
		assertNull(find(eval(241, s, t, m, 0, 0, 0, 5), Openings.PEARL));
		// a pearl far from the opponent is not theirs
		FightMemory m2 = new FightMemory();
		m2.onEvent(new CombatEvent(200, CombatEvent.Kind.PEARL_THROWN, -1, new Vec3d(20, 70, 20), new Vec3d(0, 0.5, 1)), t, s);
		assertNull(find(eval(201, s, t, m2, 0, 0, 0, 5), Openings.PEARL));
	}

	@Test
	public void shieldDisabledIsDistinctFromLoweredAndBroken() {
		SelfView s = self(20, 0);
		EntityView shieldUp = foe(2.5, 20, true, true, true, Fixtures.sword("diamond", 7), Fixtures.SHIELD, Vec3d.ZERO);
		EntityView shieldDown = foe(2.5, 20, true, false, false, Fixtures.sword("diamond", 7), Fixtures.SHIELD, Vec3d.ZERO);
		// disabled: sound at their position
		FightMemory m = new FightMemory();
		m.observe(10, shieldUp, s);
		m.onEvent(CombatEvent.of(11, CombatEvent.Kind.SHIELD_DISABLED, -1, shieldUp.pos()), shieldDown, s);
		m.observe(11, shieldDown, s);
		Opening d = find(eval(12, s, shieldDown, m, 0, 0, 0, 5), Openings.SHIELD_DISABLE);
		assertEquals(Act.SWITCH_DPS, d.act());
		assertTrue(d.confidence() < 1);
		assertNull("estimate runs out", find(eval(11 + FightMemory.SHIELD_DISABLE_TICKS_ESTIMATE, s, shieldDown, m, 0, 0, 0, 5),
				Openings.SHIELD_DISABLE));
		assertNull("blocking again ends it", find(eval(20, s, shieldUp, m, 0, 0, 0, 5), Openings.SHIELD_DISABLE));
		// lowered: no sound -> block timing, not shield-disable
		FightMemory m2 = new FightMemory();
		m2.observe(10, shieldUp, s);
		m2.observe(11, shieldDown, s);
		List<Opening> l = eval(12, s, shieldDown, m2, 0, 0, 0, 5);
		assertNull(find(l, Openings.SHIELD_DISABLE));
		assertEquals(Act.PRESS, find(l, Openings.BLOCK).act());
		// broken: off-hand item break event while a shield was held
		FightMemory m3 = new FightMemory();
		m3.observe(10, shieldUp, s);
		m3.onEvent(CombatEvent.of(11, CombatEvent.Kind.OFFHAND_BROKE, ID, shieldUp.pos()), shieldUp, s);
		assertEquals(11, m3.shieldBrokeAt());
		assertEquals(0, m3.shieldDisables());
	}

	@Test
	public void raisedShieldIsBaitedNotHit() {
		FightMemory m = new FightMemory();
		SelfView s = self(20, 0);
		EntityView up = foe(2.5, 20, true, true, true, Fixtures.sword("diamond", 7), Fixtures.SHIELD, Vec3d.ZERO);
		m.observe(1, foe(2.5), s);
		m.observe(2, up, s);
		assertEquals("raised < 0.25 s ago", Act.STRIKE_READY, find(eval(3, s, up, m, 0, 0, 0, 5), Openings.BLOCK).act());
		for (long t = 3; t <= 12; t++) m.observe(t, up, s);
		assertEquals(Act.BAIT, find(eval(12, s, up, m, 0, 0, 0, 5), Openings.BLOCK).act());
	}

	@Test
	public void totemPopIsReassessedFromVisibleHealth() {
		SelfView healthy = self(18, 0), hurt = self(5, 0);
		EntityView t = foe(2.5, 1, true, false, false, ItemDescriptor.EMPTY, Fixtures.TOTEM, Vec3d.ZERO);
		FightMemory m = new FightMemory();
		m.onEvent(CombatEvent.of(300, CombatEvent.Kind.TOTEM_POP, ID, t.pos()), t, healthy);
		assertEquals(1, m.totemsPopped());
		assertEquals(Act.PRESS, find(eval(301, healthy, t, m, 0, 0, 0, 5), Openings.TOTEM).act());
		assertEquals("low ourselves -> reset", Act.RESET, find(eval(301, hurt, t, m, 0, 0, 0, 5), Openings.TOTEM).act());
		EntityView healed = new EntityView(ID, "Foe", EntityView.Kind.PLAYER, t.pos(), Vec3d.ZERO, t.box(), 1.62, 12, 20, 8, 10, true,
				false, false, false, false, 0, false, false, ItemDescriptor.EMPTY, ItemDescriptor.EMPTY, 180, 0);
		assertEquals("absorption/regeneration visible -> reset", Act.RESET,
				find(eval(330, healthy, healed, m, 0, 0, 0, 5), Openings.TOTEM).act());
		assertNull(find(eval(400, healthy, t, m, 0, 0, 0, 5), Openings.TOTEM));
	}

	@Test
	public void forceTotemOnlyWhenTotemVisibleAndHitWouldBeLethal() {
		FightMemory m = new FightMemory();
		SelfView s = self(20, 0);
		EntityView low = foe(2.5, 4, true, false, false, Fixtures.sword("diamond", 7), Fixtures.TOTEM, Vec3d.ZERO);
		assertEquals(Act.STRIKE_READY, find(eval(5, s, low, m, 0, 0, 0, 7), Openings.FORCE_TOTEM).act());
		assertNull("hit not lethal", find(eval(5, s, low, m, 0, 0, 0, 2), Openings.FORCE_TOTEM));
		EntityView noTotem = foe(2.5, 4, true, false, false, Fixtures.sword("diamond", 7), ItemDescriptor.EMPTY, Vec3d.ZERO);
		assertNull("no visible totem", find(eval(5, s, noTotem, m, 0, 0, 0, 7), Openings.FORCE_TOTEM));
	}

	@Test
	public void strafeInterceptAndCooldownAndForcePearl() {
		FightMemory m = new FightMemory();
		SelfView s = self(20, 0);
		EntityView strafing = foe(5, 20, true, false, false, ItemDescriptor.EMPTY, ItemDescriptor.EMPTY, new Vec3d(0.25, 0, 0));
		Opening o = find(eval(5, s, strafing, m, 0, 0, 0.6, 5), Openings.STRAFE);
		assertEquals(Act.INTERCEPT, o.act());
		assertTrue("leads the strafe", o.moveTo().x() > strafing.pos().x());
		assertNull("no strafing", find(eval(5, s, strafing, m, 0, 0, 0.1, 5), Openings.STRAFE));
		assertEquals(Act.PRESS, find(eval(5, s, foe(3), m, 0, 8, 0, 5), Openings.COOLDOWN).act());
		assertNull("they are ready", find(eval(5, s, foe(3), m, 0, 0, 0, 5), Openings.COOLDOWN));
		EntityView fleeing = foe(5, 6, true, false, false, ItemDescriptor.EMPTY, ItemDescriptor.EMPTY, new Vec3d(0, 0, 0.25));
		assertNotNull(find(eval(5, s, fleeing, m, 0, 0, 0, 5), Openings.FORCE_PEARL));
		assertNull("we are low", find(eval(5, self(6, 0), fleeing, m, 0, 0, 0, 5), Openings.FORCE_PEARL));
	}

	@Test
	public void potionPunishOnlyNearThemAndBriefly() {
		FightMemory m = new FightMemory();
		SelfView s = self(20, 0);
		EntityView t = foe(3);
		m.onEvent(new CombatEvent(100, CombatEvent.Kind.POTION_THROWN, -1, t.eye(), new Vec3d(0, -0.2, 0)), t, s);
		Opening o = find(eval(101, s, t, m, 0, 0, 0, 5), Openings.POTION);
		assertEquals(Act.PRESS, o.act());
		assertTrue(o.confidence() < 0.6);
		assertNull("no universal window: gone after a few ticks", find(eval(110, s, t, m, 0, 0, 0, 5), Openings.POTION));
		FightMemory far = new FightMemory();
		far.onEvent(new CombatEvent(100, CombatEvent.Kind.POTION_THROWN, -1, new Vec3d(30, 64, 30), Vec3d.ZERO), t, s);
		assertNull("someone else's potion", find(eval(101, s, t, far, 0, 0, 0, 5), Openings.POTION));
	}

	@Test
	public void forceGappleNeedsMidHealthAndOurSafety() {
		FightMemory m = new FightMemory();
		EntityView mid = foe(2.5, 10, true, false, false, ItemDescriptor.EMPTY, ItemDescriptor.EMPTY, Vec3d.ZERO);
		assertEquals(Act.PRESS, find(eval(5, self(20, 0), mid, m, 0, 0, 0, 5), Openings.FORCE_GAPPLE).act());
		assertNull("we are low", find(eval(5, self(8, 0), mid, m, 0, 0, 0, 5), Openings.FORCE_GAPPLE));
		assertNull("they are healthy", find(eval(5, self(20, 0), foe(2.5), m, 0, 0, 0, 5), Openings.FORCE_GAPPLE));
		EntityView eating = foe(2.5, 10, true, false, true, Fixtures.GAPPLE, ItemDescriptor.EMPTY, Vec3d.ZERO);
		m.observe(4, eating, self(20, 0));
		assertNull("already eating", find(eval(5, self(20, 0), eating, m, 0, 0, 0, 5), Openings.FORCE_GAPPLE));
	}

	@Test
	public void forceCrystalHasNoDetector() {
		FightMemory m = new FightMemory();
		for (Opening o : eval(5, self(20, 0), foe(2.5, 6, true, false, false, ItemDescriptor.EMPTY, ItemDescriptor.EMPTY, Vec3d.ZERO), m,
				0, 8, 0.6, 9)) assertTrue(o.id() != Openings.FORCE_CRYSTAL);
	}

	@Test
	public void competingOpeningsAreOrderedByConfidence() {
		FightMemory m = new FightMemory();
		SelfView s = self(20, 0);
		EntityView eatingLow = foe(2.5, 10, true, false, true, Fixtures.GAPPLE, ItemDescriptor.EMPTY, Vec3d.ZERO);
		m.observe(1, foe(2.5), s);
		for (long t = 2; t <= 6; t++) m.observe(t, eatingLow, s);
		List<Opening> l = eval(6, s, eatingLow, m, 0, 8, 0, 5);
		assertTrue(l.size() >= 2);
		for (int i = 1; i < l.size(); i++) assertTrue(l.get(i - 1).confidence() >= l.get(i).confidence());
		assertEquals(Openings.GAPPLE, l.get(0).id());
	}

	@Test
	public void statsCountEpisodesActsConfirmationsAndLatency() {
		OpeningStats st = new OpeningStats();
		st.detected(56, 10);
		st.detected(56, 11);
		st.acted(56, 12);
		assertTrue(st.confirm(56, 15, 12));
		assertFalse("one confirmation per episode", st.confirm(56, 16, 12));
		st.detected(56, 40); // new episode, not acted on
		assertFalse("not acted on in this episode", st.confirm(56, 41, 12));
		OpeningStats.Counter c = st.get(56);
		assertEquals(2, c.episodes);
		assertEquals(1, c.actedEpisodes);
		assertEquals(1, c.confirmed);
		assertEquals(2.0, c.meanLatency(), 1e-9);
	}

	@Test
	public void factsSeparateObservationsFromEstimates() {
		FightMemory m = new FightMemory();
		SelfView s = self(20, 0);
		EntityView t = foe(2.5, 20, true, false, false, ItemDescriptor.EMPTY, Fixtures.SHIELD, Vec3d.ZERO);
		m.onEvent(CombatEvent.of(5, CombatEvent.Kind.TOTEM_POP, ID, t.pos()), t, s);
		m.onEvent(CombatEvent.of(6, CombatEvent.Kind.SHIELD_DISABLED, ID, t.pos()), t, s);
		List<FightMemory.Fact> f = m.facts(7);
		assertTrue(f.stream().anyMatch(x -> x.key().equals("totems") && x.source() == FightMemory.Source.OBSERVED
				&& x.text().contains("remaining unknown")));
		assertTrue(f.stream().anyMatch(x -> x.source() == FightMemory.Source.ESTIMATED && x.confidence() < 1
				&& x.expires() != Long.MAX_VALUE));
		assertTrue(m.facts(200).stream().noneMatch(x -> x.source() == FightMemory.Source.ESTIMATED));
	}
}
