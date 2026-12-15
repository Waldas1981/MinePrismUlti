package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.agent.Agent;
import io.github.waldas1981.mineprism.core.agent.ControlIntent;
import io.github.waldas1981.mineprism.core.config.AgentConfig;
import io.github.waldas1981.mineprism.core.diag.DecisionLog;
import io.github.waldas1981.mineprism.core.inventory.InventoryOp;
import io.github.waldas1981.mineprism.core.math.Box;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.EntityView;
import io.github.waldas1981.mineprism.core.model.ItemDescriptor;
import org.junit.Test;

/**
 * Regression tests for problems found by the feature audit (docs/feature-audit.md). Each test reproduces a case
 * where a feature existed in code but was not selected or not executed in a fight, and failed before its fix.
 */
public class FeatureAuditTest {

	static EntityView opponent(Vec3d pos, boolean blocking) {
		return new EntityView(2, "Opponent", EntityView.Kind.PLAYER, pos, Vec3d.ZERO, Box.ofCenterFeet(pos, 0.6, 1.8), 1.62,
				20, 20, 0, 20, true, false, false, blocking, blocking, 0, false, false, Fixtures.sword("diamond", 7),
				Fixtures.SHIELD, 180, 0);
	}

	/** Runs the agent for {@code ticks} ticks against a stationary opponent; returns the hotbar slot it ends up holding. */
	static int heldAfter(Fixtures.SelfBuilder sb, EntityView foe, int ticks, int[] attacksBySlot) {
		Agent agent = new Agent(new AgentConfig(), new DecisionLog(256));
		agent.start(0, 7);
		Fixtures.FakeWorld w = new Fixtures.FakeWorld();
		int selected = sb.selected;
		for (int t = 1; t <= ticks; t++) {
			sb.selected = selected;
			ItemDescriptor held = sb.inv.get(selected);
			sb.attackDamage = Double.isNaN(held.attackDamage()) ? 1 : held.attackDamage();
			sb.attackSpeed = Double.isNaN(held.attackSpeed()) ? 4 : held.attackSpeed();
			sb.attackTicker = sb.attackTicker + 1;
			ControlIntent in = agent.tick(Fixtures.snapshot(t, sb.build(), w, foe));
			if (in.inventoryOp() instanceof InventoryOp.Select s) {
				if (s.hotbar() != selected) sb.attackTicker = 0;
				selected = s.hotbar();
			}
			if (in.attackEntity() == foe.id()) {
				attacksBySlot[selected]++;
				sb.attackTicker = 0;
			}
		}
		return selected;
	}

	static Fixtures.SelfBuilder swordAxeShield() {
		Fixtures.SelfBuilder sb = new Fixtures.SelfBuilder();
		sb.pos = new Vec3d(0.5, 64, 0.5);
		sb.slot(0, Fixtures.sword("diamond", 7));
		sb.slot(1, Fixtures.axe("diamond", 9));
		sb.slot(40, Fixtures.SHIELD);
		sb.slot(8, Fixtures.STEAK);
		sb.selected = 0;
		sb.attackTicker = 100;
		return sb;
	}

	/**
	 * Audit finding F1: with a sword, an axe and a shield the kit was detected as AXE_SHIELD and the axe was forced as
	 * the main weapon (diamond: 9 x 1.0 = 9 vs 7 x 1.6 = 11.2 DPS), so against an opponent who never blocks the agent always
	 * swung slowly and was out-traded (DuelSim UTILITY kit: 23 dealt / 66 taken vs RUSHER). The axe should only be
	 * the weapon when there is no sword, or for the shield disable.
	 */
	@Test
	public void swordAxeShieldKitFightsWithTheSwordWhenTheOpponentDoesNotBlock() {
		int[] attacks = new int[41];
		int held = heldAfter(swordAxeShield(), opponent(new Vec3d(0.5, 64, 3.0), false), 80, attacks);
		assertEquals("holds the sword", 0, held);
		assertTrue("attacked with the sword", attacks[0] > 0);
		assertEquals("never swung the axe at an unshielded opponent", 0, attacks[1]);
	}

	/** Axe-only kit (no sword) still fights with the axe. */
	@Test
	public void axeShieldKitWithoutSwordStillUsesTheAxe() {
		Fixtures.SelfBuilder sb = swordAxeShield();
		sb.slot(0, ItemDescriptor.EMPTY);
		sb.selected = 1;
		int[] attacks = new int[41];
		int held = heldAfter(sb, opponent(new Vec3d(0.5, 64, 3.0), false), 80, attacks);
		assertEquals(1, held);
		assertTrue(attacks[1] > 0);
	}
}
