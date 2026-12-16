package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.agent.Agent;
import io.github.waldas1981.mineprism.core.agent.ControlIntent;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.diag.DecisionLog;
import io.github.waldas1981.mineprism.core.inventory.InventoryOp;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.EntityView;
import io.github.waldas1981.mineprism.core.model.ItemDescriptor;
import io.github.waldas1981.mineprism.core.model.SelfView;
import java.util.function.BiPredicate;
import java.util.function.LongFunction;
import org.junit.Test;

/**
 * Techniques that had code but no test (catalogue status "implemented"): pre-fight buffs, crossbow, pearl escape,
 * extinguish and strafing. Each test drives the whole agent tick by tick and checks the inputs it sends.
 */
public class ImplementedTechniquesTest {
	static final ItemDescriptor CROSSBOW = ItemDescriptor.builder("minecraft:crossbow").count(1, 1).durability(0, 465).build();
	static final ItemDescriptor ARROWS = ItemDescriptor.builder("minecraft:arrow").count(32, 64).build();
	static final ItemDescriptor PEARLS = ItemDescriptor.builder("minecraft:ender_pearl").count(8, 16).build();

	static AgentConfig config() {
		AgentConfig c = new AgentConfig();
		c.targetMode = AgentConfig.TargetMode.NEAREST_PLAYER;
		return c;
	}

	/**
	 * Runs the agent for {@code ticks}, applying rotation and hotbar selection to the fake player. The predicate gets
	 * each intent and the builder (before the intent is applied) and stops the run when it returns true.
	 */
	static boolean run(Agent a, Fixtures.FakeWorld w, Fixtures.SelfBuilder sb, int ticks, LongFunction<EntityView[]> others,
			BiPredicate<ControlIntent, Fixtures.SelfBuilder> until) {
		for (int t = 1; t <= ticks; t++) {
			ControlIntent in = a.tick(Fixtures.snapshot(t, sb.build(), w, others.apply(t)));
			if (in.inventoryOp() instanceof InventoryOp.Select sel) sb.selected = sel.hotbar();
			if (until.test(in, sb)) return true;
			if (in.rotation() != null) {
				sb.yaw = in.rotation().yaw();
				sb.pitch = in.rotation().pitch();
			}
		}
		return false;
	}

	static String held(Fixtures.SelfBuilder sb) {
		return sb.inv.get(sb.selected).id();
	}

	static boolean logged(DecisionLog log, String prefix) {
		return log.recent(512).stream().anyMatch(e -> e.summary().startsWith(prefix));
	}

	/** pre-fight-buffs: eat a golden apple while the opponent is far; give up when they close in. */
	@Test
	public void agentEatsAGappleBeforeTheFightAndStopsWhenTheyCloseIn() {
		DecisionLog log = new DecisionLog(512);
		Agent a = new Agent(config(), log);
		a.start(0, 51);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(4, Fixtures.GAPPLE);
		EntityView far = Fixtures.player(2, "Far", new Vec3d(0.5, 64, 20.5), 20);
		boolean eating = run(a, w, sb, 30, t -> new EntityView[] {far},
				(in, b) -> in.holdUse() && held(b).equals("minecraft:golden_apple"));
		assertTrue("eats the gapple with the opponent 20 blocks away", eating);
		assertTrue(logged(log, "pre-fight buff: golden_apple"));
		sb.usingItem = true;
		sb.useTicks = 5;
		EntityView near = Fixtures.player(2, "Far", new Vec3d(0.5, 64, 5.5), 20);
		run(a, w, sb, 3, t -> new EntityView[] {near}, (in, b) -> false);
		assertTrue("stops eating once they are within 7 blocks", logged(log, "pre-fight buff aborted"));
	}

	@Test
	public void noPreFightBuffWhenSwitchedOff() {
		DecisionLog log = new DecisionLog(512);
		AgentConfig c = config();
		c.preFightBuffs = false;
		Agent a = new Agent(c, log);
		a.start(0, 51);
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(4, Fixtures.GAPPLE);
		EntityView far = Fixtures.player(2, "Far", new Vec3d(0.5, 64, 20.5), 20);
		run(a, new Fixtures.FakeWorld(), sb, 30, t -> new EntityView[] {far}, (in, b) -> false);
		assertFalse(logged(log, "pre-fight buff"));
	}

