package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.agent.Agent;
import io.github.waldas1981.mineprism.core.agent.ControlIntent;
import io.github.waldas1981.mineprism.core.agent.FallSave;
import io.github.waldas1981.mineprism.core.agent.FallSave.Inputs;
import io.github.waldas1981.mineprism.core.agent.FallSave.Method;
import io.github.waldas1981.mineprism.core.blocks.BlockTraits;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.diag.DecisionLog;
import io.github.waldas1981.mineprism.core.inventory.InventoryOp;
import io.github.waldas1981.mineprism.core.inventory.ItemClassifier;
import io.github.waldas1981.mineprism.core.inventory.ItemRole;
import io.github.waldas1981.mineprism.core.math.Angles;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.ItemDescriptor;
import io.github.waldas1981.mineprism.core.model.SelfView;
import io.github.waldas1981.mineprism.core.nav.Pos;
import java.util.function.BiPredicate;
import org.junit.Test;

/** Fall saves beyond water / cobweb / block clutches (user clutch list #24/25/73, #31/32/70, #37/39/74, #76, #77). */
public class FallSaveTest {
	static final BlockTraits STONE = Fixtures.FakeWorld.STONE;
	static final ItemDescriptor HAY = ItemDescriptor.builder("minecraft:hay_block").count(16, 64).block().build();
	static final ItemDescriptor SLIME = ItemDescriptor.builder("minecraft:slime_block").count(16, 64).block().build();
	static final ItemDescriptor LADDER = ItemDescriptor.builder("minecraft:ladder").count(16, 64).block().build();
	static final ItemDescriptor BOAT = ItemDescriptor.builder("minecraft:oak_boat").count(1, 1).build();
	static final ItemDescriptor WIND = ItemDescriptor.builder("minecraft:wind_charge").count(16, 64).build();
	static final ItemDescriptor PEARL = ItemDescriptor.builder("minecraft:ender_pearl").count(16, 16).build();
	static final ItemDescriptor ELYTRA = ItemDescriptor.builder("minecraft:elytra").count(1, 1).durability(0, 432).glider()
			.build();
	static final ItemDescriptor ROCKETS = ItemDescriptor.builder("minecraft:firework_rocket").count(16, 64).build();

	static Inputs in(double fall, double h, String block, boolean ladder, boolean boat, boolean elytra, boolean wind,
			boolean pearl, boolean pearlToLand) {
		return new Inputs(false, false, false, false, false, false, fall, -1.2, h, STONE, 20, block, ladder, boat, elytra,
				wind, pearl, pearlToLand);
	}

	@Test
	public void classifiesTheNewItems() {
		assertTrue(ItemClassifier.roles(HAY).contains(ItemRole.LANDING_BLOCK));
		assertFalse("landing blocks are kept out of bridging", ItemClassifier.roles(HAY).contains(ItemRole.BUILDING_BLOCK));
		assertTrue(ItemClassifier.roles(LADDER).contains(ItemRole.LADDER));
		assertFalse(ItemClassifier.roles(LADDER).contains(ItemRole.BUILDING_BLOCK));
		assertTrue(ItemClassifier.roles(BOAT).contains(ItemRole.BOAT));
		assertTrue(ItemClassifier.roles(ItemDescriptor.builder("minecraft:bamboo_raft").build()).contains(ItemRole.BOAT));
		assertTrue(ItemClassifier.roles(ROCKETS).contains(ItemRole.FIREWORK_ROCKET));
		assertTrue(ItemClassifier.roles(ItemDescriptor.builder("minecraft:fishing_rod").build()).contains(ItemRole.FISHING_ROD));
		assertTrue(ItemClassifier.roles(ItemDescriptor.builder("minecraft:egg").build()).contains(ItemRole.SNOWBALL));
		assertEquals(0.2, FallSave.landingBlockFactor("minecraft:hay_block"), 1e-9);
		assertEquals(0, FallSave.landingBlockFactor("minecraft:slime_block"), 1e-9);
		assertEquals(1, FallSave.landingBlockFactor("minecraft:stone"), 1e-9);
	}

