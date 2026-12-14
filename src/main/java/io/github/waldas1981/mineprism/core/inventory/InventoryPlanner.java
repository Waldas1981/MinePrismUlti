package io.github.waldas1981.mineprism.core.inventory;

import io.github.waldas1981.mineprism.core.model.ItemDescriptor;
import io.github.waldas1981.mineprism.core.model.SelfView;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Chooses the next single inventory operation that moves the inventory toward the desired loadout. Works on a
 * fresh snapshot each time, so a lost or rejected click simply leads to re-planning instead of compounding errors.
 */
public final class InventoryPlanner {
	/** What the tactical layer currently wants. */
	public record Needs(ItemRole offhand, List<ItemRole> hotbarPriority, boolean equipArmor, ItemRole holdNow,
			boolean opponentBlocking, double minCharge) {
	}

	private InventoryPlanner() {
	}

	/** Finds the best slot (any inventory index 0–35, 40) filling {@code role}; -1 if none. */
	public static int find(SelfView s, ItemRole role, boolean opponentBlocking, double minCharge) {
		int best = -1;
		double bestScore = Double.NEGATIVE_INFINITY;
		for (int i = 0; i <= 40; i++) {
			if (i >= 36 && i <= 39) continue;
			ItemDescriptor d = s.slot(i);
			Set<ItemRole> r = ItemClassifier.roles(d);
			if (!r.contains(role)) continue;
			double score = switch (role) {
				case MELEE, SWORD, AXE, MACE, SPEAR -> ItemClassifier.meleeScore(d, minCharge, opponentBlocking);
				case FOOD, GOLDEN_APPLE, ENCHANTED_GOLDEN_APPLE, HEAL_POTION, SPLASH_HEAL_POTION -> ItemClassifier.healValue(d);
				case SHIELD, TOTEM, BOW, CROSSBOW, TRIDENT -> d.durabilityFraction() * 10 + d.count();
				default -> d.count();
			};
			// Prefer hotbar items slightly to avoid needless moves.
			if (i <= 8) score += 0.01;
			if (score > bestScore) {
				bestScore = score;
				best = i;
			}
		}
		return best;
	}

	public static Optional<InventoryOp> next(SelfView s, Needs n, boolean allowMoves) {
		// 1. Hold the immediately needed item (selection only, always allowed).
		if (n.holdNow() != null) {
			int slot = find(s, n.holdNow(), n.opponentBlocking(), n.minCharge());
			if (slot >= 0 && slot <= 8 && slot != s.selectedSlot()) return Optional.of(new InventoryOp.Select(slot));
			if (slot > 8 && slot != 40 && allowMoves) {
				return Optional.of(new InventoryOp.Swap(slot, chooseHotbarTarget(s, n)));
			}
		}
		if (!allowMoves) return Optional.empty();

		// 2. Offhand.
		if (n.offhand() != null && !ItemClassifier.roles(s.offHand()).contains(n.offhand())) {
			int slot = find(s, n.offhand(), false, n.minCharge());
			if (slot >= 0 && slot != 40) return Optional.of(new InventoryOp.Swap(slot, 40));
		}

		// 3. Armour upgrades.
		if (n.equipArmor()) {
			String[] slots = {"feet", "legs", "chest", "head"};
			for (int k = 0; k < 4; k++) {
				int armorIdx = 36 + k;
				ItemDescriptor worn = s.slot(armorIdx);
				if (worn.enchant("minecraft:binding_curse") > 0) continue;
				double wornScore = ItemClassifier.armorScore(worn);
				int best = -1;
				double bestScore = wornScore + 0.5;
				for (int i = 0; i <= 35; i++) {
					ItemDescriptor d = s.slot(i);
					if (d.isEmpty() || !slots[k].equals(d.equipSlot()) || d.armor() <= 0) continue;
					double sc = ItemClassifier.armorScore(d);
					if (sc > bestScore) {
						bestScore = sc;
						best = i;
					}
				}
				if (best >= 0) {
					return Optional.of(worn.isEmpty() ? new InventoryOp.QuickMove(best) : new InventoryOp.Exchange(best, armorIdx));
				}
			}
		}

		// 4. Hotbar availability of priority roles.
		for (ItemRole role : n.hotbarPriority()) {
			if (hasInHotbar(s, role)) continue;
			int slot = find(s, role, n.opponentBlocking(), n.minCharge());
			if (slot > 8 && slot != 40) {
				int target = chooseHotbarTarget(s, n);
				if (target >= 0) return Optional.of(new InventoryOp.Swap(slot, target));
			}
		}
		return Optional.empty();
	}

	static boolean hasInHotbar(SelfView s, ItemRole role) {
		for (int i = 0; i <= 8; i++) if (ItemClassifier.roles(s.slot(i)).contains(role)) return true;
		return false;
	}

	/**
	 * Picks the hotbar slot whose current content is least valuable for the current needs: empty slots first,
	 * then items filling no priority role, never the slot holding the only item of a higher-priority role.
	 */
	static int chooseHotbarTarget(SelfView s, Needs n) {
		List<ItemRole> prio = new ArrayList<>(n.hotbarPriority());
		if (n.holdNow() != null && !prio.contains(n.holdNow())) prio.add(0, n.holdNow());
		int best = -1;
		double bestValue = Double.POSITIVE_INFINITY;
		for (int i = 0; i <= 8; i++) {
			ItemDescriptor d = s.slot(i);
			double value;
			if (d.isEmpty()) value = -1;
			else {
				Set<ItemRole> r = ItemClassifier.roles(d);
				value = 0;
				for (int p = 0; p < prio.size(); p++) {
					if (r.contains(prio.get(p))) value = Math.max(value, 100 - p);
				}
			}
			if (value < bestValue) {
				bestValue = value;
				best = i;
			}
		}
		return best < 0 ? 8 : best;
	}

	/**
	 * Predicts the inventory after an op (used to verify that the server applied it). Returns item ids per index.
	 */
	public static String[] expectedIds(SelfView s, InventoryOp op) {
		String[] ids = new String[41];
		for (int i = 0; i <= 40; i++) ids[i] = s.slot(i).isEmpty() ? "minecraft:air" : s.slot(i).id();
		switch (op) {
			case InventoryOp.Select sel -> {
			}
			case InventoryOp.Swap sw -> swap(ids, sw.from(), sw.hotbarOr40());
			case InventoryOp.Exchange ex -> swap(ids, ex.a(), ex.b());
			case InventoryOp.QuickMove qm -> {
				ItemDescriptor d = s.slot(qm.from());
				int target = switch (d.equipSlot() == null ? "" : d.equipSlot()) {
					case "feet" -> 36;
					case "legs" -> 37;
					case "chest" -> 38;
					case "head" -> 39;
					default -> -1;
				};
				if (target >= 0 && "minecraft:air".equals(ids[target])) swap(ids, qm.from(), target);
			}
		}
		return ids;
	}

	private static void swap(String[] ids, int a, int b) {
		String t = ids[a];
		ids[a] = ids[b];
		ids[b] = t;
	}
}
