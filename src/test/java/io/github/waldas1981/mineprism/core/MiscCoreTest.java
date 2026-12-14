package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.agent.ControlIntent;
import io.github.waldas1981.mineprism.core.agent.Movement;
import io.github.waldas1981.mineprism.core.blocks.BlockKnowledge;
import io.github.waldas1981.mineprism.core.blocks.BlockTraits;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.TargetTracker;
import java.io.StringReader;
import java.io.StringWriter;
import org.junit.Test;

public class MiscCoreTest {
	@Test
	public void steeringRoundTripsAllEightDirections() {
		for (double viewYaw : new double[] {0, 37, -120, 179}) {
			for (int k = 0; k < 8; k++) {
				double moveYaw = viewYaw + k * 45;
				Vec3d dir = new Vec3d(-Math.sin(Math.toRadians(moveYaw)), 0, Math.cos(Math.toRadians(moveYaw)));
				ControlIntent.Builder b = ControlIntent.builder();
				Movement.steer(b, viewYaw, dir);
				Vec3d back = Movement.keysToDirection(viewYaw, b.forward, b.back, b.left, b.right);
				assertTrue("yaw " + viewYaw + " k " + k, back.dot(dir) > 0.99);
			}
		}
	}

	@Test
	public void blockKnowledgeCuratedAndFallback() {
		BlockKnowledge k = new BlockKnowledge();
		BlockTraits web = k.classify(new BlockKnowledge.Measured("minecraft:cobweb", false, false, 4, 0.6, 1, 1, false,
				false, false, 4, false, false));
		assertEquals(0.25, web.slowFactor(), 1e-9);
		assertTrue(web.negatesFallDamage());
		assertEquals(Double.POSITIVE_INFINITY, BlockKnowledge.pathCost(web, true, false), 0);
		assertTrue(BlockKnowledge.pathCost(web, true, true) > 5);
		BlockTraits lava = k.classify(new BlockKnowledge.Measured("minecraft:lava", false, false, 100, 0.6, 1, 1, false,
				true, true, 100, false, false));
		assertEquals(Double.POSITIVE_INFINITY, BlockKnowledge.pathCost(lava, true, true), 0);
		BlockTraits obsidian = k.classify(new BlockKnowledge.Measured("minecraft:obsidian", true, true, 1200, 0.6, 1, 1,
				false, false, false, 50, false, false));
		assertTrue(obsidian.blastProof());
		assertTrue(obsidian.solid());
		// Unknown modded block with odd movement properties: flagged and penalised, not trusted.
		BlockTraits odd = k.classify(new BlockKnowledge.Measured("othermod:sticky_goo", false, false, 1, 0.6, 0.3, 1, false,
				false, false, 1, false, false));
		assertTrue(odd.unknown());
		assertTrue(BlockKnowledge.pathCost(odd, true, true) >= 4);
		// 26.3 cushions are measured as collision-less → passable.
		BlockTraits cushion = k.classify(new BlockKnowledge.Measured("minecraft:white_cushion", false, false, 0.8, 0.6, 1, 1,
				false, false, false, 0.8, false, false));
		assertTrue(cushion.passable());
		assertFalse(cushion.unknown());
	}

	@Test
	public void trackerPredictsConstantVelocityAndReportsUncertainty() {
		TargetTracker tr = new TargetTracker(2);
		Vec3d obs = new Vec3d(0, 64, 0);
		for (int t = 0; t < 30; t++) {
			Vec3d p = new Vec3d(0.2 * t, 64, 10);
			tr.observe(t, Fixtures.player(2, "E", p, new Vec3d(0.2, 0, 0), 20, 0), obs);
		}
		Vec3d pred = tr.predict(10);
		assertEquals(0.2 * 29 + 2.0, pred.x(), 0.25);
		double steady = tr.uncertainty(10);
		// Erratic movement increases the uncertainty estimate.
		TargetTracker er = new TargetTracker(3);
		for (int t = 0; t < 30; t++) {
			Vec3d p = new Vec3d((t % 4 < 2 ? 0.3 : -0.3) * (t % 2 == 0 ? 1 : 2), 64, 10);
			er.observe(t, Fixtures.player(3, "E", p, Vec3d.ZERO, 20, 0), obs);
		}
		assertTrue(er.uncertainty(10) > steady);
		assertTrue(er.strafeRate() > tr.strafeRate());
	}

