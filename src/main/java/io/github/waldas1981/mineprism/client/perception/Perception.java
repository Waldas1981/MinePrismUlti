package io.github.waldas1981.mineprism.client.perception;

import io.github.waldas1981.mineprism.core.combat.DamageModel;
import io.github.waldas1981.mineprism.core.combat.MeleeRules;
import io.github.waldas1981.mineprism.core.math.Box;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.EntityView;
import io.github.waldas1981.mineprism.core.model.ItemDescriptor;
import io.github.waldas1981.mineprism.core.model.SelfView;
import io.github.waldas1981.mineprism.core.model.Snapshot;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Builds the per-tick {@link Snapshot} from client-side state only. Everything here is information the vanilla
 * client already shows or uses for rendering; nothing is requested from the server.
 */
public final class Perception {
	/** Entities further than this from the player are ignored (bounded per-tick cost). */
	private static final double ENTITY_RANGE = 64.0;
	/** Cached descriptors for unchanged stacks (identity and count/damage) to keep per-tick cost low. */
	private final Map<ItemStack, ItemDescriptor> descCache = new java.util.WeakHashMap<>();

	public Snapshot capture(Minecraft mc, long tick, ClientWorldView world) {
		LocalPlayer p = mc.player;
		ClientLevel level = mc.level;
		SelfView self = self(mc, p);
		List<EntityView> entities = new ArrayList<>();
		AABB area = p.getBoundingBox().inflate(ENTITY_RANGE);
		for (Entity e : level.entitiesForRendering()) {
			if (e == p || e.isRemoved()) continue;
			if (!area.contains(e.position())) continue;
			entities.add(entity(p, e));
		}
		boolean multiplayer = !mc.hasSingleplayerServer();
		return new Snapshot(tick, self, List.copyOf(entities), world, multiplayer, difficulty(level));
	}

	private static DamageModel.Difficulty difficulty(ClientLevel level) {
		Difficulty d = level.getLevelData().getDifficulty();
		return switch (d) {
			case PEACEFUL -> DamageModel.Difficulty.PEACEFUL;
			case EASY -> DamageModel.Difficulty.EASY;
			case HARD -> DamageModel.Difficulty.HARD;
			default -> DamageModel.Difficulty.NORMAL;
		};
	}

	private ItemDescriptor describe(ItemStack s) {
		if (s.isEmpty()) return ItemDescriptor.EMPTY;
		ItemDescriptor d = descCache.get(s);
		if (d == null || d.count() != s.getCount() || d.damage() != (s.isDamageableItem() ? s.getDamageValue() : 0)) {
			d = ItemDescriptors.describe(s);
			descCache.put(s, d);
		}
		return d;
	}

	private SelfView self(Minecraft mc, LocalPlayer p) {
		Inventory inv = p.getInventory();
		List<ItemDescriptor> items = new ArrayList<>(42);
		int size = Math.min(inv.getContainerSize(), 41);
		for (int i = 0; i < size; i++) items.add(describe(inv.getItem(i)));
		while (items.size() < 42) items.add(ItemDescriptor.EMPTY);

		Map<String, Integer> effects = new HashMap<>();
		for (MobEffectInstance mei : p.getActiveEffects()) {
			effects.put(mei.getEffect().getRegisteredName(), mei.getAmplifier());
		}
		Map<String, Double> cooldowns = new HashMap<>();
		for (int i = 0; i < size; i++) {
			ItemStack s = inv.getItem(i);
			if (!s.isEmpty() && p.getCooldowns().isOnCooldown(s)) {
				cooldowns.put(BuiltInRegistries.ITEM.getKey(s.getItem()).toString(),
						(double) p.getCooldowns().getCooldownPercent(s, 0f));
			}
		}
		double attackSpeed = p.getAttributeValue(Attributes.ATTACK_SPEED);
		// The ticker field is protected; reconstruct it from the public strength scale (s = ticker / delay at a=0).
		double delay = MeleeRules.attackDelayTicks(attackSpeed);
		float s0 = p.getAttackStrengthScale(0f);
		int ticker = s0 >= 1f ? (int) Math.ceil(delay) + 20 : (int) Math.round(s0 * delay);

		Vec3 pos = p.position();
		Vec3 vel = p.getDeltaMovement();
		boolean screenOpen = mc.gui.screen() != null;
		return new SelfView(v(pos), new Vec3d(vel.x, vel.y, vel.z), box(p.getBoundingBox()), p.getEyeHeight(),
				p.getYRot(), p.getXRot(), p.onGround(), p.fallDistance, p.isSprinting(), p.isShiftKeyDown(), p.isInWater(),
				p.isInLava(), inWeb(p), p.onClimbable(), p.isPassenger(), p.isFallFlying(), p.horizontalCollision,
				p.getHealth(), p.getMaxHealth(), p.getAbsorptionAmount(), p.getFoodData().getFoodLevel(),
				p.getFoodData().getSaturationLevel(), p.getArmorValue(), p.getAttributeValue(Attributes.ARMOR_TOUGHNESS),
				p.getAttributeValue(Attributes.ATTACK_DAMAGE), attackSpeed,
				p.getAttributeValue(Attributes.MOVEMENT_SPEED), p.entityInteractionRange(), ticker, effects,
				inv.getSelectedSlot(), items, p.isUsingItem(), p.getTicksUsingItem(), p.isBlocking(), cooldowns,
				dimensionName(p.level()), p.isCreative(), p.isSpectator(), screenOpen, p.hurtTime, p.isOnFire());
	}

