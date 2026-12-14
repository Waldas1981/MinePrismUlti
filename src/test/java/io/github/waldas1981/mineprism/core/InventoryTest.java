package io.github.waldas1981.mineprism.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import io.github.waldas1981.mineprism.core.config.AgentConfig.KitMode;
import io.github.waldas1981.mineprism.core.inventory.InventoryExecutor;
import io.github.waldas1981.mineprism.core.inventory.InventoryOp;
import io.github.waldas1981.mineprism.core.inventory.InventoryPlanner;
import io.github.waldas1981.mineprism.core.inventory.ItemClassifier;
import io.github.waldas1981.mineprism.core.inventory.ItemRole;
import io.github.waldas1981.mineprism.core.inventory.KitDetector;
import io.github.waldas1981.mineprism.core.math.SeededRandom;
import io.github.waldas1981.mineprism.core.model.ItemDescriptor;
import io.github.waldas1981.mineprism.core.model.SelfView;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.Test;

public class InventoryTest {
	private static InventoryPlanner.Needs needs(ItemRole offhand, ItemRole hold) {
		return new InventoryPlanner.Needs(offhand, List.of(ItemRole.MELEE, ItemRole.GOLDEN_APPLE), true, hold, false, 0.92);
	}

	@Test
	public void classificationIgnoresNamesAndUsesComponents() {
		// A stick (no attack damage attribute) is not a weapon, whatever it is called.
		ItemDescriptor stick = ItemDescriptor.builder("minecraft:stick").build();
		assertFalse(ItemClassifier.roles(stick).contains(ItemRole.MELEE));
		assertTrue(ItemClassifier.roles(Fixtures.sword("diamond", 7)).containsAll(List.of(ItemRole.MELEE, ItemRole.SWORD)));
		assertTrue(ItemClassifier.roles(Fixtures.TOTEM).contains(ItemRole.TOTEM));
		assertTrue(ItemClassifier.roles(Fixtures.SHIELD).contains(ItemRole.SHIELD));
		assertTrue(ItemClassifier.roles(Fixtures.GAPPLE).containsAll(List.of(ItemRole.GOLDEN_APPLE, ItemRole.FOOD)));
		ItemDescriptor rotten = ItemDescriptor.builder("minecraft:rotten_flesh").food(4, 0.8)
				.effects(new ItemDescriptor.Effect("minecraft:hunger", 0, 600)).build();
		assertFalse("risky food is never auto-eaten", ItemClassifier.roles(rotten).contains(ItemRole.FOOD));
		ItemDescriptor healSplash = ItemDescriptor.builder("minecraft:splash_potion").throwablePotion()
				.effects(new ItemDescriptor.Effect("minecraft:instant_health", 1, 1)).build();
		ItemDescriptor harmSplash = ItemDescriptor.builder("minecraft:splash_potion").throwablePotion()
				.effects(new ItemDescriptor.Effect("minecraft:instant_damage", 1, 1)).build();
		assertTrue(ItemClassifier.roles(healSplash).contains(ItemRole.SPLASH_HEAL_POTION));
		assertTrue(ItemClassifier.roles(harmSplash).contains(ItemRole.HARMFUL_SPLASH_POTION));
		assertFalse(ItemClassifier.roles(harmSplash).contains(ItemRole.SPLASH_HEAL_POTION));
		assertEquals(8 + 0.0 + 0, ItemClassifier.healValue(ItemDescriptor.builder("minecraft:potion")
				.effects(new ItemDescriptor.Effect("minecraft:instant_health", 1, 1)).build()), 1e-9); // Healing II = 8
	}

	@Test
	public void meleeScoreRanksWeaponsAndPenalisesBreaking() {
		double diamond = ItemClassifier.meleeScore(Fixtures.sword("diamond", 7), 0.92, false);
		double netherite = ItemClassifier.meleeScore(Fixtures.sword("netherite", 8), 0.92, false);
		assertTrue(netherite > diamond);
		ItemDescriptor sharp = ItemDescriptor.builder("minecraft:diamond_sword").count(1, 1).durability(0, 1561)
				.tags("minecraft:swords").weapon(7, 1.6).enchants(Map.of("minecraft:sharpness", 5)).build();
		assertTrue(ItemClassifier.meleeScore(sharp, 0.92, false) > netherite);
		ItemDescriptor broken = ItemDescriptor.builder("minecraft:netherite_sword").count(1, 1).durability(2030, 2031)
				.tags("minecraft:swords").weapon(8, 1.6).build();
		assertTrue(ItemClassifier.meleeScore(broken, 0.92, false) < diamond);
		// Axes are preferred against a blocking opponent.
		double axeVsBlock = ItemClassifier.meleeScore(Fixtures.axe("diamond", 9), 0.92, true);
		double axeNormal = ItemClassifier.meleeScore(Fixtures.axe("diamond", 9), 0.92, false);
		assertTrue(axeVsBlock > axeNormal);
	}

