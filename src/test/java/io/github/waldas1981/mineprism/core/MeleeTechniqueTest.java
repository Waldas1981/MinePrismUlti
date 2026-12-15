package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.agent.Agent;
import io.github.waldas1981.mineprism.core.agent.ControlIntent;
import io.github.waldas1981.mineprism.core.agent.Movement;
import io.github.waldas1981.mineprism.core.combat.AntiMace;
import io.github.waldas1981.mineprism.core.combat.MeleeRules;
import io.github.waldas1981.mineprism.core.combat.MeleeTactics;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.diag.DecisionLog;
import io.github.waldas1981.mineprism.core.inventory.InventoryOp;
import io.github.waldas1981.mineprism.core.math.Box;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.EntityView;
import io.github.waldas1981.mineprism.core.model.ItemDescriptor;
import io.github.waldas1981.mineprism.core.model.OpponentModel;
import io.github.waldas1981.mineprism.core.model.SelfView;
import java.util.List;
import org.junit.Test;

/**
 * Melee techniques from the user's list (hit-select, half-swing, jump-reset, S-tap / W-tap, outspacing,
 * hotbar-swap reset, stun-slam) and the anti-mace defence. Formulas follow the 26.3 code read in probes 10 and 11
 * (see docs/research/api-notes-26.3.md); these tests check our implementation of them, not the game itself.
 */
public class MeleeTechniqueTest {
	static final double EPS = 1e-9;

	static ItemDescriptor mace() {
		return ItemDescriptor.builder("minecraft:mace").count(1, 1).durability(0, 500).weapon(6, 0.6).build();
	}

	static EntityView entity(int id, EntityView.Kind kind, Vec3d pos, Vec3d vel, boolean onGround, boolean blocking,
			int hurtTime, ItemDescriptor main, boolean team) {
		return new EntityView(id, "E" + id, kind, pos, vel, Box.ofCenterFeet(pos, 0.6, 1.8), 1.62, 20, 20, 0, 10,
				onGround, false, false, blocking, blocking, hurtTime, team, false, main, ItemDescriptor.EMPTY, 180, 0);
	}

	// ------------------------------------------------------------------ charge threshold

	static MeleeTactics.ChargeInputs in(double halfDmg, double hp, double dist, double distNext, boolean kb,
			boolean sprint, boolean half, boolean select) {
		return new MeleeTactics.ChargeInputs(0.92, halfDmg, hp, dist, distNext, 3.0, kb, sprint, half, select);
	}

	@Test
	public void killShotAllowsHalfSwing() {
		MeleeTactics.ChargeChoice c = MeleeTactics.chargeThreshold(in(5, 4, 2.5, 2.5, false, false, true, true));
		assertEquals(MeleeTactics.HALF_SWING_CHARGE, c.threshold(), EPS);
		assertTrue(c.reason().startsWith("kill shot"));
		// Not lethal, or disabled, or out of reach: full charge.
		assertEquals(0.92, MeleeTactics.chargeThreshold(in(3, 4, 2.5, 2.5, false, false, true, true)).threshold(), EPS);
		assertEquals(0.92, MeleeTactics.chargeThreshold(in(5, 4, 2.5, 2.5, false, false, false, false)).threshold(), EPS);
		assertEquals(0.92, MeleeTactics.chargeThreshold(in(5, 4, 3.4, 3.4, false, false, true, true)).threshold(), EPS);
	}

	@Test
	public void hitSelectNeedsKnockbackAndSprintAndStaysFullStrength() {
		MeleeTactics.ChargeChoice c = MeleeTactics.chargeThreshold(in(1, 20, 2.5, 2.5, true, true, true, true));
		assertTrue(c.reason().startsWith("hit-select"));
		// The 40 % self-slowdown only comes with a full-strength hit (s > 0.9), so the threshold stays above it.
		assertTrue(c.threshold() > MeleeRules.FULL_STRENGTH);
		assertEquals("full charge", MeleeTactics.chargeThreshold(in(1, 20, 2.5, 2.5, true, false, true, true)).reason());
		assertEquals("full charge", MeleeTactics.chargeThreshold(in(1, 20, 2.5, 2.5, true, true, true, false)).reason());
	}

