package io.github.waldas1981.mineprism.core.inventory;

import io.github.waldas1981.mineprism.core.config.AgentConfig.KitMode;
import io.github.waldas1981.mineprism.core.model.SelfView;
import java.util.EnumMap;
import java.util.Map;

/** Infers the fighting style from the inventory contents when the kit mode is AUTO. */
public final class KitDetector {
	private KitDetector() {
	}

	public static Map<ItemRole, Integer> counts(SelfView s) {
		Map<ItemRole, Integer> m = new EnumMap<>(ItemRole.class);
		for (int i = 0; i <= 40; i++) {
			var d = s.slot(i);
			if (d.isEmpty()) continue;
			for (ItemRole r : ItemClassifier.roles(d)) m.merge(r, d.count(), Integer::sum);
		}
		return m;
	}

	public static KitMode detect(SelfView s, boolean explosivesAllowed) {
		Map<ItemRole, Integer> c = counts(s);
		int crystals = c.getOrDefault(ItemRole.END_CRYSTAL, 0);
		int obsidian = c.getOrDefault(ItemRole.OBSIDIAN, 0);
		int anchors = c.getOrDefault(ItemRole.RESPAWN_ANCHOR, 0);
		int glow = c.getOrDefault(ItemRole.GLOWSTONE, 0);
		boolean mace = c.containsKey(ItemRole.MACE);
		boolean shield = c.containsKey(ItemRole.SHIELD);
		boolean axe = c.containsKey(ItemRole.AXE);
		boolean sword = c.containsKey(ItemRole.SWORD);
		boolean ranged = c.containsKey(ItemRole.BOW) || c.containsKey(ItemRole.CROSSBOW) || c.containsKey(ItemRole.TRIDENT);
		int arrows = c.getOrDefault(ItemRole.ARROW, 0);
		int splash = c.getOrDefault(ItemRole.SPLASH_HEAL_POTION, 0);

		if (explosivesAllowed && crystals >= 4 && obsidian >= 4) return KitMode.CRYSTAL;
		if (explosivesAllowed && anchors >= 2 && glow >= 2) return KitMode.ANCHOR;
		if (mace && c.containsKey(ItemRole.WIND_CHARGE)) return KitMode.MACE;
		if (splash >= 4) return KitMode.POTION;
		if (axe && shield) return KitMode.AXE_SHIELD;
		if (mace) return KitMode.MACE;
		if (sword || axe) {
			if (ranged && arrows > 0) return KitMode.MIXED;
			return KitMode.SWORD;
		}
		if (ranged && arrows > 0) return KitMode.RANGED;
		return KitMode.SURVIVAL;
	}
}
