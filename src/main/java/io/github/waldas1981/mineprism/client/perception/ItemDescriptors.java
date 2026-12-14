package io.github.waldas1981.mineprism.client.perception;

import io.github.waldas1981.mineprism.core.model.ItemDescriptor;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.component.Consumable;
import net.minecraft.world.item.component.UseCooldown;
import net.minecraft.world.item.component.Weapon;
import net.minecraft.world.item.consume_effects.ApplyStatusEffectsConsumeEffect;
import net.minecraft.world.item.consume_effects.ConsumeEffect;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.item.equipment.Equippable;

/**
 * Converts {@link ItemStack}s into the Minecraft-independent {@link ItemDescriptor}. Classification is based on
 * the registry id, tags and data components (attribute modifiers, food, consumable effects, potion contents,
 * enchantments, equippable slot, blocks-attacks, death protection) – never on the display name, so renamed
 * items are classified by what they actually are.
 */
public final class ItemDescriptors {
	private ItemDescriptors() {
	}

	private static final Map<TagKey<Item>, String> TAGS = new IdentityHashMap<>();
	static {
		TAGS.put(ItemTags.SWORDS, "minecraft:swords");
		TAGS.put(ItemTags.AXES, "minecraft:axes");
		TAGS.put(ItemTags.SPEARS, "minecraft:spears");
		TAGS.put(ItemTags.ARROWS, "minecraft:arrows");
		TAGS.put(ItemTags.BEDS, "minecraft:beds");
		TAGS.put(ItemTags.PICKAXES, "minecraft:pickaxes");
		TAGS.put(ItemTags.SHOVELS, "minecraft:shovels");
		TAGS.put(ItemTags.HOES, "minecraft:hoes");
		TAGS.put(ItemTags.WOOL, "minecraft:wool");
	}

	/** Player base values (vanilla {@code Player.createAttributes}): attack damage 1, attack speed 4. */
	private static final double BASE_ATTACK_DAMAGE = 1.0, BASE_ATTACK_SPEED = 4.0;

	public static ItemDescriptor describe(ItemStack stack) {
		if (stack == null || stack.isEmpty()) return ItemDescriptor.EMPTY;
		Item item = stack.getItem();
		String id = BuiltInRegistries.ITEM.getKey(item).toString();
		ItemDescriptor.Builder b = ItemDescriptor.builder(id).count(stack.getCount(), stack.getMaxStackSize());
		if (stack.isDamageableItem()) b.durability(stack.getDamageValue(), stack.getMaxDamage());

		Set<String> tags = new HashSet<>();
		Holder<Item> holder = stack.typeHolder();
		for (Map.Entry<TagKey<Item>, String> e : TAGS.entrySet()) {
			if (holder.is(e.getKey())) tags.add(e.getValue());
		}
		b.tags(tags);

		// Main-hand attribute modifiers: attack damage and speed (only ADD_VALUE, which is what weapons use).
		double[] dmg = {0}, spd = {0};
		boolean[] hasDmg = {false};
		stack.forEachModifier(EquipmentSlot.MAINHAND, (attr, mod) -> {
			if (mod.operation() != AttributeModifier.Operation.ADD_VALUE) return;
			if (attr.is(Attributes.ATTACK_DAMAGE)) {
				dmg[0] += mod.amount();
				hasDmg[0] = true;
			} else if (attr.is(Attributes.ATTACK_SPEED)) {
				spd[0] += mod.amount();
			}
		});
		if (hasDmg[0]) b.weapon(BASE_ATTACK_DAMAGE + dmg[0], BASE_ATTACK_SPEED + spd[0]);

		Equippable eq = stack.get(DataComponents.EQUIPPABLE);
		if (eq != null) {
			EquipmentSlot slot = eq.slot();
			String slotName = slotName(slot);
			double[] arm = {0, 0};
			stack.forEachModifier(slot, (attr, mod) -> {
				if (mod.operation() != AttributeModifier.Operation.ADD_VALUE) return;
				if (attr.is(Attributes.ARMOR)) arm[0] += mod.amount();
				else if (attr.is(Attributes.ARMOR_TOUGHNESS)) arm[1] += mod.amount();
			});
			if (arm[0] > 0 || arm[1] > 0) b.armor(slotName, arm[0], arm[1]);
			else b.equip(slotName);
		}
		if (stack.has(DataComponents.BLOCKS_ATTACKS)) b.shield();
		Weapon weapon = stack.get(DataComponents.WEAPON);
		if (weapon != null && weapon.disableBlockingForSeconds() > 0) b.disablesBlocking(weapon.disableBlockingForSeconds());
		if (stack.has(DataComponents.DEATH_PROTECTION)) b.totem();
		if (stack.has(DataComponents.GLIDER)) b.glider();
		UseCooldown cd = stack.get(DataComponents.USE_COOLDOWN);
		if (cd != null) b.useCooldown(cd.ticks());

		List<ItemDescriptor.Effect> effects = new ArrayList<>();
		FoodProperties food = stack.get(DataComponents.FOOD);
		if (food != null) b.food(food.nutrition(), food.saturation());
		Consumable consumable = stack.get(DataComponents.CONSUMABLE);
		if (consumable != null) {
			b.consumable();
			for (ConsumeEffect ce : consumable.onConsumeEffects()) {
				if (ce instanceof ApplyStatusEffectsConsumeEffect apply) {
					for (MobEffectInstance mei : apply.effects()) effects.add(effect(mei));
				}
			}
		}
		PotionContents potion = stack.get(DataComponents.POTION_CONTENTS);
		if (potion != null) {
			for (MobEffectInstance mei : potion.getAllEffects()) effects.add(effect(mei));
		}
		if (id.equals("minecraft:splash_potion") || id.equals("minecraft:lingering_potion")) b.throwablePotion();
		b.effects(effects);

		ItemEnchantments ench = stack.getEnchantments();
		if (!ench.isEmpty()) {
			Map<String, Integer> m = new HashMap<>();
			for (Holder<net.minecraft.world.item.enchantment.Enchantment> h : ench.keySet()) {
				m.put(h.getRegisteredName(), ench.getLevel(h));
			}
			b.enchants(m);
		}
		if (item instanceof BlockItem) b.block();
		return b.build();
	}

	private static ItemDescriptor.Effect effect(MobEffectInstance mei) {
		return new ItemDescriptor.Effect(mei.getEffect().getRegisteredName(), mei.getAmplifier(), mei.getDuration());
	}

	static String slotName(EquipmentSlot slot) {
		if (slot == EquipmentSlot.HEAD) return "head";
		if (slot == EquipmentSlot.CHEST) return "chest";
		if (slot == EquipmentSlot.LEGS) return "legs";
		if (slot == EquipmentSlot.FEET) return "feet";
		if (slot == EquipmentSlot.OFFHAND) return "offhand";
		if (slot == EquipmentSlot.MAINHAND) return "mainhand";
		return "other";
	}
}