	@Test
	public void choiceOrderPrefersFullSaves() {
		// 20 blocks onto stone: ~17 damage. Slime (x0) first, then ladder, elytra, hay (x0.2), boat, wind, pearl.
		assertEquals(Method.LANDING_BLOCK, FallSave.choose(in(10, 10, "minecraft:slime_block", true, true, true, true, true, false)).method());
		assertEquals(Method.LADDER, FallSave.choose(in(10, 10, "minecraft:hay_block", true, true, true, true, true, false)).method());
		assertEquals(Method.ELYTRA, FallSave.choose(in(10, 10, "minecraft:hay_block", false, true, true, true, true, false)).method());
		FallSave.Choice hay = FallSave.choose(in(10, 10, "minecraft:hay_block", false, true, false, true, true, false));
		assertEquals(Method.LANDING_BLOCK, hay.method());
		assertEquals("17 x 0.2 rounded down", 3, hay.damageAfter());
		assertEquals(Method.BOAT, FallSave.choose(in(10, 10, null, false, true, false, true, true, false)).method());
		assertEquals(Method.WIND_CHARGE, FallSave.choose(in(10, 10, null, false, false, false, true, true, false)).method());
		FallSave.Choice pearl = FallSave.choose(in(10, 10, null, false, false, false, false, true, false));
		assertEquals(Method.PEARL_DOWN, pearl.method());
		assertEquals(FallSave.PEARL_DAMAGE, pearl.damageAfter());
		// A pearl costs 5: not worth it for a 6-damage fall.
		assertEquals(Method.NONE, FallSave.choose(in(6, 3, null, false, false, false, false, true, false)).method());
		// Nothing to do: on the ground, a short fall, nothing in the hotbar.
		assertEquals(Method.NONE, FallSave.choose(in(3, 1, "minecraft:slime_block", true, true, true, true, true, false)).method());
		assertEquals(Method.NONE, FallSave.choose(in(10, 10, null, false, false, false, false, false, false)).method());
	}

	@Test
	public void voidNeedsElytraOrAPearlOntoLand() {
		assertEquals(Method.ELYTRA, FallSave.choose(in(10, Double.NaN, "minecraft:slime_block", true, true, true, true, true, true)).method());
		assertEquals(Method.PEARL_TO_LAND, FallSave.choose(in(10, Double.NaN, null, false, true, false, true, true, true)).method());
		assertEquals("no landing spot found", Method.NONE,
				FallSave.choose(in(10, Double.NaN, null, false, true, false, true, true, false)).method());
		assertTrue(FallSave.choose(in(10, Double.NaN, null, false, false, true, false, false, false)).expectedDamage() < 0);
	}

	@Test
	public void windChargeWindowNeedsTheExplosionBeforeTheLanding() {
		// Too high: the charge lands far below us (eye out of the 2.4 reach).
		assertFalse(FallSave.windChargeWindow(8, -1.2));
		// Too low: we land in the next move, before the charge ticks.
		assertFalse(FallSave.windChargeWindow(0.5, -1.2));
		// Somewhere in between there is a window for a typical fall speed.
		int hits = 0;
		for (double h = 0.1; h < 8; h += 0.05) if (FallSave.windChargeWindow(h, -1.2)) hits++;
		assertTrue("a window exists", hits > 0);
		// Every hit really satisfies the order: still airborne after the next move, eye within reach at the explosion.
		for (double h = 0.1; h < 8; h += 0.05) {
			if (!FallSave.windChargeWindow(h, -1.2)) continue;
			assertTrue(h + (-1.2) > 0);
		}
		assertFalse("rising: no", FallSave.windChargeWindow(2, 0.3));
		// Most falls from 6-36 blocks pass through a window at some tick; some step over it.
		int reach = 0, n = 0;
		for (double f = 6; f <= 36; f += 0.25, n++) if (FallSave.windChargeReachable(f, -1e-4)) reach++;
		assertTrue(reach > n / 2 && reach < n);
	}