	/** crossbow-arrow: with a crossbow and arrows and the target out of melee range, load and fire, aimed at it. */
	@Test
	public void agentLoadsAndFiresACrossbowAtRange() {
		Agent a = new Agent(config(), new DecisionLog(512));
		a.start(0, 52);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, CROSSBOW).slot(9, ARROWS);
		EntityView t = Fixtures.player(2, "Target", new Vec3d(0.5, 64, 22.5), 20);
		boolean[] loading = new boolean[1];
		boolean fired = run(a, w, sb, 60, k -> new EntityView[] {t}, (in, b) -> {
			if (!held(b).equals("minecraft:crossbow")) return false;
			if (in.holdUse()) loading[0] = true;
			// A use with the crossbow in hand while facing the target (south, yaw ~0, slightly up for the drop).
			return in.useOnce() && Math.abs(b.yaw) < 3 && b.pitch < 1 && b.pitch > -10;
		});
		assertTrue("crossbow use aimed at the target", fired);
	}

	/** pearl-escape: at low health with the opponent close and nothing to heal with, pearl away from them. */
	@Test
	public void agentPearlsAwayFromACloseThreat() {
		DecisionLog log = new DecisionLog(512);
		Agent a = new Agent(config(), log);
		a.start(0, 53);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(5, PEARLS);
		sb.health = 3;
		EntityView threat = Fixtures.player(2, "Threat", new Vec3d(0.5, 64, 3.5), 20);
		boolean thrown = run(a, w, sb, 80, k -> new EntityView[] {threat},
				(in, b) -> in.useOnce() && held(b).equals("minecraft:ender_pearl"));
		assertTrue("pearl thrown", thrown);
		// The threat is south (+z); away is north, yaw 180, thrown slightly upward.
		assertTrue("thrown north, away from the threat: yaw " + sb.yaw, Math.abs(Math.abs(sb.yaw) - 180) < 10);
		assertTrue(logged(log, "pearl away from threat"));
	}

	@Test
	public void noPearlEscapeWhenPearlsAreNotAllowed() {
		AgentConfig c = config();
		c.allowPearls = false;
		Agent a = new Agent(c, new DecisionLog(512));
		a.start(0, 53);
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(5, PEARLS);
		sb.health = 3;
		EntityView threat = Fixtures.player(2, "Threat", new Vec3d(0.5, 64, 3.5), 20);
		assertFalse(run(a, new Fixtures.FakeWorld(), sb, 80, k -> new EntityView[] {threat},
				(in, b) -> in.useOnce() && held(b).equals("minecraft:ender_pearl")));
	}

	/** extinguish: on fire with a water bucket and nothing else to do, empty it at the feet. */
	@Test
	public void agentPutsOutFireWithWaterAtItsFeet() {
		DecisionLog log = new DecisionLog(512);
		Agent a = new Agent(config(), log);
		a.start(0, 54);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(2, Fixtures.WATER_BUCKET);
		sb.onFire = true;
		boolean placed = run(a, w, sb, 40, k -> new EntityView[0], (in, b) -> held(b).equals("minecraft:water_bucket")
				&& (in.useOnce() || in.useOnBlock() != null) && b.pitch > 60);
		assertTrue("water emptied looking down while burning", placed);
		assertTrue(log.recent(512).stream().anyMatch(e -> (e.summary() + " " + e.facts()).contains("extinguish")));
	}

	/** strafing: in melee range the agent moves sideways (A/D) instead of standing still or walking straight in. */
	@Test
	public void agentStrafesInMeleeRange() {
		Agent a = new Agent(config(), new DecisionLog(512));
		a.start(0, 55);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6));
		EntityView t = Fixtures.player(2, "Target", new Vec3d(0.5, 64, 3.0), 20);
		int[] side = new int[2];
		run(a, w, sb, 80, k -> new EntityView[] {t}, (in, b) -> {
			if (in.left() != in.right()) side[in.left() ? 0 : 1]++;
			return false;
		});
		assertTrue("strafes left and right: " + side[0] + "/" + side[1], side[0] > 0 && side[1] > 0);
	}

	@Test
	public void strafeCountDependsOnTheToggle() {
		int on = strafeTicks(true), off = strafeTicks(false);
		assertTrue("on " + on + " vs off " + off, on > off);
	}

	static int strafeTicks(boolean enabled) {
		AgentConfig c = config();
		c.useStrafing = enabled;
		Agent a = new Agent(c, new DecisionLog(512));
		a.start(0, 55);
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6));
		EntityView t = Fixtures.player(2, "Target", new Vec3d(0.5, 64, 3.0), 20);
		int[] n = new int[1];
		run(a, new Fixtures.FakeWorld(), sb, 80, k -> new EntityView[] {t}, (in, b) -> {
			if (in.left() != in.right()) n[0]++;
			return false;
		});
		return n[0];
	}

	/**
	 * Totem / gapple swap (user clutch list #42): after a totem pops mid-fight, the next totem goes to the offhand
	 * straight away, then a golden apple is eaten.
	 */
	@Test
	public void afterATotemPopTheNextTotemGoesToTheOffhandThenAGapple() {
		DecisionLog log = new DecisionLog(512);
		Agent a = new Agent(config(), log);
		a.start(0, 56);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(3, Fixtures.GAPPLE)
				.slot(20, Fixtures.TOTEM).slot(SelfView.OFFHAND, Fixtures.TOTEM);
		EntityView foe = Fixtures.player(2, "Foe", new Vec3d(0.5, 64, 2.8), 20);
		run(a, w, sb, 10, k -> new EntityView[] {foe}, (in, b) -> false);
		// The pop: the offhand totem is gone, 1 health, absorption and regeneration from the totem.
		sb.inv.set(SelfView.OFFHAND, ItemDescriptor.EMPTY);
		sb.health = 1;
		sb.absorption = 4;
		sb.effects.put("minecraft:regeneration", 1);
		sb.effects.put("minecraft:absorption", 1);
		int[] swapAt = {-1}, gappleAt = {-1};
		int[] n = {0};
		run(a, w, sb, 60, k -> new EntityView[] {foe}, (in, b) -> {
			n[0]++;
			if (in.inventoryOp() instanceof InventoryOp.Swap sw && sw.hotbarOr40() == SelfView.OFFHAND && swapAt[0] < 0) {
				swapAt[0] = n[0];
				b.inv.set(SelfView.OFFHAND, b.inv.get(sw.from()));
				b.inv.set(sw.from(), ItemDescriptor.EMPTY);
			}
			if (in.holdUse() && held(b).equals("minecraft:golden_apple") && gappleAt[0] < 0) gappleAt[0] = n[0];
			return swapAt[0] > 0 && gappleAt[0] > 0;
		});
		assertTrue("re-totem within 5 ticks of the pop, was " + swapAt[0], swapAt[0] > 0 && swapAt[0] <= 5);
		assertTrue("then a gapple", gappleAt[0] > 0);
	}

	/** Water at 1 HP (#56): critical health, opponent close: water at our feet (no crits for them while in it). */
	@Test
	public void atLowHealthWaterGoesDownAtTheFeetWithTheOpponentClose() {
		assertTrue("4 health, opponent 2.5 blocks away", waterDefenceRun(4, true));
		assertFalse("full health: no", waterDefenceRun(20, true));
		assertFalse("allowWater off: no", waterDefenceRun(4, false));
	}

	static boolean waterDefenceRun(double health, boolean allowWater) {
		DecisionLog log = new DecisionLog(512);
		AgentConfig c = config();
		c.allowWater = allowWater;
		Agent a = new Agent(c, log);
		a.start(0, 57);
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(2, Fixtures.WATER_BUCKET);
		sb.health = health;
		EntityView foe = Fixtures.player(2, "Foe", new Vec3d(0.5, 64, 3.0), 20);
		boolean placed = run(a, new Fixtures.FakeWorld(), sb, 40, k -> new EntityView[] {foe},
				(in, b) -> held(b).equals("minecraft:water_bucket") && (in.useOnce() || in.useOnBlock() != null));
		if (placed) assertTrue(logged(log, "low health: water at feet"));
		return placed;
	}

	/** Shield + pearl (#46): the shield is up (sword in hand) while turning away, then the pearl is thrown. */
	@Test
	public void shieldStaysUpWhileTurningThenThePearlIsThrown() {
		DecisionLog log = new DecisionLog(512);
		Agent a = new Agent(config(), log);
		a.start(0, 53);
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(5, PEARLS)
				.slot(SelfView.OFFHAND, Fixtures.SHIELD);
		sb.health = 3;
		EntityView threat = Fixtures.player(2, "Threat", new Vec3d(0.5, 64, 3.5), 20);
		boolean[] blocked = new boolean[1];
		boolean thrown = run(a, new Fixtures.FakeWorld(), sb, 80, k -> new EntityView[] {threat}, (in, b) -> {
			if (in.holdUse() && !held(b).equals("minecraft:ender_pearl")) blocked[0] = true;
			assertFalse("never holds use with the pearl in hand (that would throw it)",
					in.holdUse() && held(b).equals("minecraft:ender_pearl"));
			return in.useOnce() && held(b).equals("minecraft:ender_pearl");
		});
		assertTrue("blocked with the shield first", blocked[0]);
		assertTrue("then threw the pearl", thrown);
		assertTrue("away from the threat: yaw " + sb.yaw, Math.abs(Math.abs(sb.yaw) - 180) < 10);
		assertTrue(logged(log, "shield up while turning to pearl"));
	}
}
