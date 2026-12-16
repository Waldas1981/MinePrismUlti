package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.agent.Agent;
import io.github.waldas1981.mineprism.core.agent.ControlIntent;
import io.github.waldas1981.mineprism.core.agent.UtilityTactics;
import io.github.waldas1981.mineprism.core.blocks.BlockTraits;
import io.github.waldas1981.mineprism.core.combat.MeleeRules;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.config.AgentConfig.TargetMode;
import io.github.waldas1981.mineprism.core.diag.DecisionLog;
import io.github.waldas1981.mineprism.core.inventory.InventoryOp;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.EntityView;
import io.github.waldas1981.mineprism.core.model.ItemDescriptor;
import io.github.waldas1981.mineprism.core.model.SelfView;
import io.github.waldas1981.mineprism.core.nav.Pos;
import java.util.Map;
import java.util.function.BiPredicate;
import org.junit.Test;

/** Bed bombs, rod hooks, snowball pokes, double-handing, crit spam and the mace wind-charge launch. */
public class UtilityTacticsTest {
	static final ItemDescriptor BED = ItemDescriptor.builder("minecraft:red_bed").count(1, 1).tags("minecraft:beds").block()
			.build();
	static final ItemDescriptor ROD = ItemDescriptor.builder("minecraft:fishing_rod").count(1, 1).durability(0, 64).build();
	static final ItemDescriptor SNOWBALLS = ItemDescriptor.builder("minecraft:snowball").count(16, 16).build();
	static final ItemDescriptor WIND = ItemDescriptor.builder("minecraft:wind_charge").count(16, 64).build();
	static final ItemDescriptor MACE = ItemDescriptor.builder("minecraft:mace").count(1, 1).durability(0, 500).weapon(6, 0.6)
			.build();
	static final BlockTraits BED_BLOCK = new BlockTraits("minecraft:red_bed", 2, false, false, false, false, 1, 0, 0.2,
			false, true, false, false, false);

	static ItemDescriptor blastArmor(String slot) {
		return ItemDescriptor.builder("minecraft:diamond_" + slot).count(1, 1).armor(slot, 5, 3)
				.enchants(Map.of("minecraft:blast_protection", 4)).build();
	}

	static AgentConfig config() {
		AgentConfig c = new AgentConfig();
		c.targetMode = TargetMode.NEAREST_PLAYER;
		return c;
	}

	/** Runs the agent against a standing target; applies rotation and hotbar selection. Stops when {@code stop} says so. */
	static int run(Agent a, Fixtures.FakeWorld w, Fixtures.SelfBuilder sb, Vec3d targetPos, int ticks,
			BiPredicate<ControlIntent, Fixtures.SelfBuilder> stop, EntityView... extra) {
		for (int t = 1; t <= ticks; t++) {
			EntityView[] all = new EntityView[extra.length + 1];
			all[0] = Fixtures.player(2, "Foe", targetPos, 20);
			System.arraycopy(extra, 0, all, 1, extra.length);
			ControlIntent in = a.tick(Fixtures.snapshot(t, sb.build(), w, all));
			if (in.rotation() != null) {
				sb.yaw = in.rotation().yaw();
				sb.pitch = in.rotation().pitch();
			}
			if (in.inventoryOp() instanceof InventoryOp.Select sel) sb.selected = sel.hotbar();
			if (stop.test(in, sb)) return t;
		}
		return -1;
	}

	@Test
	public void facingFollowsDirectionFromYRot() {
		assertArrayEquals(new int[] {0, 1}, UtilityTactics.facing(0));
		assertArrayEquals(new int[] {-1, 0}, UtilityTactics.facing(90));
		assertArrayEquals(new int[] {0, -1}, UtilityTactics.facing(180));
		assertArrayEquals(new int[] {1, 0}, UtilityTactics.facing(-90));
	}

