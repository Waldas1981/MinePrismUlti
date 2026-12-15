package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.agent.Agent;
import io.github.waldas1981.mineprism.core.agent.ControlIntent;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.diag.DecisionLog;
import io.github.waldas1981.mineprism.core.inventory.InventoryOp;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.ItemDescriptor;
import java.util.Map;
import org.junit.Test;

/** Trident throw: only a Loyalty trident (it returns), held for the 10-tick throw threshold, released on aim. */
public class TridentTest {
	static ItemDescriptor trident(Map<String, Integer> ench) {
		return ItemDescriptor.builder("minecraft:trident").count(1, 1).durability(0, 250).weapon(8, 1.1).enchants(ench)
				.build();
	}

	/** Runs the agent with an opponent 15 blocks away; returns {ticks the use key was held with the trident, released}. */
	static int[] run(ItemDescriptor tri, boolean enabled, DecisionLog log) {
		AgentConfig c = new AgentConfig();
		c.targetMode = AgentConfig.TargetMode.NEAREST_PLAYER;
		c.useTridentThrow = enabled;
		Agent a = new Agent(c, log);
		a.start(0, 5);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("iron", 6)).slot(2, tri);
		sb.pos = new Vec3d(0.5, 64, 0.5);
		int held = 0, maxHeld = 0, released = 0;
		for (int t = 1; t <= 120; t++) {
			ControlIntent in = a.tick(Fixtures.snapshot(t, sb.build(), w,
					Fixtures.player(2, "Enemy", new Vec3d(0.5, 64, 15.5), 20)));
			if (in.rotation() != null) {
				sb.yaw = in.rotation().yaw();
				sb.pitch = in.rotation().pitch();
			}
			if (in.inventoryOp() instanceof InventoryOp.Select sel) sb.selected = sel.hotbar();
			boolean triInHand = sb.inv.get(sb.selected).id().equals("minecraft:trident");
			if (in.holdUse() && triInHand) {
				sb.usingItem = true;
				sb.useTicks++;
				held++;
				maxHeld = Math.max(maxHeld, sb.useTicks);
			} else {
				if (sb.usingItem && triInHand && sb.useTicks >= 10) released++;
				sb.usingItem = false;
				sb.useTicks = 0;
			}
			sb.pos = new Vec3d(0.5, 64, 0.5); // stand still: we only check the throw decision
		}
		return new int[] {held, released, maxHeld};
	}

	@Test
	public void throwsALoyaltyTridentAfterTheThreshold() {
		DecisionLog log = new DecisionLog(512);
		int[] r = run(trident(Map.of("minecraft:loyalty", 3)), true, log);
		assertTrue("released at least once: " + r[1], r[1] >= 1);
		assertTrue("held at least 10 ticks before release: " + r[2], r[2] >= 10);
		assertTrue(log.recent(512).stream().anyMatch(e -> e.summary().equals("throw trident (Loyalty)")));
	}

	@Test
	public void neverThrowsATridentThatWouldBeLostOrLaunchUs() {
		int[] noLoyalty = run(trident(Map.of()), true, new DecisionLog(64));
		assertEquals("no Loyalty: never charged for a throw", 0, noLoyalty[0]);
		int[] riptide = run(trident(Map.of("minecraft:loyalty", 1, "minecraft:riptide", 1)), true, new DecisionLog(64));
		assertEquals("Riptide launches the thrower", 0, riptide[0]);
		int[] off = run(trident(Map.of("minecraft:loyalty", 3)), false, new DecisionLog(64));
		assertEquals("switched off", 0, off[0]);
	}

	@Test
	public void switchPersists() {
		AgentConfig c = new AgentConfig();
		c.useTridentThrow = false;
		AgentConfig back = new AgentConfig();
		back.read(c.toProperties());
		assertFalse(back.useTridentThrow);
	}
}
