package io.github.waldas1981.mineprism.core.inventory;

import io.github.waldas1981.mineprism.core.combat.MeleeRules;
import io.github.waldas1981.mineprism.core.model.ItemDescriptor;
import java.util.EnumSet;
import java.util.Set;

/**
 * Classifies item stacks by identity, data components, tags, enchantments and durability. Display names are
 * never used, so renamed items are classified correctly and named decoys are not trusted.
 */
public final class ItemClassifier {
	private static final Set<String> HEAL_EFFECTS = Set.of("minecraft:instant_health", "minecraft:regeneration",
			"minecraft:absorption");
	private static final Set<String> BUFF_EFFECTS = Set.of("minecraft:strength", "minecraft:speed",
			"minecraft:fire_resistance", "minecraft:resistance", "minecraft:invisibility", "minecraft:jump_boost",
			"minecraft:slow_falling", "minecraft:turtle_master");
	private static final Set<String> HARM_EFFECTS = Set.of("minecraft:instant_damage", "minecraft:poison",
			"minecraft:slowness", "minecraft:weakness", "minecraft:wither");

	private ItemClassifier() {
	}

	private static final Set<ItemRole> NONE = java.util.Collections.unmodifiableSet(EnumSet.noneOf(ItemRole.class));
	private static final int MEMO = 128;
	/** Identity memo of recent results: the agent asks for the same stacks many times per tick. */
	private static final ThreadLocal<Object[]> memo = ThreadLocal.withInitial(() -> new Object[MEMO * 2]);
	private static final ThreadLocal<int[]> memoNext = ThreadLocal.withInitial(() -> new int[1]);

	/** Roles of a stack (unmodifiable). Results are memoised by identity of the immutable descriptor. */
	@SuppressWarnings("unchecked")
	public static Set<ItemRole> roles(ItemDescriptor d) {
		if (d == null || d.isEmpty()) return NONE;
		Object[] m = memo.get();
		for (int i = 0; i < m.length; i += 2) if (m[i] == d) return (Set<ItemRole>) m[i + 1];
		Set<ItemRole> r = java.util.Collections.unmodifiableSet(computeRoles(d));
		int[] n = memoNext.get();
		m[n[0] * 2] = d;
		m[n[0] * 2 + 1] = r;
		n[0] = (n[0] + 1) % MEMO;
		return r;
	}