	@Test
	public void leavingReachAllowsHalfSwing() {
		MeleeTactics.ChargeChoice c = MeleeTactics.chargeThreshold(in(1, 20, 2.9, 3.2, false, false, true, true));
		assertEquals(MeleeTactics.HALF_SWING_CHARGE, c.threshold(), EPS);
		assertEquals("target leaving reach", c.reason());
		assertEquals("full charge", MeleeTactics.chargeThreshold(in(1, 20, 2.9, 2.95, false, false, true, true)).reason());
	}

	@Test
	public void configuredChargeBelowHalfSwingIsNeverRaised() {
		MeleeTactics.ChargeChoice c = MeleeTactics.chargeThreshold(
				new MeleeTactics.ChargeInputs(0.5, 5, 4, 2.5, 2.5, 3, true, true, true, true));
		assertEquals(0.5, c.threshold(), EPS);
	}

	@Test
	public void strengthFactorMatchesVanilla() {
		assertEquals(1.0, MeleeTactics.strengthFactor(1.0), EPS);
		assertEquals(0.2, MeleeTactics.strengthFactor(0.0), EPS);
		assertEquals(0.2 + 0.8 * 0.848 * 0.848, MeleeTactics.strengthFactor(0.848), EPS);
	}

	// ------------------------------------------------------------------ jump-reset, taps, spacing

	@Test
	public void jumpResetHalvesKnockbackWhenFacing() {
		assertEquals(0.2, MeleeTactics.knockbackAfterJumpReset(0.4, 0), EPS);
		// Side-on the jump boost does not oppose the knockback at all.
		assertEquals(Math.hypot(0.4, 0.2), MeleeTactics.knockbackAfterJumpReset(0.4, 90), 1e-6);
		assertEquals(0.24, MeleeTactics.speedAfterSprintHit(0.4), EPS);
	}

	@Test
	public void jumpResetOnlyOnFreshHitOnGroundFacingAttacker() {
		assertTrue(MeleeTactics.shouldJumpReset(10, 0, true, 10, false, 3));
		assertFalse("same hit as last tick", MeleeTactics.shouldJumpReset(9, 10, true, 10, false, 3));
		assertFalse("airborne", MeleeTactics.shouldJumpReset(10, 0, false, 10, false, 3));
		assertFalse("facing away", MeleeTactics.shouldJumpReset(10, 0, true, 120, false, 3));
		assertFalse("in web or fluid", MeleeTactics.shouldJumpReset(10, 0, true, 10, true, 3));
		assertFalse("attacker far (projectile)", MeleeTactics.shouldJumpReset(10, 0, true, 10, false, 12));
	}

	@Test
	public void tapChoiceAfterSprintHit() {
		MeleeTactics.TapChoice rush = MeleeTactics.afterSprintHit(0.3, 2.8, true, 0.7);
		assertEquals(MeleeTactics.Tap.S_TAP, rush.tap());
		assertTrue(rush.ticks() >= 2 && rush.ticks() <= 3);
		assertEquals(MeleeTactics.Tap.S_TAP, MeleeTactics.afterSprintHit(0, 1.8, true, 0.1).tap());
		MeleeTactics.TapChoice calm = MeleeTactics.afterSprintHit(0.0, 2.8, true, 0.99);
		assertEquals(MeleeTactics.Tap.W_TAP, calm.tap());
		assertTrue(calm.ticks() >= 2 && calm.ticks() <= 4);
		assertEquals(MeleeTactics.Tap.W_TAP, MeleeTactics.afterSprintHit(0.3, 1.5, false, 0.5).tap());
	}

	@Test
	public void outspacingUsesBothReadinesses() {
		assertEquals(2.4, MeleeTactics.desiredDistance(0, 10, 3, 3, false), EPS); // only ours ready: close in
		assertEquals(3.45, MeleeTactics.desiredDistance(10, 0, 3, 3, false), EPS); // only theirs: stay out
		assertEquals(4.2, MeleeTactics.desiredDistance(10, 0, 3, 3, true), EPS); // comboed: more space
		assertEquals(2.85, MeleeTactics.desiredDistance(1, 1, 3, 3, false), EPS); // both: edge of reach
		assertEquals(3.3, MeleeTactics.desiredDistance(10, 10, 3, 3, false), EPS);
	}