	private static String dimensionName(net.minecraft.world.level.Level level) {
		var k = level.dimension();
		if (k == net.minecraft.world.level.Level.OVERWORLD) return "minecraft:overworld";
		if (k == net.minecraft.world.level.Level.NETHER) return "minecraft:the_nether";
		if (k == net.minecraft.world.level.Level.END) return "minecraft:the_end";
		return k.toString();
	}

	/** Feet or body inside a cobweb block (the client-visible cause of {@code makeStuckInBlock}). */
	private static boolean inWeb(LocalPlayer p) {
		var level = p.level();
		var feet = p.blockPosition();
		return isWeb(level.getBlockState(feet)) || isWeb(level.getBlockState(feet.above()));
	}

	private static boolean isWeb(net.minecraft.world.level.block.state.BlockState s) {
		return s.getBlock() instanceof net.minecraft.world.level.block.WebBlock;
	}

	private EntityView entity(LocalPlayer self, Entity e) {
		EntityView.Kind kind = kind(e);
		double health = 0, maxHealth = 0, absorption = 0, armor = 0;
		boolean blocking = false, using = false, sprinting = e.isSprinting(), sneaking = e.isShiftKeyDown();
		int hurt = 0;
		ItemDescriptor main = ItemDescriptor.EMPTY, off = ItemDescriptor.EMPTY;
		if (e instanceof LivingEntity le) {
			health = le.getHealth();
			maxHealth = le.getMaxHealth();
			absorption = le.getAbsorptionAmount();
			// Armour attributes of other entities are not always synced; use the larger of the attribute value and
			// the sum over visible equipment.
			double visible = 0;
			for (EquipmentSlot slot : new EquipmentSlot[] {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
					EquipmentSlot.FEET}) {
				visible += describe(le.getItemBySlot(slot)).armor();
			}
			armor = Math.max(le.getArmorValue(), visible);
			blocking = le.isBlocking();
			using = le.isUsingItem();
			hurt = le.hurtTime;
			main = describe(le.getMainHandItem());
			off = describe(le.getOffhandItem());
		}
		String name = e instanceof Player pl ? pl.getScoreboardName() : e.getName().getString();
		Vec3 m = e.getKnownMovement();
		double yawHead = e instanceof LivingEntity le2 ? le2.yHeadRot : e.getYRot();
		return new EntityView(e.getId(), name, kind, v(e.position()), new Vec3d(m.x, m.y, m.z), box(e.getBoundingBox()),
				e.getEyeHeight(), health, maxHealth, absorption, armor, e.onGround(), sprinting, sneaking, blocking, using,
				hurt, self.isAlliedTo(e), e.isInvisible(), main, off, yawHead, e.getXRot());
	}

	private static EntityView.Kind kind(Entity e) {
		if (e instanceof Player) return EntityView.Kind.PLAYER;
		if (e instanceof EndCrystal) return EntityView.Kind.END_CRYSTAL;
		if (e instanceof PrimedTnt) return EntityView.Kind.TNT;
		if (e instanceof Projectile) return EntityView.Kind.PROJECTILE;
		if (e instanceof ItemEntity) return EntityView.Kind.ITEM;
		if (e instanceof LivingEntity) {
			MobCategory c = e.getType().getCategory();
			if (c == MobCategory.MONSTER) return EntityView.Kind.HOSTILE;
			if (c == MobCategory.CREATURE || c == MobCategory.AMBIENT || c == MobCategory.WATER_AMBIENT
					|| c == MobCategory.WATER_CREATURE || c == MobCategory.UNDERGROUND_WATER_CREATURE
					|| c == MobCategory.AXOLOTLS) {
				return EntityView.Kind.PASSIVE;
			}
			return EntityView.Kind.NEUTRAL;
		}
		return EntityView.Kind.OTHER;
	}

	static Vec3d v(Vec3 p) {
		return new Vec3d(p.x, p.y, p.z);
	}

	static Box box(AABB b) {
		return new Box(b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ);
	}
}
