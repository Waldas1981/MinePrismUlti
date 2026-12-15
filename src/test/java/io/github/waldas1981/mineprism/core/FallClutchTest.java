package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.agent.Agent;
import io.github.waldas1981.mineprism.core.agent.ControlIntent;
import io.github.waldas1981.mineprism.core.agent.FallClutch;
import io.github.waldas1981.mineprism.core.agent.FallClutch.Inputs;
import io.github.waldas1981.mineprism.core.agent.FallClutch.Method;
import io.github.waldas1981.mineprism.core.blocks.BlockKnowledge;
import io.github.waldas1981.mineprism.core.blocks.BlockTraits;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.diag.DecisionLog;
import io.github.waldas1981.mineprism.core.inventory.InventoryOp;
import io.github.waldas1981.mineprism.core.nav.Pos;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.ItemDescriptor;
import org.junit.Test;

/** Fall clutches: water first, cobweb where water evaporates (or none is held); landing blocks that take the fall. */
public class FallClutchTest {
	private static final BlockTraits STONE = Fixtures.FakeWorld.STONE;

	/** Classified like the client does it (curated knowledge applied). */
	private static BlockTraits block(String id, double speed) {
		return new BlockKnowledge().classify(new BlockKnowledge.Measured(id, true, true, 0.5, 0.6, speed, 1, false, false,
				false, 0.5, false, false));
	}

	private static Inputs in(double fd, double h, BlockTraits landing, boolean water, boolean evaporates, boolean web) {
		return new Inputs(false, false, false, fd, -1.0, h, landing, true, water, evaporates, true, web);
	}

	@Test
	public void vanillaFallDamageFormula() {
		// floor(fd - 3): a 16-block fall = 13 damage; 3 blocks = 0 (LivingEntity.calculateFallDamage, probe 17).
		assertEquals(13, FallClutch.predictedDamage(6, 10, STONE));
		assertEquals(0, FallClutch.predictedDamage(3, 0, STONE));
		// Hay bale / honey block: x0.2 (HayBlock/HoneyBlock.fallOn), so 16 blocks -> floor(13 * 0.2) = 2.
		BlockTraits hay = block("minecraft:hay_block", 1);
		assertEquals(2, FallClutch.predictedDamage(16, 0, hay));
		BlockTraits honey = block("minecraft:honey_block", 0.4);
		assertEquals("honey reduces, it does not negate", 2, FallClutch.predictedDamage(16, 0, honey));
		assertEquals(0, FallClutch.predictedDamage(30, 0, Fixtures.FakeWorld.WATER));
		assertEquals(0, FallClutch.predictedDamage(30, 0, Fixtures.FakeWorld.WEB));
		assertEquals(-1, FallClutch.predictedDamage(30, Double.NaN, STONE));
	}

	@Test
	public void choosesWaterThenCobwebAndExplainsNone() {
		assertEquals(Method.WATER, FallClutch.choose(in(8, 10, STONE, true, false, true)).method());
		assertEquals("water evaporates: web", Method.COBWEB, FallClutch.choose(in(8, 10, STONE, true, true, true)).method());
		assertEquals(Method.COBWEB, FallClutch.choose(in(8, 10, STONE, false, false, true)).method());
		FallClutch.Choice none = FallClutch.choose(in(8, 10, STONE, true, true, false));
		assertEquals(Method.NONE, none.method());
		assertTrue(none.reason(), none.reason().contains("evaporates"));
		assertEquals("water below takes the fall", Method.NONE,
				FallClutch.choose(in(8, 10, Fixtures.FakeWorld.WATER, true, false, true)).method());
		FallClutch.Choice voidFall = FallClutch.choose(in(8, Double.NaN, null, true, false, true));
		assertEquals(Method.NONE, voidFall.method());
		assertTrue(voidFall.reason().contains("void clutch not implemented"));
		// A small hit is not worth being stuck in a web; the bucket costs nothing, so water still goes.
		BlockTraits hay = block("minecraft:hay_block", 1);
		assertEquals(Method.NONE, FallClutch.choose(in(8, 4, hay, false, false, true)).method());
		assertEquals(Method.WATER, FallClutch.choose(in(5.5, 1, STONE, true, false, true)).method());
		// Not yet falling fast / far enough, or gliding.
		assertEquals(Method.NONE, FallClutch.choose(in(4, 10, STONE, true, false, true)).method());
		assertEquals(Method.NONE, FallClutch.choose(new Inputs(false, false, true, 8, -1, 10, STONE, true, true, false, true,
				true)).method());
	}