	@Test
	public void swapCostKeepsChargedWeaponUnlessClearlyBetter() {
		assertFalse(MeleeTactics.swapWorthIt(true, false, 1.0, 7, 8, true)); // diamond -> netherite: not worth reset
		assertTrue(MeleeTactics.swapWorthIt(true, false, 1.0, 4, 9, true)); // wooden sword -> axe
		assertTrue(MeleeTactics.swapWorthIt(true, false, 0.2, 7, 8, true)); // little charge to lose
		assertTrue(MeleeTactics.swapWorthIt(true, true, 1.0, 7, 7, true)); // same item: no reset
		assertTrue(MeleeTactics.swapWorthIt(false, false, 1.0, 1, 7, true)); // fist
		assertEquals(4.0, MeleeTactics.attackSpeedOf(Double.NaN), EPS);
		assertEquals(1.6, MeleeTactics.attackSpeedOf(1.6), EPS);
	}

	// ------------------------------------------------------------------ opponent model

	@Test
	public void wilsonIntervalIsHonestAboutSmallSamples() {
		OpponentModel.Rate none = OpponentModel.Rate.of(0, 0);
		assertTrue(Double.isNaN(none.mean()));
		assertEquals("n/a", none.format());
		OpponentModel.Rate small = OpponentModel.Rate.of(2, 2);
		assertEquals(1.0, small.mean(), EPS);
		assertFalse("2/2 is not confident evidence of >= 50 %", small.confidentlyAbove(0.5));
		OpponentModel.Rate big = OpponentModel.Rate.of(40, 50);
		assertTrue(big.confidentlyAbove(0.5));
		assertTrue(big.low() < 0.8 && big.high() > 0.8);
		assertEquals(0.6696, big.low(), 1e-3); // Wilson 95 % for 40/50
	}

	@Test
	public void opponentModelCountsShieldsJumpResetsAndHitTiming() {
		OpponentModel m = new OpponentModel();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder();
		Vec3d p = new Vec3d(0.5, 64, 3.0);
		ItemDescriptor sword = Fixtures.sword("diamond", 7);
		long t = 0;
		// 4 swings into a raised shield, 1 into an open guard.
		for (int i = 0; i < 5; i++) m.observe(++t, entity(2, EntityView.Kind.PLAYER, p, Vec3d.ZERO, true, i < 4, 0, sword, false),
				sb.build(), true);
		assertEquals(4, m.shieldRate().k());
		assertEquals(5, m.shieldRate().n());
		// We land a hit (their hurtTime restarts), next tick they leave the ground upward: a jump-reset.
		m.observe(++t, entity(2, EntityView.Kind.PLAYER, p, Vec3d.ZERO, true, false, 10, sword, false), sb.build(), false);
		m.observe(++t, entity(2, EntityView.Kind.PLAYER, p.add(0, 0.42, 0), new Vec3d(0, 0.42, 0), false, false, 9, sword,
				false), sb.build(), false);
		assertEquals(1, m.jumpResetRate().k());
		assertEquals(1, m.jumpResetRate().n());
		// Unknown timing: assume they are ready (safe for spacing).
		assertEquals(0, m.theirReadyIn(t));
		// They hit us (our hurtTime restarts at 3 blocks) with a 1.6-speed sword: cycle 12.5 t, ready after ~11.25 t.
		sb.hurtTime = 10;
		long hitAt = ++t;
		m.observe(hitAt, entity(2, EntityView.Kind.PLAYER, p, Vec3d.ZERO, true, false, 0, sword, false), sb.build(), false);
		assertEquals(1, m.hitsOnUs());
		assertEquals(12.5, m.weaponCycleTicks(), 1e-9);
		assertEquals(7, m.theirReadyIn(hitAt + 5));
		assertEquals(0, m.theirReadyIn(hitAt + 20));
		// A new target resets everything.
		m.observe(++t, entity(9, EntityView.Kind.PLAYER, p, Vec3d.ZERO, true, false, 0, sword, false), sb.build(), false);
		assertEquals(0, m.shieldRate().n());
		assertEquals(0, m.hitsOnUs());
	}