	static Fixtures.SelfBuilder bedBomber() {
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("diamond", 7)).slot(3, BED)
				.slot(SelfView.ARMOR_FEET, blastArmor("boots")).slot(SelfView.ARMOR_LEGS, blastArmor("leggings"))
				.slot(SelfView.ARMOR_CHEST, blastArmor("chestplate")).slot(SelfView.ARMOR_HEAD, blastArmor("helmet"));
		sb.armor = 20;
		sb.toughness = 12;
		sb.dimension = "minecraft:the_nether";
		return sb;
	}

	@Test
	public void bedPlanKeepsBothHalvesOutOfEntities() {
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		w.bedWorks = false;
		Fixtures.SelfBuilder sb = bedBomber();
		EntityView foe = Fixtures.player(2, "Foe", new Vec3d(0.5, 64, 3.5), 20);
		UtilityTactics.BedPlan p = UtilityTactics.bedPlacement(Fixtures.snapshot(1, sb.build(), w, foe), foe, 4.5);
		assertNotNull(p);
		assertEquals(p.foot().offset(0, -1, 0), p.support());
		assertFalse("not in the foe's cell", p.foot().equals(new Pos(0, 64, 3)) || p.head().equals(new Pos(0, 64, 3)));
		assertTrue(p.evaluation().worth());
		// Without armour the same bomb would hurt us too much.
		Fixtures.SelfBuilder naked = new Fixtures.SelfBuilder().slot(3, BED);
		naked.health = 8;
		assertNull(UtilityTactics.bedPlacement(Fixtures.snapshot(1, naked.build(), w, foe), foe, 4.5));
	}

	@Test
	public void agentPlacesABedNextToTheFoeThenClicksItInTheNether() {
		AgentConfig c = config();
		c.allowExplosives = true;
		DecisionLog log = new DecisionLog(256);
		Agent a = new Agent(c, log);
		a.start(0, 7);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		w.bedWorks = false;
		Fixtures.SelfBuilder sb = bedBomber();
		Pos[] bed = new Pos[1];
		boolean[] clicked = new boolean[1];
		run(a, w, sb, new Vec3d(0.5, 64, 3.5), 60, (in, b) -> {
			ItemDescriptor held = b.inv.get(b.selected);
			if (bed[0] == null && in.useOnBlock() != null && held.id().equals("minecraft:red_bed")) {
				Pos foot = in.useOnBlock().offset(0, 1, 0);
				int[] f = UtilityTactics.facing(b.yaw);
				w.set(foot.x(), foot.y(), foot.z(), BED_BLOCK);
				w.set(foot.x() + f[0], foot.y(), foot.z() + f[1], BED_BLOCK);
				bed[0] = foot;
				b.slot(3, ItemDescriptor.EMPTY);
				return false;
			}
			if (bed[0] != null && in.useOnBlock() != null && w.traitsAt(in.useOnBlock().x(), in.useOnBlock().y(),
					in.useOnBlock().z()).id().endsWith("_bed")) {
				assertFalse("clicked with the weapon, not a bed", held.id().endsWith("_bed"));
				assertFalse("not sneaking (that would place instead)", in.sneak());
				clicked[0] = true;
				return true;
			}
			return false;
		});
		assertNotNull("bed placed", bed[0]);
		assertTrue("bed clicked", clicked[0]);
		assertTrue(a.utilityCounts()[0] >= 1 && a.utilityCounts()[1] >= 1);
	}

	@Test
	public void noBedBombWhereBedsWork() {
		AgentConfig c = config();
		c.allowExplosives = true;
		Agent a = new Agent(c, new DecisionLog(64));
		a.start(0, 7);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld(); // bedWorks = true (Overworld)
		Fixtures.SelfBuilder sb = bedBomber();
		run(a, w, sb, new Vec3d(0.5, 64, 3.5), 40, (in, b) -> {
			assertFalse(b.inv.get(b.selected).id().endsWith("_bed") && in.useOnBlock() != null);
			return false;
		});
		assertEquals(0, a.utilityCounts()[0]);
	}

	@Test
	public void agentCastsTheRodThenReelsIn() {
		DecisionLog log = new DecisionLog(256);
		Agent a = new Agent(config(), log);
		a.start(0, 11);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(2, ROD);
		sb.attackTicker = 0;
		int[] cast = {-1};
		int[] reel = {-1};
		int[] n = {0};
		run(a, w, sb, new Vec3d(0.5, 64, 8.5), 120, (in, b) -> {
			n[0]++;
			if (in.useOnce() && b.inv.get(b.selected).id().equals("minecraft:fishing_rod")) {
				if (cast[0] < 0) cast[0] = n[0];
				else {
					reel[0] = n[0];
					return true;
				}
			}
			return false;
		});
		assertTrue("cast", cast[0] > 0);
		assertTrue("reeled after the flight", reel[0] > cast[0] + 3);
		assertTrue(log.recent(256).stream().anyMatch(e -> e.summary().equals("cast rod")));
		assertTrue(log.recent(256).stream().anyMatch(e -> e.summary().equals("reel in rod")));
	}

	@Test
	public void agentThrowsSnowballsWhileClosingIn() {
		Agent a = new Agent(config(), new DecisionLog(128));
		a.start(0, 13);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(4, SNOWBALLS);
		boolean[] forward = new boolean[1];
		int t = run(a, w, sb, new Vec3d(0.5, 64, 12.5), 60, (in, b) -> {
			forward[0] |= in.forward();
			return in.useOnce() && b.inv.get(b.selected).id().equals("minecraft:snowball");
		});
		assertTrue("thrown", t > 0);
		assertTrue("kept walking at the target", forward[0]);
		// Switched off: no throw.
		AgentConfig off = config();
		off.useSnowballs = false;
		Agent b2 = new Agent(off, new DecisionLog(64));
		b2.start(0, 13);
		Fixtures.SelfBuilder sb2 = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(4, SNOWBALLS);
		assertEquals(-1, run(b2, w, sb2, new Vec3d(0.5, 64, 12.5), 60,
				(in, b) -> in.useOnce() && b.inv.get(b.selected).id().equals("minecraft:snowball")));
	}

	@Test
	public void doubleHandRule() {
		assertTrue(UtilityTactics.doubleHand(6, 2, true, true, false));
		assertFalse("one totem only", UtilityTactics.doubleHand(6, 1, true, true, false));
		assertFalse("healthy", UtilityTactics.doubleHand(15, 3, true, true, false));
		assertFalse("about to hit", UtilityTactics.doubleHand(6, 3, true, true, true));
		assertFalse("no explosion threat", UtilityTactics.doubleHand(6, 3, true, false, false));
	}

	@Test
	public void agentHoldsASecondTotemNearACrystalAtLowHealth() {
		Agent a = new Agent(config(), new DecisionLog(128));
		a.start(0, 17);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(5, Fixtures.TOTEM)
				.slot(SelfView.OFFHAND, Fixtures.TOTEM);
		sb.health = 5;
		sb.attackTicker = 0;
		EntityView crystal = new EntityView(9, "End Crystal", EntityView.Kind.END_CRYSTAL, new Vec3d(2.5, 64, 2.5),
				Vec3d.ZERO, io.github.waldas1981.mineprism.core.math.Box.ofCenterFeet(new Vec3d(2.5, 64, 2.5), 2, 2), 1, 1, 1,
				0, 0, true, false, false, false, false, 0, false, false, ItemDescriptor.EMPTY, ItemDescriptor.EMPTY, 0, 0);
		int t = run(a, w, sb, new Vec3d(0.5, 64, 6.5), 30, (in, b) -> b.selected == 5, crystal);
		assertTrue("totem selected in the main hand", t > 0);
		assertTrue(a.utilityCounts()[5] >= 1);
	}

	/** Ticks of the attack ticker at which the next hit is {@code readyIn} ticks away. */
	static int tickerFor(int readyIn) {
		return Math.max(0, MeleeRules.ticksUntilStrength(new AgentConfig().minAttackCharge, 1.6) - readyIn);
	}

	static boolean jumpsAt(boolean critSpam, int readyIn) {
		AgentConfig c = config();
		c.critSpam = critSpam;
		c.useJumpReset = false;
		Agent a = new Agent(c, new DecisionLog(64));
		a.start(0, 19);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6));
		sb.attackTicker = tickerFor(readyIn);
		boolean[] jumped = new boolean[1];
		run(a, w, sb, new Vec3d(0.5, 64, 2.8), 3, (in, b) -> {
			jumped[0] |= in.jump();
			return false;
		});
		return jumped[0];
	}

	@Test
	public void critSpamJumpsEarlier() {
		assertFalse("default crits wait until 2-6 ticks before the charge", jumpsAt(false, 10));
		assertTrue("crit spam jumps as soon as a falling hit can line up", jumpsAt(true, 10));
	}

	/**
	 * Sprint-crit state (26.3: a crit needs !sprinting): while sprinting in range the agent first lets go of forward
	 * and sprint, and only jumps once the sprint has really stopped, so the falling hit is a crit.
	 */
	@Test
	public void sprintCritStopsTheSprintBeforeTheJump() {
		AgentConfig c = config();
		c.useJumpReset = false;
		c.useHitSelect = false;
		Agent a = new Agent(c, new DecisionLog(64));
		a.start(0, 19);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6));
		sb.attackTicker = tickerFor(4);
		sb.sprinting = true;
		boolean[] released = new boolean[1], jumpedWhileSprinting = new boolean[1], jumpedAfter = new boolean[1];
		run(a, w, sb, new Vec3d(0.5, 64, 2.8), 6, (in, b) -> {
			if (b.sprinting) {
				if (in.jump()) jumpedWhileSprinting[0] = true;
				if (!in.forward() && !in.sprint()) {
					released[0] = true;
					b.sprinting = false; // vanilla stops sprinting without a forward impulse
				}
			} else if (in.jump()) {
				jumpedAfter[0] = true;
				return true;
			}
			return false;
		});
		assertTrue("forward and sprint released first", released[0]);
		assertFalse("no jump while still sprinting", jumpedWhileSprinting[0]);
		assertTrue("jumps once the sprint stopped", jumpedAfter[0]);
	}

	@Test
	public void maceKitLaunchesWithAWindCharge() {
		Agent a = new Agent(config(), new DecisionLog(256));
		a.start(0, 23);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, MACE).slot(1, WIND);
		ControlIntent[] launch = new ControlIntent[1];
		run(a, w, sb, new Vec3d(0.5, 64, 2.5), 400, (in, b) -> {
			if (in.label().equals("wind-charge launch") && in.useOnce()) {
				assertEquals("thrown with the charge in hand", "minecraft:wind_charge", b.inv.get(b.selected).id());
				assertTrue("looking down", b.pitch > 80);
				launch[0] = in;
				return true;
			}
			return false;
		});
		assertNotNull("launched within 400 ticks (15 % per eligible tick)", launch[0]);
		assertTrue(launch[0].useOnce());
		assertTrue(launch[0].jump());
	}
}
