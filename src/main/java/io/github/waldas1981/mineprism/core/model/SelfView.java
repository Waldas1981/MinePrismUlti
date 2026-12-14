package io.github.waldas1981.mineprism.core.model;

import io.github.waldas1981.mineprism.core.math.Box;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import java.util.List;
import java.util.Map;

/**
 * Snapshot of the controlled player for one tick.
 *
 * @param inventory      42 entries indexed like {@code Inventory}: 0–8 hotbar, 9–35 main, 36–39 feet/legs/chest/head,
 *                       40 offhand, 41 body (unused for players). Missing entries are {@link ItemDescriptor#EMPTY}.
 * @param attackTicker   ticks since the attack-strength ticker was reset
 * @param effects        active effect id → amplifier
 * @param itemCooldowns  item id → remaining cooldown fraction (0 = ready), e.g. ender pearl, shield after axe hit
 */
public record SelfView(Vec3d pos, Vec3d velocity, Box box, double eyeHeight, double yaw, double pitch,
		boolean onGround, double fallDistance, boolean sprinting, boolean sneaking, boolean inWater, boolean inLava,
		boolean inWeb, boolean onClimbable, boolean passenger, boolean gliding, boolean horizontalCollision, double health,
		double maxHealth, double absorption, int food, double saturation, double armor, double toughness,
		double attackDamage, double attackSpeed, double movementSpeed, double entityReach, int attackTicker,
		Map<String, Integer> effects, int selectedSlot, List<ItemDescriptor> inventory, boolean usingItem,
		int useTicks, boolean blocking, Map<String, Double> itemCooldowns, String dimension, boolean creative,
		boolean spectator, boolean screenOpen, int hurtTime, boolean onFire) {

	public static final int OFFHAND = 40;
	public static final int ARMOR_FEET = 36, ARMOR_LEGS = 37, ARMOR_CHEST = 38, ARMOR_HEAD = 39;

	public Vec3d eye() {
		return pos.add(0, eyeHeight, 0);
	}

	public ItemDescriptor slot(int i) {
		return i >= 0 && i < inventory.size() ? inventory.get(i) : ItemDescriptor.EMPTY;
	}

	public ItemDescriptor mainHand() {
		return slot(selectedSlot);
	}

	public ItemDescriptor offHand() {
		return slot(OFFHAND);
	}

	public double effectiveHealth() {
		return health + absorption;
	}

	public double healthFraction() {
		return maxHealth <= 0 ? 1 : Math.min(1, health / maxHealth);
	}

	public boolean hasEffect(String id) {
		return effects.containsKey(id);
	}

	public int effectAmplifier(String id) {
		Integer a = effects.get(id);
		return a == null ? -1 : a;
	}

	public double cooldown(String itemId) {
		Double d = itemCooldowns.get(itemId);
		return d == null ? 0 : d;
	}
}