	@Test
	public void opponentModelSeesPearlsAndApproach() {
		OpponentModel m = new OpponentModel();
		SelfView me = new Fixtures.SelfBuilder().build();
		ItemDescriptor sword = Fixtures.sword("diamond", 7);
		for (int i = 0; i < 10; i++) m.observe(i + 1, entity(2, EntityView.Kind.PLAYER, new Vec3d(0.5, 64, 12 - i * 0.25),
				Vec3d.ZERO, true, false, 0, sword, false), me, false);
		assertEquals(9, m.aggression().n());
		assertEquals(9, m.aggression().k());
		m.observe(11, entity(2, EntityView.Kind.PLAYER, new Vec3d(20.5, 64, 0.5), Vec3d.ZERO, true, false, 0, sword, false),
				me, false);
		assertEquals(1, m.pearlsSeen());
	}

	// ------------------------------------------------------------------ anti-mace

	@Test
	public void fallForSpeedInvertsTheFallPhysics() {
		assertEquals(0, AntiMace.fallForSpeed(0), EPS);
		// Step the physics ourselves for 10 ticks and compare.
		double v = 0, fall = 0;
		for (int i = 0; i < 10; i++) {
			v = (v - 0.08) * 0.98;
			fall -= v;
		}
		assertEquals(fall, AntiMace.fallForSpeed(v + 1e-9), 1e-6);
	}

	@Test
	public void maceFromHighAboveIsDodgedOrBlocked() {
		SelfView me = new Fixtures.SelfBuilder().build();
		// Attacker 1 block to the side, 14 blocks up, already falling fast: a heavy smash in some ticks.
		EntityView diver = entity(5, EntityView.Kind.PLAYER, new Vec3d(1.5, 78, 0.5), new Vec3d(0, -1.2, 0), false, false, 0,
				mace(), false);
		AntiMace.Threat dodge = AntiMace.assess(me, List.of(diver), false, true, 2);
		assertNotNull(dodge);
		assertEquals(AntiMace.Response.DODGE, dodge.response());
		assertTrue(dodge.predictedBonus() > 10);
		// The dodge runs away from the attacker's column (attacker at +x, so -x).
		assertTrue(dodge.dodgeDir().x() < -0.9);
		// No room to dodge: shield toward it.
		AntiMace.Threat block = AntiMace.assess(me, List.of(diver), true, false, 2);
		assertEquals(AntiMace.Response.SHIELD, block.response());
		// No shield, no dodge: brace (logged, nothing else possible).
		assertEquals(AntiMace.Response.BRACE, AntiMace.assess(me, List.of(diver), false, false, 2).response());
	}

	@Test
	public void antiMaceIgnoresNonThreats() {
		SelfView me = new Fixtures.SelfBuilder().build();
		Vec3d above = new Vec3d(1.5, 78, 0.5), down = new Vec3d(0, -1.2, 0);
		assertNull("sword, not mace", AntiMace.assess(me, List.of(entity(5, EntityView.Kind.PLAYER, above, down, false, false,
				0, Fixtures.sword("diamond", 7), false)), true, true, 2));
		assertNull("teammate", AntiMace.assess(me, List.of(entity(5, EntityView.Kind.PLAYER, above, down, false, false, 0,
				mace(), true)), true, true, 2));
		assertNull("rising", AntiMace.assess(me, List.of(entity(5, EntityView.Kind.PLAYER, above, new Vec3d(0, 0.5, 0), false,
				false, 0, mace(), false)), true, true, 2));
		assertNull("far to the side", AntiMace.assess(me, List.of(entity(5, EntityView.Kind.PLAYER, new Vec3d(20.5, 70, 0.5),
				down, false, false, 0, mace(), false)), true, true, 2));
		// A hop from 2.4 blocks starting at rest: below the 1.5-block smash threshold by the time it reaches us.
		assertNull("too low for a smash", AntiMace.assess(me, List.of(entity(5, EntityView.Kind.PLAYER,
				new Vec3d(1.0, 66.4, 0.5), new Vec3d(0, -0.15, 0), false, false, 0, mace(), false)), true, true, 2));
	}