	@Test
	public void plannerMovesTotemToOffhand() {
		SelfView s = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("diamond", 7)).slot(20, Fixtures.TOTEM).build();
		Optional<InventoryOp> op = InventoryPlanner.next(s, needs(ItemRole.TOTEM, ItemRole.MELEE), true);
		assertEquals(new InventoryOp.Swap(20, 40), op.orElseThrow());
		assertEquals(Optional.empty(), InventoryPlanner.next(s, needs(ItemRole.TOTEM, ItemRole.MELEE), false));
	}

	@Test
	public void plannerSelectsOrFetchesWeapon() {
		SelfView inHotbar = new Fixtures.SelfBuilder().slot(3, Fixtures.sword("diamond", 7)).build();
		assertEquals(new InventoryOp.Select(3), InventoryPlanner.next(inHotbar, needs(null, ItemRole.MELEE), true).orElseThrow());
		Fixtures.SelfBuilder b = new Fixtures.SelfBuilder().slot(15, Fixtures.sword("netherite", 8));
		b.slot(0, Fixtures.STEAK);
		SelfView inMain = b.build();
		InventoryOp op = InventoryPlanner.next(inMain, needs(null, ItemRole.MELEE), true).orElseThrow();
		assertTrue(op instanceof InventoryOp.Swap);
		InventoryOp.Swap sw = (InventoryOp.Swap) op;
		assertEquals(15, sw.from());
		assertTrue("must not overwrite food when empty slots exist", sw.hotbarOr40() != 0);
	}

	@Test
	public void plannerEquipsBetterArmor() {
		ItemDescriptor iron = ItemDescriptor.builder("minecraft:iron_chestplate").count(1, 1).durability(0, 240)
				.armor("chest", 6, 0).build();
		ItemDescriptor dia = ItemDescriptor.builder("minecraft:diamond_chestplate").count(1, 1).durability(0, 528)
				.armor("chest", 8, 2).build();
		SelfView empty = new Fixtures.SelfBuilder().slot(10, dia).build();
		assertEquals(new InventoryOp.QuickMove(10), InventoryPlanner.next(empty, needs(null, null), true).orElseThrow());
		SelfView worn = new Fixtures.SelfBuilder().slot(38, iron).slot(10, dia).build();
		assertEquals(new InventoryOp.Exchange(10, 38), InventoryPlanner.next(worn, needs(null, null), true).orElseThrow());
		SelfView better = new Fixtures.SelfBuilder().slot(38, dia).slot(10, iron).build();
		assertEquals(Optional.empty(), InventoryPlanner.next(better, needs(null, null), true));
	}

	@Test
	public void menuSlotMappingMatchesInventoryMenu() {
		assertEquals(36, InventoryOp.menuSlot(0));
		assertEquals(44, InventoryOp.menuSlot(8));
		assertEquals(9, InventoryOp.menuSlot(9));
		assertEquals(35, InventoryOp.menuSlot(35));
		assertEquals(8, InventoryOp.menuSlot(36)); // feet
		assertEquals(5, InventoryOp.menuSlot(39)); // head
		assertEquals(45, InventoryOp.menuSlot(40)); // offhand
		assertEquals(40, InventoryOp.swapButton(40));
	}

	@Test
	public void executorConfirmsAndBacksOffOnDesync() {
		InventoryExecutor ex = new InventoryExecutor(new SeededRandom(3));
		SelfView before = new Fixtures.SelfBuilder().slot(20, Fixtures.TOTEM).build();
		SelfView after = new Fixtures.SelfBuilder().slot(40, Fixtures.TOTEM).build();
		InventoryOp op = new InventoryOp.Swap(20, 40);
		int[] sent = {0};
		String e = ex.tick(1, before, op, o -> ++sent[0] > 0, 2, 4);
		assertTrue(e.contains("sent"));
		assertTrue(ex.busy());
		assertEquals(null, ex.tick(2, before, op, o -> true, 2, 4)); // not yet applied
		assertTrue(ex.tick(3, after, null, o -> true, 2, 4).contains("confirmed"));
		assertEquals(InventoryExecutor.Status.IDLE, ex.status());

		// Server never applies the click: after three timeouts the executor backs off.
		InventoryExecutor ex2 = new InventoryExecutor(new SeededRandom(3));
		long t = 0;
		for (int i = 0; i < 200 && ex2.status() != InventoryExecutor.Status.BACKOFF; i++) {
			ex2.tick(t++, before, op, o -> true, 1, 1);
		}
		assertEquals(InventoryExecutor.Status.BACKOFF, ex2.status());
		assertEquals(3, ex2.failures());
	}

	@Test
	public void kitDetection() {
		Fixtures.SelfBuilder crystal = new Fixtures.SelfBuilder().slot(0, Fixtures.sword("netherite", 8));
		crystal.slot(1, ItemDescriptor.builder("minecraft:end_crystal").count(64, 64).build());
		crystal.slot(2, ItemDescriptor.builder("minecraft:obsidian").count(64, 64).block().build());
		assertEquals(KitMode.CRYSTAL, KitDetector.detect(crystal.build(), true));
		assertEquals("explosives disabled → melee", KitMode.SWORD, KitDetector.detect(crystal.build(), false));
		SelfView axeShield = new Fixtures.SelfBuilder().slot(0, Fixtures.axe("diamond", 9)).slot(40, Fixtures.SHIELD).build();
		assertEquals(KitMode.AXE_SHIELD, KitDetector.detect(axeShield, true));
		assertEquals(KitMode.SURVIVAL, KitDetector.detect(new Fixtures.SelfBuilder().build(), true));
	}
}