	/** Falls from y=80 onto stone at y=64; returns the use-on-block target issued with a web in hand, or null. */
	static Pos webFall(String dimension, boolean withWater, DecisionLog log) {
		AgentConfig c = new AgentConfig();
		Agent a = new Agent(c, log);
		a.start(0, 21);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(3, Fixtures.COBWEBS);
		if (withWater) sb.slot(1, Fixtures.WATER_BUCKET);
		sb.dimension = dimension;
		sb.onGround = false;
		double y = 80, vy = 0;
		for (int t = 1; t <= 80 && y > 64; t++) {
			sb.pos = new Vec3d(0.5, y, 0.5);
			sb.fallDistance = 80 - y;
			sb.vel = new Vec3d(0, vy, 0);
			ControlIntent intent = a.tick(Fixtures.snapshot(t, sb.build(), w));
			if (intent.rotation() != null) {
				sb.yaw = intent.rotation().yaw();
				sb.pitch = intent.rotation().pitch();
			}
			if (intent.inventoryOp() instanceof InventoryOp.Select sel) sb.selected = sel.hotbar();
			ItemDescriptor held = sb.inv.get(sb.selected);
			if (intent.useOnBlock() != null && held.id().equals("minecraft:cobweb")) {
				assertEquals("top face", 1, intent.useOnFace());
				assertTrue("in reach when used", sb.pos.y() + 1.62 - 64 <= FallClutch.USE_RANGE + 1e-9);
				return intent.useOnBlock();
			}
			if (withWater && intent.useOnce() && held.id().equals("minecraft:water_bucket")) return null;
			y = Math.max(64, y + vy);
			vy = (vy - 0.08) * 0.98;
		}
		return null;
	}

	@Test
	public void agentPlacesAWebUnderItselfInTheNether() {
		DecisionLog log = new DecisionLog(256);
		Pos p = webFall("minecraft:the_nether", true, log);
		assertEquals("web goes on the landing block's top face", new Pos(0, 63, 0), p);
		assertTrue(log.recent(256).stream().anyMatch(e -> e.summary().equals("cobweb clutch")
				&& e.facts().contains("water evaporates")));
	}

	/** Regression (CI game test 12, beta.3 draft): with only water in the Nether the skipped clutch must be explained. */
	@Test
	public void netherWithOnlyWaterLogsWhyThereIsNoClutch() {
		DecisionLog log = new DecisionLog(256);
		Agent a = new Agent(new AgentConfig(), log);
		a.start(0, 9);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.WATER_BUCKET);
		sb.dimension = "minecraft:the_nether";
		sb.onGround = false;
		double y = 80;
		for (int t = 1; t <= 30; t++) {
			sb.pos = new Vec3d(0.5, y, 0.5);
			sb.fallDistance = 80 - y;
			sb.vel = new Vec3d(0, -0.8, 0);
			ControlIntent in = a.tick(Fixtures.snapshot(t, sb.build(), w));
			assertTrue("no bucket use in the Nether", !in.useOnce());
			y -= 0.6;
		}
		assertTrue(log.recent(256).stream().anyMatch(e -> e.summary().contains("water evaporates")));
	}

	@Test
	public void waterStaysFirstWhereItWorks() {
		assertEquals("water clutch, not the web, in the Overworld", null,
				webFall("minecraft:overworld", true, new DecisionLog(64)));
		assertEquals(new Pos(0, 63, 0), webFall("minecraft:overworld", false, new DecisionLog(64)));
	}

	@Test
	public void noWebClutchWhenWebsAreNotAllowed() {
		Inputs i = new Inputs(false, false, false, 8, -1, 10, STONE, true, false, false, false, true);
		assertEquals(Method.NONE, FallClutch.choose(i).method());
	}
}
