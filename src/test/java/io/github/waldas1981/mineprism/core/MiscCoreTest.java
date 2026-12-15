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

	@Test
	public void oldAimDefaultsMigrateButUserChoicesAreKept() throws Exception {
		// A file written by 1.2.0-beta.1 with the old defaults: artificial noise is switched off.
		AgentConfig oldDefaults = AgentConfig.load(new StringReader("aimNoise=0.35\naimGain=0.45\n"));
		assertEquals(0.0, oldDefaults.aimNoise, 1e-9);
		assertEquals(0.5, oldDefaults.aimGain, 1e-9);
		assertTrue(oldDefaults.frameAim);
		assertEquals(0.0, oldDefaults.aimOvershoot, 1e-9);
		// A value the user picked is kept.
		AgentConfig chosen = AgentConfig.load(new StringReader("aimNoise=0.8\naimGain=0.3\n"));
		assertEquals(0.8, chosen.aimNoise, 1e-9);
		assertEquals(0.3, chosen.aimGain, 1e-9);
		// Files written now carry aimModel, so a deliberate 0.35 survives a round trip.
		AgentConfig c = new AgentConfig();
		c.aimNoise = 0.35;
		c.frameAim = false;
		c.aimOvershoot = 0.2;
		AgentConfig back = AgentConfig.load(new StringReader(c.serialize()));
		assertEquals(0.35, back.aimNoise, 1e-9);
		assertFalse(back.frameAim);
		assertEquals(0.2, back.aimOvershoot, 1e-9);
	}

	@Test
	public void configHistoryKeepsPreSessionSettingsAndRollbackIsUndoable() throws Exception {
		java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("mineprism-cfg");
		java.nio.file.Path file = dir.resolve("mineprism-ulti.properties");
		AgentConfig original = new AgentConfig();
		original.reactionTicksMin = 3;
		java.nio.file.Files.writeString(file, original.serialize());

		// A session: two changes. The snapshot is the on-disk config before the first one.
		io.github.waldas1981.mineprism.core.config.ConfigHistory h = new io.github.waldas1981.mineprism.core.config.ConfigHistory(file);
		assertFalse(h.hasPrevious());
		AgentConfig c = AgentConfig.load(new StringReader(java.nio.file.Files.readString(file)));
		assertEquals(original.serialize(), c.serialize()); // serialize/load round trip, deterministic
		h.save(c.serialize()); // unchanged: no snapshot, no write
		assertFalse(h.hasPrevious());
		c.reactionTicksMin = 5;
		h.save(c.serialize());
		c.drainHostileFluids = false;
		h.save(c.serialize());
		assertTrue(h.hasPrevious());

		AgentConfig restored = AgentConfig.load(new StringReader(h.rollback()));
		assertEquals(3, restored.reactionTicksMin);
		assertTrue(restored.drainHostileFluids);
		assertEquals(original.serialize(), java.nio.file.Files.readString(file));
		// Rolling back again undoes the rollback.
		AgentConfig undone = AgentConfig.load(new StringReader(h.rollback()));
		assertEquals(5, undone.reactionTicksMin);
		assertFalse(undone.drainHostileFluids);
		// A new session with no file yet has nothing to roll back to.
		io.github.waldas1981.mineprism.core.config.ConfigHistory fresh =
				new io.github.waldas1981.mineprism.core.config.ConfigHistory(dir.resolve("other.properties"));
		fresh.save(c.serialize());
		assertFalse(fresh.hasPrevious());
		assertEquals(null, fresh.rollback());
	}

	@Test
	public void matchRecordIsOneEscapedJsonLineWithCountsAndReactions() {
		io.github.waldas1981.mineprism.core.diag.DecisionLog log = new io.github.waldas1981.mineprism.core.diag.DecisionLog(64);
		log.add(1, io.github.waldas1981.mineprism.core.diag.DecisionLog.Kind.FAILURE, "place failed", "", Double.NaN);
		log.add(2, io.github.waldas1981.mineprism.core.diag.DecisionLog.Kind.GOAL, "engage", "", Double.NaN);
		io.github.waldas1981.mineprism.core.diag.ActionMetrics m = new io.github.waldas1981.mineprism.core.diag.ActionMetrics();
		m.action();
		m.action();
		m.failure();
		m.trigger("web", 10);
		m.respond("web", 14);
		String j = io.github.waldas1981.mineprism.core.diag.MatchRecord.json("1.2.0", "26.3", 100, 1300,
				"stopped \"by\" user\n", "AUTO", 0xabc, log, m);
		assertFalse(j.contains("\n"));
		assertTrue(j, j.startsWith("{\"mod\":\"1.2.0\",\"mc\":\"26.3\",\"ticks\":1200,"));
		assertTrue(j, j.contains("\"end\":\"stopped \\\"by\\\" user\\n\""));
		assertTrue(j, j.contains("\"config\":\"00000abc\""));
		assertTrue(j, j.contains("\"actions\":2,\"failures\":1,"));
		assertTrue(j, j.contains("\"failure\":1") && j.contains("\"goal\":1"));
		assertTrue(j, j.endsWith("\"reaction\":{\"web\":{\"median\":4.0,\"n\":1}}}"));
		// Valid JSON for the bundled parser.
		Object parsed = io.github.waldas1981.mineprism.core.catalog.MiniJson.parse(j);
		assertTrue(parsed instanceof java.util.Map);
	}
}