	@Test
	public void ladderSpotNeedsAWallBesideTheLandingCell() {
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		assertNull(FallSave.ladderSpot(w, new Vec3d(0.5, 80, 0.5), 64));
		w.set(1, 64, 0, STONE); // wall at +x shows its west face (4) to us
		int[] spot = FallSave.ladderSpot(w, new Vec3d(0.5, 80, 0.5), 64);
		assertNotNull(spot);
		assertEquals(1, spot[0]);
		assertEquals(64, spot[1]);
		assertEquals(0, spot[2]);
		assertEquals(4, spot[3]);
	}

	@Test
	public void pearlShotFindsAnIslandAcrossTheVoid() {
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		w.voidWorld = true;
		w.fill(6, 60, -1, 8, 60, 1, STONE); // a 3x3 island 6-8 blocks east, top at y=61
		FallSave.PearlShot shot = FallSave.pearlToLand(w, new Vec3d(0.5, 66, 0.5), new Vec3d(0, -0.5, 0), 14, 30);
		assertNotNull(shot);
		assertEquals(61, shot.land().y());
		assertTrue(shot.land().x() >= 6 && shot.land().x() <= 8);
		Fixtures.FakeWorld empty = new Fixtures.FakeWorld();
		empty.voidWorld = true;
		assertNull("nothing to land on", FallSave.pearlToLand(empty, new Vec3d(0.5, 66, 0.5), Vec3d.ZERO, 14, 30));
	}

	/**
	 * Pearl knockback save (user clutch list #33): knocked off the platform over the void with only pearls, throw one
	 * back onto the platform.
	 */
	@Test
	public void agentKnockedIntoTheVoidPearlsBackOntoTheLand() {
		DecisionLog log = new DecisionLog(512);
		Agent a = agent(log);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		w.voidWorld = true;
		w.fill(-6, 63, -3, 0, 63, 3, STONE); // platform top at y=64, its east edge at x=1
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(6, PEARL);
		sb.onGround = false;
		sb.yaw = 90; // facing west, back at the platform after the hit
		double x = 1.6, y = 64.2, vx = 0.5, vy = 0.3, apex = y;
		boolean thrown = false;
		for (int t = 1; t <= 80 && !thrown && y > 20; t++) {
			sb.pos = new Vec3d(x, y, 0.5);
			sb.vel = new Vec3d(vx, vy, 0);
			apex = Math.max(apex, y);
			sb.fallDistance = apex - y; // vanilla counts the fall from the top of the arc
			ControlIntent in = a.tick(Fixtures.snapshot(t, sb.build(), w));
			if (Boolean.getBoolean("mineprism.test.trace")) System.out.printf("t=%d x=%.2f y=%.2f vy=%.2f yaw=%.1f pitch=%.1f sel=%d use=%b %s%n", t, x, y, vy, sb.yaw, sb.pitch, sb.selected, in.useOnce(), in.label());
			if (in.inventoryOp() instanceof InventoryOp.Select sel) sb.selected = sel.hotbar();
			if (in.useOnce() && sb.inv.get(sb.selected).id().equals("minecraft:ender_pearl")) {
				// Yaw 90 = facing -x (west), toward the platform.
				assertTrue("thrown back west at the platform: yaw " + sb.yaw, Math.abs(Angles.wrap(sb.yaw - 90)) < 25);
				// Fly the pearl actually thrown (this tick's view, plus our motion) and check where vanilla would put
				// us: the pearl's position at the start of the tick it hits.
				// The client applies this tick's rotation before the use.
				double ty = in.rotation() != null ? in.rotation().yaw() : sb.yaw, tp = in.rotation() != null ? in.rotation().pitch() : sb.pitch;
				Vec3d pv = io.github.waldas1981.mineprism.core.combat.Ballistics.direction(ty, tp).scale(1.5)
						.add(new Vec3d(vx, vy, 0));
				Vec3d pp = new Vec3d(x, y + 1.62 - 0.1, 0.5);
				Pos land = null;
				for (int k = 0; k < 80 && land == null; k++) {
					Vec3d nx = pp.add(pv);
					if (w.traitsAt((int) Math.floor(nx.x()), (int) Math.floor(nx.y()), (int) Math.floor(nx.z())).collision() > 0) {
						land = FallSave.landingUnder(w, pp);
						assertNotNull("the pearl hits at " + nx + " but the teleport point " + pp + " is not over land", land);
						break;
					}
					pp = nx;
					pv = new Vec3d(pv.x() * 0.99, pv.y() * 0.99 - 0.03, pv.z() * 0.99);
				}
				assertNotNull("the pearl came down on the platform", land);
				assertTrue("on the platform: " + land, land.x() <= 0 && land.y() == 64);
				thrown = true;
			}
			if (in.rotation() != null) {
				sb.yaw = in.rotation().yaw();
				sb.pitch = in.rotation().pitch();
			}
			x += vx;
			y += vy;
			vx *= 0.91;
			vy = (vy - 0.08) * 0.98;
		}
		assertTrue("pearl thrown back onto the land", thrown);
		assertTrue(log.recent(512).stream().anyMatch(e -> e.summary().equals("fall save: pearl to land")));
	}