	private static EnumSet<ItemRole> computeRoles(ItemDescriptor d) {
		EnumSet<ItemRole> r = EnumSet.noneOf(ItemRole.class);
		String id = d.id();
		if (d.hasTag("minecraft:swords")) r.add(ItemRole.SWORD);
		if (d.hasTag("minecraft:axes")) r.add(ItemRole.AXE);
		if (id.equals("minecraft:mace")) r.add(ItemRole.MACE);
		if (d.hasTag("minecraft:spears") || id.endsWith("_spear")) r.add(ItemRole.SPEAR);
		if (!Double.isNaN(d.attackDamage()) && d.attackDamage() > 1.0 && !d.isBroken()) r.add(ItemRole.MELEE);
		if (d.blocksAttacks()) r.add(ItemRole.SHIELD);
		if (id.equals("minecraft:shears")) r.add(ItemRole.SHEARS);
		if (d.deathProtection()) r.add(ItemRole.TOTEM);
		if (id.equals("minecraft:enchanted_golden_apple")) r.add(ItemRole.ENCHANTED_GOLDEN_APPLE);
		else if (id.equals("minecraft:golden_apple")) r.add(ItemRole.GOLDEN_APPLE);
		if (d.food() > 0 && !isRiskyFood(d)) r.add(ItemRole.FOOD);

		boolean heal = false, buff = false, harm = false;
		for (ItemDescriptor.Effect e : d.effects()) {
			heal |= HEAL_EFFECTS.contains(e.id());
			buff |= BUFF_EFFECTS.contains(e.id());
			harm |= HARM_EFFECTS.contains(e.id());
		}
		boolean potionItem = id.endsWith("potion");
		if (potionItem && !d.effects().isEmpty()) {
			if (d.throwablePotion()) {
				if (heal && !harm) r.add(ItemRole.SPLASH_HEAL_POTION);
				if (buff && !harm) r.add(ItemRole.SPLASH_BUFF_POTION);
				if (harm && !heal && !buff) r.add(ItemRole.HARMFUL_SPLASH_POTION);
			} else if (!harm) {
				if (heal) r.add(ItemRole.HEAL_POTION);
				if (buff) r.add(ItemRole.BUFF_POTION);
			}
		}
		switch (id) {
			case "minecraft:bow" -> r.add(ItemRole.BOW);
			case "minecraft:crossbow" -> r.add(ItemRole.CROSSBOW);
			case "minecraft:trident" -> r.add(ItemRole.TRIDENT);
			case "minecraft:ender_pearl" -> r.add(ItemRole.ENDER_PEARL);
			case "minecraft:wind_charge" -> r.add(ItemRole.WIND_CHARGE);
			case "minecraft:end_crystal" -> r.add(ItemRole.END_CRYSTAL);
			case "minecraft:obsidian", "minecraft:crying_obsidian" -> {
				if (id.equals("minecraft:obsidian")) r.add(ItemRole.OBSIDIAN);
			}
			case "minecraft:respawn_anchor" -> r.add(ItemRole.RESPAWN_ANCHOR);
			case "minecraft:glowstone" -> r.add(ItemRole.GLOWSTONE);
			case "minecraft:water_bucket" -> r.add(ItemRole.WATER_BUCKET);
			case "minecraft:lava_bucket" -> r.add(ItemRole.LAVA_BUCKET);
			case "minecraft:bucket" -> r.add(ItemRole.EMPTY_BUCKET);
			case "minecraft:cobweb" -> r.add(ItemRole.COBWEB);
			case "minecraft:elytra" -> r.add(ItemRole.ELYTRA);
			case "minecraft:tnt" -> r.add(ItemRole.TNT);
			case "minecraft:flint_and_steel" -> r.add(ItemRole.FLINT_AND_STEEL);
			case "minecraft:ladder" -> r.add(ItemRole.LADDER);
			case "minecraft:slime_block", "minecraft:hay_block", "minecraft:honey_block", "minecraft:powder_snow_bucket" ->
				r.add(ItemRole.LANDING_BLOCK);
			case "minecraft:firework_rocket" -> r.add(ItemRole.FIREWORK_ROCKET);
			case "minecraft:fishing_rod" -> r.add(ItemRole.FISHING_ROD);
			case "minecraft:snowball", "minecraft:egg", "minecraft:blue_egg", "minecraft:brown_egg" -> r.add(ItemRole.SNOWBALL);
			case "minecraft:tnt_minecart" -> r.add(ItemRole.TNT_MINECART);
			case "minecraft:rail", "minecraft:powered_rail", "minecraft:detector_rail", "minecraft:activator_rail" ->
				r.add(ItemRole.RAIL);
			default -> {
			}
		}
		if (d.hasTag("minecraft:arrows") || id.endsWith("arrow")) r.add(ItemRole.ARROW);
		if (d.hasTag("minecraft:beds")) r.add(ItemRole.BED);
		if (id.endsWith("_boat") || id.endsWith("_raft")) r.add(ItemRole.BOAT);
		if (d.glider() && !r.contains(ItemRole.ELYTRA)) r.add(ItemRole.ELYTRA);
		if (d.equipSlot() != null && d.armor() > 0) {
			switch (d.equipSlot()) {
				case "head" -> r.add(ItemRole.ARMOR_HEAD);
				case "chest" -> r.add(ItemRole.ARMOR_CHEST);
				case "legs" -> r.add(ItemRole.ARMOR_LEGS);
				case "feet" -> r.add(ItemRole.ARMOR_FEET);
				default -> {
				}
			}
		}
		if (d.placeableBlock() && isGoodBuildingBlock(d, r)) r.add(ItemRole.BUILDING_BLOCK);
		return r;
	}

