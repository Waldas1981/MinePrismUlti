package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.agent.Agent;
import io.github.waldas1981.mineprism.core.agent.ControlIntent;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.diag.DecisionLog;
import io.github.waldas1981.mineprism.core.diag.LatencyProfiler;
import io.github.waldas1981.mineprism.core.inventory.InventoryOp;
import io.github.waldas1981.mineprism.core.inventory.InventoryPlanner;
import io.github.waldas1981.mineprism.core.inventory.ItemRole;
import io.github.waldas1981.mineprism.core.math.SeededRandom;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.EntityView;
import io.github.waldas1981.mineprism.core.model.ItemDescriptor;
import io.github.waldas1981.mineprism.core.model.SelfView;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/**
 * Micro-benchmarks of the decision core (no Minecraft): per-tick decision latency in a scripted fight with
 * obstacles, and inventory planning on a full inventory. Results are printed with a "MinePrism bench" prefix and
 * written to build/mineprism-bench.txt so CI can publish them. The assertions are deliberately loose (they only
 * catch pathological regressions); the numbers depend on the machine and are reported, not promised.
 */
public class BenchmarkTest {
	private static final List<String> lines = new ArrayList<>();

	private static void report(String s) {
		String line = "MinePrism bench " + s;
		System.out.println(line);
		lines.add(line);
		File f = new File("build/mineprism-bench.txt");
		f.getParentFile().mkdirs();
		try (FileWriter w = new FileWriter(f)) {
			for (String l : lines) w.write(l + "\n");
		} catch (IOException ignored) {
			// reporting only
		}
	}

	@Test
	public void decisionLatencyInScriptedFight() {
		AgentConfig c = new AgentConfig();
		c.allowLava = true;
		Agent a = new Agent(c, new DecisionLog(256));
		a.start(0, 2024);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		SeededRandom r = new SeededRandom(7);
		for (int i = 0; i < 60; i++) { // scattered pillars so path planning has work to do
			int x = r.rangeInt(-20, 20), z = r.rangeInt(-20, 20);
			w.set(x, 64, z, Fixtures.FakeWorld.STONE).set(x, 65, z, Fixtures.FakeWorld.STONE);
		}
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("diamond", 7))
				.slot(1, Fixtures.axe("diamond", 9)).slot(2, Fixtures.WATER_BUCKET).slot(3, Fixtures.COBWEBS)
				.slot(4, Fixtures.SPLASH_HEAL).slot(5, Fixtures.GAPPLE).slot(6, Fixtures.LAVA_BUCKET)
				.slot(40, Fixtures.SHIELD);
		LatencyProfiler prof = new LatencyProfiler(20000, 2_000_000);
		int warm = 2000, n = 20000;
		for (int t = 1; t <= warm + n; t++) {
			double ang = t * 0.02;
			double radius = 3 + 6 * (0.5 + 0.5 * Math.sin(t * 0.005));
			Vec3d ep = new Vec3d(0.5 + radius * Math.cos(ang), 64, 0.5 + radius * Math.sin(ang));
			Vec3d ev = new Vec3d(-radius * Math.sin(ang) * 0.02, 0, radius * Math.cos(ang) * 0.02);
			EntityView e = Fixtures.player(2, "E", ep, ev, 20, t % 20 == 0 ? 10 : 0);
			sb.health = 6 + 14 * (0.5 + 0.5 * Math.cos(t * 0.003));
			sb.attackTicker = t % 25;
			SelfView self = sb.build();
			long t0 = System.nanoTime();
			ControlIntent i = a.tick(Fixtures.snapshot(t, self, w, e));
			long dt = System.nanoTime() - t0;
			if (t > warm) prof.record(dt);
			if (t > warm && dt > 2_000_000 && System.getenv("BENCH_DEBUG") != null) System.out.println("slow " + dt / 1e6 + " " + i.label() + " replans=" + a.replans());
			if (i.rotation() != null) {
				sb.yaw = i.rotation().yaw();
				sb.pitch = i.rotation().pitch();
			}
			if (i.inventoryOp() instanceof InventoryOp.Select s) sb.selected = s.hotbar();
		}
		LatencyProfiler.Stats s = prof.stats();
		report("agent.tick scripted fight: " + s.format() + String.format(", mean %.3f ms, over 2 ms: %d", s.meanMs(),
				s.overBudget()));
		assertTrue("p99 decision latency pathological: " + s.format(), s.p99Ms() < 25);
	}

	@Test
	public void inventoryPlanningOnFullInventory() {
		SeededRandom r = new SeededRandom(11);
		ItemDescriptor[] pool = {Fixtures.sword("iron", 6), Fixtures.axe("iron", 9), Fixtures.WATER_BUCKET, Fixtures.BUCKET,
				Fixtures.COBWEBS, Fixtures.SPLASH_HEAL, Fixtures.GAPPLE, Fixtures.STEAK, Fixtures.TOTEM, Fixtures.SHIELD,
				Fixtures.LAVA_BUCKET};
		LatencyProfiler prof = new LatencyProfiler(5000, 1_000_000);
		InventoryPlanner.Needs needs = new InventoryPlanner.Needs(ItemRole.TOTEM, List.of(ItemRole.MELEE, ItemRole.AXE,
				ItemRole.WATER_BUCKET, ItemRole.COBWEB, ItemRole.SPLASH_HEAL_POTION, ItemRole.GOLDEN_APPLE, ItemRole.FOOD),
				true, ItemRole.WATER_BUCKET, false, 0.9,
				io.github.waldas1981.mineprism.core.inventory.HotbarLayout.parse("sword,axe,water,lava,web,heal,gapple,pearl,food"),
				true);
		for (int k = 0; k < 6000; k++) {
			Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder();
			for (int i = 0; i <= 35; i++) sb.slot(i, pool[r.rangeInt(0, pool.length - 1)]);
			SelfView s = sb.build();
			long t0 = System.nanoTime();
			InventoryPlanner.next(s, needs, true);
			long dt = System.nanoTime() - t0;
			if (k >= 1000) prof.record(dt);
		}
		LatencyProfiler.Stats s = prof.stats();
		report("InventoryPlanner.next full inventory: " + s.format());
		assertTrue(s.p99Ms() < 25);
	}
}