	/** Over the void the pearl goes as soon as the fall starts; still rising (the hit's lift) it waits. */
	@Test
	public void voidPearlStartsAsSoonAsTheFallDoes() {
		FallSave.Inputs rising = new FallSave.Inputs(false, false, false, false, false, false, 0, 0.2, Double.NaN, null, 20,
				null, false, false, false, false, true, true);
		assertEquals(Method.NONE, FallSave.choose(rising).method());
		FallSave.Inputs jump = new FallSave.Inputs(false, false, false, false, false, false, 0.2, -0.1, Double.NaN, null, 20,
				null, false, false, false, false, true, true);
		assertEquals(Method.NONE, FallSave.choose(jump).method());
		FallSave.Inputs knocked = new FallSave.Inputs(false, false, false, false, false, false, 1.8, -0.5, Double.NaN, null, 20,
				null, false, false, false, false, true, true);
		assertEquals(Method.PEARL_TO_LAND, FallSave.choose(knocked).method());
	}

	// ---------------------------------------------------------------------------------------------------- agent loop

	/**
	 * Falls from {@code fromY} toward the floor at y=64 (vanilla air physics), applying the agent's rotation and
	 * hotbar selection. {@code onIntent(intent, builder)} returns true to stop. Returns the last intent.
	 */
	static ControlIntent fall(Agent a, Fixtures.FakeWorld w, Fixtures.SelfBuilder sb, double fromY,
			BiPredicate<ControlIntent, Fixtures.SelfBuilder> onIntent) {
		sb.onGround = false;
		double y = fromY, vy = 0;
		ControlIntent last = null;
		for (int t = 1; t <= 120 && y > 64; t++) {
			sb.pos = new Vec3d(sb.pos.x(), y, sb.pos.z());
			sb.fallDistance = fromY - y;
			sb.vel = new Vec3d(0, vy, 0);
			last = a.tick(Fixtures.snapshot(t, sb.build(), w));
			if (last.rotation() != null) {
				sb.yaw = last.rotation().yaw();
				sb.pitch = last.rotation().pitch();
			}
			if (last.inventoryOp() instanceof InventoryOp.Select sel) sb.selected = sel.hotbar();
			if (onIntent.test(last, sb)) return last;
			y = Math.max(64, y + vy);
			vy = (vy - 0.08) * 0.98;
		}
		return last;
	}

	static Agent agent(DecisionLog log) {
		Agent a = new Agent(new AgentConfig(), log);
		a.start(0, 31);
		return a;
	}

