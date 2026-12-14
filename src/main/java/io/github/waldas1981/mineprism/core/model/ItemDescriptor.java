package io.github.waldas1981.mineprism.core.model;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Game-independent description of one item stack, built by the Minecraft layer from the stack's item id,
 * data components, attribute modifiers, enchantments and tags. Classification never relies on display names.
 *
 * @param id                 registry id, e.g. {@code minecraft:diamond_sword}; empty stacks use {@code minecraft:air}
 * @param tags               item tags the item is in, without '#', e.g. {@code minecraft:swords}
 * @param attackDamage       main-hand attack damage the item gives (attribute value incl. base 1), NaN if not a weapon
 * @param attackSpeed        main-hand attack speed (attribute value incl. base 4), NaN if unknown
 * @param equipSlot          {@code head/chest/legs/feet/offhand/body} from the equippable component, or null
 * @param armor              armour points granted when worn in {@code equipSlot}
 * @param food               nutrition (0 if not food)
 * @param effects            potion/food effects (effect id → amplifier); duration in {@code effectTicks}
 * @param enchantments       enchantment id → level
 */
public record ItemDescriptor(String id, int count, int maxCount, int damage, int maxDamage, Set<String> tags,
		double attackDamage, double attackSpeed, String equipSlot, double armor, double toughness, boolean blocksAttacks,
		double disableBlockingSeconds, boolean deathProtection, int food, double saturation, boolean consumable,
		boolean throwablePotion, List<Effect> effects, Map<String, Integer> enchantments, boolean glider,
		boolean placeableBlock, int useCooldownTicks) {

	public record Effect(String id, int amplifier, int durationTicks) {
	}

	public static final ItemDescriptor EMPTY = new ItemDescriptor("minecraft:air", 0, 0, 0, 0, Set.of(), Double.NaN,
			Double.NaN, null, 0, 0, false, 0, false, 0, 0, false, false, List.of(), Map.of(), false, false, 0);

	public boolean isEmpty() {
		return count <= 0 || "minecraft:air".equals(id);
	}

	public boolean is(String itemId) {
		return id.equals(itemId);
	}

	public boolean hasTag(String tag) {
		return tags.contains(tag);
	}

	public int enchant(String enchantId) {
		Integer l = enchantments.get(enchantId);
		return l == null ? 0 : l;
	}

	/** Remaining durability fraction in [0, 1]; 1 for undamageable items. */
	public double durabilityFraction() {
		if (maxDamage <= 0) return 1.0;
		return Math.max(0, (maxDamage - damage) / (double) maxDamage);
	}

	/** True when one more use would break the item. */
	public boolean isBroken() {
		return maxDamage > 0 && damage >= maxDamage;
	}

	public boolean hasEffect(String effectId) {
		for (Effect e : effects) if (e.id().equals(effectId)) return true;
		return false;
	}

	/** Simple builder for tests and the Minecraft adapter. */
	public static Builder builder(String id) {
		return new Builder(id);
	}

	public static final class Builder {
		private final String id;
		private int count = 1, maxCount = 64, damage, maxDamage, food, useCooldownTicks;
		private Set<String> tags = Set.of();
		private double attackDamage = Double.NaN, attackSpeed = Double.NaN, armor, toughness, disable, saturation;
		private String equipSlot;
		private boolean blocks, totem, consumable, throwable, glider, block;
		private List<Effect> effects = List.of();
		private Map<String, Integer> ench = Map.of();

		private Builder(String id) {
			this.id = id;
		}

		public Builder count(int c, int max) {
			count = c;
			maxCount = max;
			return this;
		}

		public Builder durability(int dmg, int max) {
			damage = dmg;
			maxDamage = max;
			return this;
		}

		public Builder tags(String... t) {
			tags = Set.of(t);
			return this;
		}

		public Builder tags(Set<String> t) {
			tags = Set.copyOf(t);
			return this;
		}

		public Builder weapon(double dmg, double speed) {
			attackDamage = dmg;
			attackSpeed = speed;
			return this;
		}

		public Builder armor(String slot, double armorPts, double tough) {
			equipSlot = slot;
			armor = armorPts;
			toughness = tough;
			return this;
		}

		public Builder equip(String slot) {
			equipSlot = slot;
			return this;
		}

		public Builder shield() {
			blocks = true;
			return this;
		}

		public Builder disablesBlocking(double seconds) {
			disable = seconds;
			return this;
		}

		public Builder totem() {
			totem = true;
			return this;
		}

		public Builder food(int nutrition, double sat) {
			food = nutrition;
			saturation = sat;
			consumable = true;
			return this;
		}

		public Builder consumable() {
			consumable = true;
			return this;
		}

		public Builder throwablePotion() {
			throwable = true;
			return this;
		}

		public Builder effects(Effect... e) {
			effects = List.of(e);
			return this;
		}

		public Builder effects(List<Effect> e) {
			effects = List.copyOf(e);
			return this;
		}

		public Builder enchants(Map<String, Integer> e) {
			ench = Map.copyOf(e);
			return this;
		}

		public Builder glider() {
			glider = true;
			return this;
		}

		public Builder block() {
			block = true;
			return this;
		}

		public Builder useCooldown(int ticks) {
			useCooldownTicks = ticks;
			return this;
		}

		public ItemDescriptor build() {
			return new ItemDescriptor(id, count, maxCount, damage, maxDamage, tags, attackDamage, attackSpeed, equipSlot,
					armor, toughness, blocks, disable, totem, food, saturation, consumable, throwable, effects, ench, glider,
					block, useCooldownTicks);
		}
	}
}