	@Test
	public void motionTrackerMeasuresFallsTheClientReportsAsStill() {
		io.github.waldas1981.mineprism.core.model.MotionTracker mt = new io.github.waldas1981.mineprism.core.model.MotionTracker();
		EntityView a = entity(5, EntityView.Kind.HOSTILE, new Vec3d(1.5, 90, 0.5), Vec3d.ZERO, false, false, 0, mace(), false);
		EntityView b = entity(5, EntityView.Kind.HOSTILE, new Vec3d(1.5, 89.2, 0.5), Vec3d.ZERO, false, false, 0, mace(), false);
		assertEquals(0, mt.update(1, List.of(a)).get(0).velocity().y(), EPS);
		assertEquals(-0.8, mt.update(2, List.of(b)).get(0).velocity().y(), 1e-9);
		// A gap in observations or a teleport does not produce a velocity.
		EntityView c = entity(5, EntityView.Kind.HOSTILE, new Vec3d(30.5, 89.2, 0.5), Vec3d.ZERO, false, false, 0, mace(), false);
		assertEquals(0, mt.update(3, List.of(c)).get(0).velocity().length(), EPS);
		assertEquals(0, mt.update(5, List.of(b)).get(0).velocity().length(), EPS);
	}

	@Test
	public void agentDodgesAMaceMobWhoseReportedVelocityIsZero() {
		AgentConfig c = new AgentConfig();
		c.reactionTicksMin = 0;
		c.reactionTicksMax = 0;
		Agent a = agent(c);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("diamond", 7));
		double y = 90, vy = -0.6;
		String label = "";
		for (int t = 1; t <= 4 && !label.startsWith("anti-mace"); t++) {
			EntityView mob = entity(5, EntityView.Kind.HOSTILE, new Vec3d(2.0, y, 0.5), Vec3d.ZERO, false, false, 0, mace(), false);
			label = a.tick(Fixtures.snapshot(t, sb.build(), w, mob)).label();
			vy = (vy - 0.08) * 0.98;
			y += vy;
		}
		assertTrue(label, label.startsWith("anti-mace: dodge"));
	}

	// ------------------------------------------------------------------ agent integration

	static Agent agent(AgentConfig c) {
		Agent a = new Agent(c, new DecisionLog(256));
		a.start(0, 7);
		return a;
	}

	@Test
	public void agentJumpResetsOnAFreshHitWhileFacing() {
		AgentConfig c = new AgentConfig();
		c.jumpResetChance = 1.0;
		c.useCrits = false;
		Agent a = agent(c);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("diamond", 7));
		sb.attackTicker = 0;
		EntityView foe = Fixtures.player(2, "E", new Vec3d(0.5, 64, 3.0), 20);
		boolean jumped = false;
		for (int t = 1; t <= 20 && !jumped; t++) {
			sb.hurtTime = t == 15 ? 10 : (t > 15 ? Math.max(0, 10 - (t - 15)) : 0);
			ControlIntent in = a.tick(Fixtures.snapshot(t, sb.build(), w, foe));
			if (in.rotation() != null) {
				sb.yaw = in.rotation().yaw();
				sb.pitch = in.rotation().pitch();
			}
			if (t < 15) assertFalse("no jump-reset without a hit (tick " + t + ")", a.jumpResets() > 0);
			if (t == 15) jumped = in.jump() && in.forward();
		}
		assertTrue("jumped forward on the hit tick", jumped);
		assertEquals(1, a.jumpResets());
	}

	@Test
	public void agentDoesNotJumpResetWhenDisabledOrFacingAway() {
		for (int variant = 0; variant < 2; variant++) {
			AgentConfig c = new AgentConfig();
			c.jumpResetChance = 1.0;
			c.useJumpReset = variant == 1;
			c.useCrits = false;
			Agent a = agent(c);
			Fixtures.FakeWorld w = new Fixtures.FakeWorld();
			Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("diamond", 7));
			sb.yaw = 180; // facing away from the opponent at +z
			sb.hurtTime = 10;
			a.tick(Fixtures.snapshot(1, sb.build(), w, Fixtures.player(2, "E", new Vec3d(0.5, 64, 3.0), 20)));
			assertEquals("variant " + variant, 0, a.jumpResets());
		}
	}

	@Test
	public void agentDodgesAnIncomingMaceSmash() {
		AgentConfig c = new AgentConfig();
		c.reactionTicksMin = 0;
		c.reactionTicksMax = 0;
		Agent a = agent(c);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("diamond", 7));
		EntityView diver = entity(5, EntityView.Kind.PLAYER, new Vec3d(1.5, 80, 0.5), new Vec3d(0, -1.2, 0), false, false, 0,
				mace(), false);
		ControlIntent in = a.tick(Fixtures.snapshot(1, sb.build(), w, diver));
		assertTrue(in.label(), in.label().startsWith("anti-mace: dodge"));
		Vec3d dir = Movement.keysToDirection(sb.yaw, in.forward(), in.back(), in.left(), in.right());
		assertTrue("moves away from the diver: " + dir, dir.x() < 0);
		assertEquals(1, a.maceDodges());
		// Disabled: no reaction.
		AgentConfig off = new AgentConfig();
		off.antiMace = false;
		off.reactionTicksMin = off.reactionTicksMax = 0;
		Agent b = agent(off);
		assertFalse(b.tick(Fixtures.snapshot(1, sb.build(), w, diver)).label().startsWith("anti-mace"));
	}

	@Test
	public void agentBlocksAMaceSmashWithTheShieldWhenBoxedIn() {
		AgentConfig c = new AgentConfig();
		c.reactionTicksMin = 0;
		c.reactionTicksMax = 0;
		Agent a = agent(c);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		// Lava all around: every dodge step is unsafe.
		for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) if (x != 0 || z != 0) w.set(x, 64, z, Fixtures.FakeWorld.LAVA);
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("diamond", 7)).slot(40, Fixtures.SHIELD);
		EntityView diver = entity(5, EntityView.Kind.PLAYER, new Vec3d(1.5, 80, 0.5), new Vec3d(0, -1.2, 0), false, false, 0,
				mace(), false);
		// The agent first notices the boxed-in dodge is unsafe; with a shield it should hold use and face the diver.
		ControlIntent in = null;
		boolean shielded = false;
		for (int t = 1; t <= 3 && !shielded; t++) {
			in = a.tick(Fixtures.snapshot(t, sb.build(), w, diver));
			shielded = in.holdUse() && in.label().startsWith("anti-mace");
		}
		assertTrue(in.label(), shielded);
		assertEquals(1, a.maceBlocks());
		// The block angle is horizontal: turn toward the diver (yaw -90 = +x), rate-limited like a human.
		double err0 = Math.abs(io.github.waldas1981.mineprism.core.math.Angles.wrap(sb.yaw - (-90)));
		for (int t = 4; t <= 30; t++) {
			Vec3d dir = Movement.keysToDirection(sb.yaw, in.forward(), in.back(), in.left(), in.right());
			assertTrue("no movement into lava at tick " + t + ": " + dir, dir.lengthSq() < 1e-6);
			assertTrue("shield held at tick " + t, in.holdUse());
			sb.yaw = in.rotation().yaw();
			sb.pitch = in.rotation().pitch();
			in = a.tick(Fixtures.snapshot(t, sb.build(), w, diver));
		}
		double err = Math.abs(io.github.waldas1981.mineprism.core.math.Angles.wrap(sb.yaw - (-90)));
		assertTrue("turned toward the diver: " + err0 + " -> " + err, err < 5 && err < err0);
	}

	@Test
	public void agentFallsBackToShieldWhenEveryDodgeIsUnsafe() {
		AgentConfig c = new AgentConfig();
		c.reactionTicksMin = 0;
		c.reactionTicksMax = 0;
		Agent a = agent(c);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) if (x != 0 || z != 0) w.set(x, 64, z, Fixtures.FakeWorld.LAVA);
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("diamond", 7)).slot(40, Fixtures.SHIELD);
		// High above and slow: plenty of time, so AntiMace itself prefers the dodge.
		EntityView diver = entity(5, EntityView.Kind.PLAYER, new Vec3d(1.5, 95, 0.5), new Vec3d(0, -0.3, 0), false, false, 0,
				mace(), false);
		AntiMace.Threat th = AntiMace.assess(sb.build(), List.of(diver), true, true, 0);
		assertEquals(AntiMace.Response.DODGE, th.response());
		ControlIntent in = a.tick(Fixtures.snapshot(1, sb.build(), w, diver));
		assertTrue(in.label(), in.holdUse() && in.label().equals("anti-mace: shield up"));
	}

	/** Stun-slam: falling with a mace onto a raised shield, axe first, then the mace, once per fall. */
	@Test
	public void agentStunSlamsAxeThenMaceOncePerFall() {
		AgentConfig c = new AgentConfig();
		Agent a = agent(c);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, mace()).slot(1, Fixtures.axe("diamond", 9));
		sb.onGround = false;
		sb.fallDistance = 4;
		sb.vel = new Vec3d(0, -0.6, 0);
		sb.pos = new Vec3d(0.5, 66, 0.5);
		EntityView foe = entity(2, EntityView.Kind.PLAYER, new Vec3d(0.5, 64, 2.0), Vec3d.ZERO, true, true, 0,
				Fixtures.sword("diamond", 7), false);
		int axeHitAt = -1, maceHitAt = -1;
		for (int t = 1; t <= 20; t++) {
			ControlIntent in = a.tick(Fixtures.snapshot(t, sb.build(), w, foe));
			if (in.rotation() != null) {
				sb.yaw = in.rotation().yaw();
				sb.pitch = in.rotation().pitch();
			}
			if (in.attackEntity() == 2) {
				String held = sb.inv.get(sb.selected).id();
				if (held.equals("minecraft:diamond_axe") && axeHitAt < 0) axeHitAt = t;
				else if (held.equals("minecraft:mace") && axeHitAt > 0 && maceHitAt < 0) maceHitAt = t;
				else if (maceHitAt > 0) assertFalse("second stun-slam in the same fall at tick " + t, held.equals("minecraft:diamond_axe"));
			}
			if (in.inventoryOp() instanceof InventoryOp.Select s) sb.selected = s.hotbar();
		}
		assertTrue("axe hit", axeHitAt > 0);
		assertTrue("mace hit after the axe", maceHitAt > axeHitAt);
		// The mace follows as soon as the configured attack-rate cap allows (8/s -> 3 ticks), not later.
		assertTrue("mace " + (maceHitAt - axeHitAt) + " ticks after the axe", maceHitAt - axeHitAt <= 4);
		assertEquals(1, a.stunSlams());
	}

	@Test
	public void agentKeepsChargedSwordInsteadOfMarginalUpgrade() {
		AgentConfig c = new AgentConfig();
		c.useCrits = false;
		Agent a = agent(c);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("diamond", 7))
				.slot(1, Fixtures.sword("netherite", 8));
		sb.attackTicker = 100; // fully charged diamond sword in hand
		EntityView foe = Fixtures.player(2, "E", new Vec3d(0.5, 64, 2.8), 20);
		for (int t = 1; t <= 5; t++) {
			ControlIntent in = a.tick(Fixtures.snapshot(t, sb.build(), w, foe));
			if (in.rotation() != null) {
				sb.yaw = in.rotation().yaw();
				sb.pitch = in.rotation().pitch();
			}
			assertFalse("no swap to the marginally better sword at tick " + t,
					in.inventoryOp() instanceof InventoryOp.Select s && s.hotbar() == 1);
		}
		// With little charge left to lose the upgrade is taken.
		sb.attackTicker = 0;
		boolean swapped = false;
		for (int t = 6; t <= 8 && !swapped; t++) {
			ControlIntent in = a.tick(Fixtures.snapshot(t, sb.build(), w, foe));
			swapped = in.inventoryOp() instanceof InventoryOp.Select s && s.hotbar() == 1;
		}
		assertTrue("swapped once the charge was gone", swapped);
	}
}