	@Test
	public void agentPlacesAHayBaleWhereTheFallEnds() {
		DecisionLog log = new DecisionLog(256);
		Agent a = agent(log);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(4, HAY);
		Pos[] placed = new Pos[1];
		fall(a, w, sb, 84, (in, b) -> {
			if (in.useOnBlock() != null && b.inv.get(b.selected).id().equals("minecraft:hay_block")) {
				assertEquals(1, in.useOnFace());
				assertTrue("in reach", b.pos.y() + 1.62 - 64 <= FallSave.USE_RANGE + 1e-9);
				placed[0] = in.useOnBlock();
				return true;
			}
			return false;
		});
		assertEquals(new Pos(0, 63, 0), placed[0]);
		assertTrue(log.recent(256).stream().anyMatch(e -> e.summary().equals("fall save: landing block")));
	}

	@Test
	public void slimeIsNotSneakedOnceItIsThere() {
		Agent a = agent(new DecisionLog(256));
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(2, SLIME);
		boolean[] sawSlimeCell = new boolean[1];
		fall(a, w, sb, 84, (in, b) -> {
			if (in.useOnBlock() != null && b.inv.get(b.selected).id().equals("minecraft:slime_block")) {
				w.set(0, 64, 0, new BlockTraits("minecraft:slime_block", 2, false, false, false, false, 0.4, 0, 0, false, true,
						false, false, false));
				sawSlimeCell[0] = true;
			} else if (sawSlimeCell[0]) {
				assertFalse("sneaking on slime cancels the bounce", in.sneak());
				return true;
			}
			return false;
		});
		assertTrue(sawSlimeCell[0]);
	}

	@Test
	public void agentHangsALadderOnTheWallBesideTheLandingCell() {
		DecisionLog log = new DecisionLog(256);
		Agent a = agent(log);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		w.fill(1, 64, 0, 1, 70, 0, STONE); // a wall east of the fall column
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(5, LADDER);
		ControlIntent[] use = new ControlIntent[1];
		double[] feet = new double[1];
		fall(a, w, sb, 84, (in, b) -> {
			if (in.useOnBlock() != null && b.inv.get(b.selected).id().equals("minecraft:ladder")) {
				use[0] = in;
				feet[0] = b.pos.y();
				assertTrue("looking down", b.pitch > 75);
				return true;
			}
			return false;
		});
		assertNotNull("ladder placed", use[0]);
		// Clicked on the floor under the landing cell, looking down: the ladder hangs itself on the wall.
		assertEquals(new Pos(0, 63, 0), use[0].useOnBlock());
		assertEquals("top face", 1, use[0].useOnFace());
		assertTrue("in reach", feet[0] + 1.62 - 64 <= FallSave.USE_RANGE + 1e-9);
		assertTrue(log.recent(256).stream().anyMatch(e -> e.summary().equals("fall save: ladder")));
	}

	@Test
	public void ladderCellIsWhereTheLastTickBeforeLandingStarts() {
		// Slow: a short drop ends in the landing cell itself.
		assertEquals(64, FallSave.ladderCellY(65.5, -0.3, 64));
		// Fast (~1.8 blocks a tick after 20 blocks): the last tick before landing can start a block higher.
		double y = 85, v = 0;
		while (y - 64 > 8) { y += v; v = (v - 0.08) * 0.98; }
		int ly = FallSave.ladderCellY(y, v, 64);
		double yy = y, vv = v;
		while (yy + vv > 64) { yy += vv; vv = (vv - 0.08) * 0.98; }
		assertEquals((int) Math.floor(yy), ly);
		assertTrue(ly >= 64 && ly <= 66);
	}

	/** The boat entity arrives a tick after the placement: only falls that leave 3 ticks in reach can board it. */
	@Test
	public void boatOnlyWhenThereIsTimeToBoard() {
		assertTrue(FallSave.boatInTime(9, 0));
		assertFalse("18 blocks (game test 19f): lands on the boat the tick after placing it", FallSave.boatInTime(18, 0));
	}