	@Test
	public void configRoundTripAndValidation() throws Exception {
		AgentConfig c = new AgentConfig();
		c.targetMode = AgentConfig.TargetMode.NAMED_PLAYER;
		c.targetName = "  Steve  ";
		c.aimMaxSpeed = 999;
		c.seed = 1234;
		c.validate();
		assertEquals("Steve", c.targetName);
		assertEquals(180, c.aimMaxSpeed, 1e-9);
		StringWriter sw = new StringWriter();
		c.save(sw);
		AgentConfig back = AgentConfig.load(new StringReader(sw.toString()));
		assertEquals(c.toProperties(), back.toProperties());
		AgentConfig bad = AgentConfig.load(new StringReader("aimGain=banana\nkitMode=NOPE\nreactionTicksMin=-5\n"));
		assertEquals(new AgentConfig().aimGain, bad.aimGain, 1e-9);
		assertEquals(AgentConfig.KitMode.AUTO, bad.kitMode);
		assertEquals(0, bad.reactionTicksMin);
	}

	@Test
	public void autoResumeDefaultsToFiveSecondsAndIsClamped() {
		AgentConfig c = new AgentConfig();
		org.junit.Assert.assertEquals(5, c.autoResumeSeconds);
		c.autoResumeSeconds = 500;
		c.validate();
		org.junit.Assert.assertEquals(60, c.autoResumeSeconds);
		c.autoResumeSeconds = -3;
		c.validate();
		org.junit.Assert.assertEquals(0, c.autoResumeSeconds);
		java.util.Properties p = new AgentConfig().toProperties();
		p.setProperty("autoResumeSeconds", "12");
		org.junit.Assert.assertEquals(12, new AgentConfig().read(p).autoResumeSeconds);
	}

	@Test
	public void newTacticsConfigRoundTripsAndClamps() throws Exception {
		AgentConfig c = new AgentConfig();
		c.waterEscapesWebs = false;
		c.recoverBuckets = false;
		c.offensiveLava = false;
		c.offensiveWebs = false;
		c.preFightBuffs = false;
		c.shieldBaitGuard = false;
		c.sortHotbar = true;
		c.showProfiler = true;
		c.lavaRetrieveTicks = 5000;
		c.webCooldownTicks = 1;
		c.shieldBreakMaxDelay = 99;
		c.placementReach = 9;
		c.hotbarLayout = "axe,sword,-,water,bucket,web,heal,gapple,totem";
		c.validate();
		assertEquals(400, c.lavaRetrieveTicks);
		assertEquals(10, c.webCooldownTicks);
		assertEquals(20, c.shieldBreakMaxDelay);
		assertEquals(4.5, c.placementReach, 1e-9);
		StringWriter sw = new StringWriter();
		c.save(sw);
		AgentConfig back = AgentConfig.load(new StringReader(sw.toString()));
		assertEquals(c.toProperties(), back.toProperties());
		org.junit.Assert.assertFalse(back.waterEscapesWebs || back.recoverBuckets || back.offensiveLava || back.offensiveWebs
				|| back.preFightBuffs || back.shieldBaitGuard);
		org.junit.Assert.assertTrue(back.sortHotbar && back.showProfiler);
		assertEquals("axe,sword,-,water,bucket,web,heal,gapple,totem", back.hotbarLayout);
		io.github.waldas1981.mineprism.core.inventory.ItemRole[] l =
				io.github.waldas1981.mineprism.core.inventory.HotbarLayout.parse(back.hotbarLayout);
		assertEquals(io.github.waldas1981.mineprism.core.inventory.ItemRole.AXE, l[0]);
		org.junit.Assert.assertTrue(l[2] == null);
		assertEquals(io.github.waldas1981.mineprism.core.inventory.ItemRole.TOTEM, l[8]);
		// Older config files without the new keys keep the defaults.
		AgentConfig old = AgentConfig.load(new StringReader("aimGain=0.3\n"));
		org.junit.Assert.assertTrue(old.waterEscapesWebs && old.recoverBuckets && !old.allowLava && !old.sortHotbar);
		assertEquals(new AgentConfig().hotbarLayout, old.hotbarLayout);
	}
}
