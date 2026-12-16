package io.github.waldas1981.mineprism.core.inventory;

import java.util.Locale;
import java.util.Map;

/** Parses the configurable hotbar layout ("sword,axe,water,...", one entry per hotbar slot, '-' = free). */
public final class HotbarLayout {
	private static final Map<String, ItemRole> NAMES = Map.ofEntries(Map.entry("sword", ItemRole.SWORD),
			Map.entry("axe", ItemRole.AXE), Map.entry("mace", ItemRole.MACE), Map.entry("spear", ItemRole.SPEAR),
			Map.entry("melee", ItemRole.MELEE), Map.entry("bow", ItemRole.BOW), Map.entry("crossbow", ItemRole.CROSSBOW),
			Map.entry("arrow", ItemRole.ARROW), Map.entry("water", ItemRole.WATER_BUCKET),
			Map.entry("lava", ItemRole.LAVA_BUCKET), Map.entry("bucket", ItemRole.EMPTY_BUCKET),
			Map.entry("web", ItemRole.COBWEB), Map.entry("cobweb", ItemRole.COBWEB),
			Map.entry("heal", ItemRole.SPLASH_HEAL_POTION), Map.entry("splash", ItemRole.SPLASH_HEAL_POTION),
			Map.entry("potion", ItemRole.HEAL_POTION), Map.entry("buff", ItemRole.BUFF_POTION),
			Map.entry("gapple", ItemRole.GOLDEN_APPLE), Map.entry("egapple", ItemRole.ENCHANTED_GOLDEN_APPLE),
			Map.entry("pearl", ItemRole.ENDER_PEARL), Map.entry("food", ItemRole.FOOD),
			Map.entry("wind", ItemRole.WIND_CHARGE), Map.entry("crystal", ItemRole.END_CRYSTAL),
			Map.entry("obsidian", ItemRole.OBSIDIAN), Map.entry("anchor", ItemRole.RESPAWN_ANCHOR),
			Map.entry("glowstone", ItemRole.GLOWSTONE), Map.entry("blocks", ItemRole.BUILDING_BLOCK),
			Map.entry("totem", ItemRole.TOTEM), Map.entry("shield", ItemRole.SHIELD), Map.entry("trident", ItemRole.TRIDENT),
			Map.entry("shears", ItemRole.SHEARS),
			Map.entry("boat", ItemRole.BOAT), Map.entry("ladder", ItemRole.LADDER), Map.entry("slime", ItemRole.LANDING_BLOCK),
			Map.entry("landing", ItemRole.LANDING_BLOCK), Map.entry("rod", ItemRole.FISHING_ROD),
			Map.entry("snowball", ItemRole.SNOWBALL), Map.entry("firework", ItemRole.FIREWORK_ROCKET),
			Map.entry("bed", ItemRole.BED));

	private HotbarLayout() {
	}

	/** Always returns 9 entries; unknown names and '-' become null (free slot). Duplicate roles keep the first. */
	public static ItemRole[] parse(String spec) {
		ItemRole[] out = new ItemRole[9];
		if (spec == null) return out;
		String[] parts = spec.split(",", -1);
		for (int i = 0; i < Math.min(9, parts.length); i++) {
			ItemRole r = NAMES.get(parts[i].strip().toLowerCase(Locale.ROOT));
			if (r == null) continue;
			boolean dup = false;
			for (int k = 0; k < i; k++) dup |= out[k] == r;
			if (!dup) out[i] = r;
		}
		return out;
	}

	/** Names that are understood, for the UI/docs. */
	public static java.util.Set<String> names() {
		return NAMES.keySet();
	}
}