	@Test
	public void agentPlacesABoatThenTriesToBoardIt() {
		Agent a = agent(new DecisionLog(256));
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(6, BOAT);
		int[] placeTick = {-1};
		int[] n = {0};
		boolean[] boarded = new boolean[1];
		// From level view (pitch 0), like game test 19f: the save starts once the landing is known to hurt.
		fall(a, w, sb, 74, (in, b) -> {
			n[0]++;
			if (in.useOnce() && b.inv.get(b.selected).id().equals("minecraft:oak_boat")) {
				assertTrue(b.pitch > 75);
				assertTrue(b.pos.y() + 1.62 - 64 <= FallSave.BOAT_RANGE + 1e-9);
				placeTick[0] = n[0];
				b.slot(6, ItemDescriptor.EMPTY); // the boat left the hotbar
			}
			if (placeTick[0] > 0 && n[0] > placeTick[0]) {
				assertTrue("right-click the boat", in.useOnEntity());
				assertFalse("mounting fails while sneaking", in.sneak());
				boarded[0] = true;
				return true;
			}
			return false;
		});
		assertTrue(placeTick[0] > 0);
		assertTrue(boarded[0]);
	}

	@Test
	public void agentThrowsAWindChargeInTheWindow() {
		Agent a = agent(new DecisionLog(256));
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(7, WIND);
		double[] at = {Double.NaN, Double.NaN};
		double[] pitchAt = {Double.NaN};
		double prevPitch[] = {0};
		fall(a, w, sb, 85, (in, b) -> {
			// the throw uses the rotation reached before this tick's new one (per-frame aim)
			if (in.useOnce() && b.inv.get(b.selected).id().equals("minecraft:wind_charge")) {
				at[0] = b.pos.y() - 64;
				at[1] = b.vel.y();
				pitchAt[0] = prevPitch[0];
				return true;
			}
			prevPitch[0] = b.pitch;
			return false;
		});
		assertFalse("thrown", Double.isNaN(at[0]));
		assertTrue(FallSave.windChargeHits(at[0], at[1], pitchAt[0]));
	}

	@Test
	public void agentThrowsAPearlStraightDownWithNothingElse() {
		Agent a = agent(new DecisionLog(256));
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(8, PEARL);
		boolean[] thrown = new boolean[1];
		fall(a, w, sb, 90, (in, b) -> {
			if (in.useOnce() && b.inv.get(b.selected).id().equals("minecraft:ender_pearl")) {
				assertTrue(b.pitch > 80);
				thrown[0] = true;
				return true;
			}
			return false;
		});
		assertTrue(thrown[0]);
	}

	@Test
	public void agentOpensTheElytraWithAFreshJumpPress() {
		Agent a = agent(new DecisionLog(256));
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(SelfView.ARMOR_CHEST, ELYTRA);
		int[] presses = {0};
		boolean[] prev = {false};
		boolean[] glided = new boolean[1];
		fall(a, w, sb, 90, (in, b) -> {
			if (b.gliding) {
				assertTrue(in.rotation() != null && in.rotation().pitch() < 30);
				glided[0] = true;
				return true;
			}
			if (in.jump() && !prev[0]) {
				presses[0]++;
				b.gliding = true; // LocalPlayer starts gliding on a fresh press in the air
			}
			prev[0] = in.jump();
			return false;
		});
		assertTrue(presses[0] >= 1);
		assertTrue(glided[0]);
	}

	@Test
	public void switchedOffMeansNoSave() {
		AgentConfig c = new AgentConfig();
		c.useFallSaves = false;
		Agent a = new Agent(c, new DecisionLog(64));
		a.start(0, 3);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(8, PEARL).slot(4, HAY);
		fall(a, w, sb, 84, (in, b) -> {
			assertFalse(in.useOnce());
			assertNull(in.useOnBlock());
			return false;
		});
		assertEquals(0, a.fallSaveCounts()[0]);
	}
}