	/** Foods with harmful side effects are never chosen automatically (rotten flesh, spider eye, pufferfish...). */
	static boolean isRiskyFood(ItemDescriptor d) {
		for (ItemDescriptor.Effect e : d.effects()) {
			if (HARM_EFFECTS.contains(e.id()) || e.id().equals("minecraft:hunger") || e.id().equals("minecraft:nausea"))
				return true;
		}
		return d.is("minecraft:chorus_fruit"); // random teleport: not a safe automatic choice
	}

	private static boolean isGoodBuildingBlock(ItemDescriptor d, Set<ItemRole> r) {
		if (r.contains(ItemRole.RESPAWN_ANCHOR) || r.contains(ItemRole.TNT) || r.contains(ItemRole.COBWEB)
				|| r.contains(ItemRole.BED) || r.contains(ItemRole.GLOWSTONE) || r.contains(ItemRole.LADDER)
				|| r.contains(ItemRole.RAIL) || r.contains(ItemRole.LANDING_BLOCK))
			return false;
		String id = d.id();
		return !id.contains("sand") && !id.contains("gravel") && !id.contains("concrete_powder") && !id.contains("shulker_box")
				&& !id.contains("anvil");
	}

	/**
	 * Melee score ≈ sustained damage per second at the configured charge, plus Sharpness, minus a penalty for
	 * nearly broken items. Axes get a small bonus when the opponent blocks (shield disable).
	 */
	public static double meleeScore(ItemDescriptor d, double minCharge, boolean opponentBlocking) {
		if (d == null || d.isEmpty() || Double.isNaN(d.attackDamage())) return 0;
		double speed = Double.isNaN(d.attackSpeed()) ? 4.0 : d.attackSpeed();
		double sharp = MeleeRules.sharpnessBonus(d.enchant("minecraft:sharpness"));
		double dps = MeleeRules.sustainedDps(d.attackDamage(), speed, sharp, minCharge);
		if (d.disableBlockingSeconds() > 0 && opponentBlocking) dps *= 1.6;
		double dur = d.durabilityFraction();
		if (d.maxDamage() > 0 && d.maxDamage() - d.damage() <= 2) dps *= 0.2; // about to break
		else if (dur < 0.1) dps *= 0.8;
		return dps;
	}

	/** Armour quality used to pick the best piece per slot. */
	public static double armorScore(ItemDescriptor d) {
		if (d == null || d.isEmpty()) return 0;
		double prot = d.enchant("minecraft:protection") * 1.0 + d.enchant("minecraft:blast_protection") * 0.6
				+ d.enchant("minecraft:projectile_protection") * 0.4;
		double s = d.armor() * 2.0 + d.toughness() * 1.5 + prot;
		if (d.maxDamage() > 0 && d.maxDamage() - d.damage() <= 3) s *= 0.3;
		if (d.enchant("minecraft:binding_curse") > 0) s -= 0.5; // still wearable, but never swap it in voluntarily
		return s;
	}

	/** Healing value of a consumable, used to choose what to eat/drink. */
	public static double healValue(ItemDescriptor d) {
		if (d == null || d.isEmpty()) return 0;
		double v = d.food() + d.saturation();
		for (ItemDescriptor.Effect e : d.effects()) {
			double seconds = e.durationTicks() / 20.0;
			switch (e.id()) {
				case "minecraft:instant_health" -> v += 4.0 * (1 << Math.min(4, Math.max(0, e.amplifier())));
				case "minecraft:regeneration" -> v += seconds * (e.amplifier() + 1) * 0.8;
				case "minecraft:absorption" -> v += 4.0 * (e.amplifier() + 1);
				default -> {
				}
			}
		}
		return v;
	}
}
