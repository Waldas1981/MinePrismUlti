package io.github.waldas1981.mineprism.core;

import io.github.waldas1981.mineprism.core.blocks.BlockTraits;
import io.github.waldas1981.mineprism.core.combat.DamageModel;
import io.github.waldas1981.mineprism.core.math.Box;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.EntityView;
import io.github.waldas1981.mineprism.core.model.ItemDescriptor;
import io.github.waldas1981.mineprism.core.model.SelfView;
import io.github.waldas1981.mineprism.core.model.Snapshot;
import io.github.waldas1981.mineprism.core.model.WorldView;
import io.github.waldas1981.mineprism.core.nav.Pos;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Shared test fixtures: a programmable block world and snapshot builders. */
public final class Fixtures {
	private Fixtures() {
	}

	/** Flat world: solid floor at y = 63 (stand at y = 64), plus programmable overrides. */
	public static final class FakeWorld implements WorldView {
		public final Map<Pos, BlockTraits> blocks = new HashMap<>();
		public boolean anchorWorks = false, bedWorks = true;
		public final Map<Pos, Integer> anchors = new HashMap<>();
		public double exposure = 1.0;
		public boolean losBlocked = false;
		/** No default stone floor: only the blocks that were set exist (void below platforms). */
		public boolean voidWorld = false;

		/** Fills a box of cells (inclusive) with the given block. */
		public FakeWorld fill(int x0, int y0, int z0, int x1, int y1, int z1, BlockTraits t) {
			for (int x = x0; x <= x1; x++)
				for (int y = y0; y <= y1; y++)
					for (int z = z0; z <= z1; z++) set(x, y, z, t);
			return this;
		}
		public final java.util.Set<Pos> sources = new java.util.HashSet<>();

		public static BlockTraits solid(String id) {
			return new BlockTraits(id, 2, false, false, false, false, 1, 0, id.contains("obsidian") ? 1200 : 6, false, false,
					false, false, false);
		}

		public static final BlockTraits STONE = solid("minecraft:stone");
		public static final BlockTraits LAVA = new BlockTraits("minecraft:lava", 0, false, false, true, false, 0.5, 4, 100,
				false, false, true, false, false);
		public static final BlockTraits WEB = new BlockTraits("minecraft:cobweb", 0, false, false, false, false, 0.25, 0, 4,
				true, false, false, false, false);

		public static final BlockTraits WATER = new BlockTraits("minecraft:water", 0, false, true, false, false, 0.8, 0, 100,
				true, false, true, false, false);

		public FakeWorld set(int x, int y, int z, BlockTraits t) {
			blocks.put(new Pos(x, y, z), t);
			return this;
		}

		/** Places a fluid source (water or lava traits) and marks it as a source. */
		public FakeWorld source(int x, int y, int z, BlockTraits t) {
			set(x, y, z, t);
			sources.add(new Pos(x, y, z));
			return this;
		}

		public FakeWorld clear(int x, int y, int z) {
			blocks.put(new Pos(x, y, z), BlockTraits.AIR);
			sources.remove(new Pos(x, y, z));
			return this;
		}

		/** Vanilla 26.3: a bucket cannot put water INTO a cobweb (forceSolidOn). Hypothetical rule sets may switch this on. */
		public boolean websFluidReplaceable = false;
		/** Vanilla 26.3: flowing water DOES wash cobwebs away (tag washed_away_by_fluids). Switch off to model servers that change it. */
		public boolean websWashedAway = true;

		@Override
		public boolean fluidWashesAway(int x, int y, int z) {
			BlockTraits t = blocks.get(new Pos(x, y, z));
			if (t == null) return false;
			if (t.id().equals("minecraft:cobweb")) return websWashedAway;
			return io.github.waldas1981.mineprism.core.blocks.BlockKnowledge.washedAwayByFluids(t.id());
		}

		@Override
		public boolean fluidCanReplace(int x, int y, int z, boolean water) {
			BlockTraits t = blocks.get(new Pos(x, y, z));
			if (t == null) return false;
			if (t.id().equals("minecraft:cobweb")) return websFluidReplaceable;
			return t.replaceable() && !t.water() && !t.lava();
		}

		@Override
		public boolean fluidSource(int x, int y, int z) {
			return sources.contains(new Pos(x, y, z));
		}

		@Override
		public BlockTraits traitsAt(int x, int y, int z) {
			BlockTraits t = blocks.get(new Pos(x, y, z));
			if (t != null) return t;
			return y <= 63 && !voidWorld ? STONE : BlockTraits.AIR;
		}

		@Override
		public boolean isPassable(int x, int y, int z) {
			return traitsAt(x, y, z).collision() == 0;
		}

		@Override
		public boolean isStandable(int x, int y, int z) {
			return traitsAt(x, y, z).collision() > 0;
		}

		@Override
		public double hazardCost(int x, int y, int z) {
			BlockTraits t = traitsAt(x, y, z);
			if (t.lava() || t.fire()) return Double.POSITIVE_INFINITY;
			return t.slowFactor() < 1 ? 4 : 0;
		}

		@Override
		public boolean isLoaded(int x, int z) {
			return Math.abs(x) < 200 && Math.abs(z) < 200;
		}

		@Override
		public boolean lineOfSight(Vec3d from, Vec3d to) {
			return !losBlocked;
		}

		@Override
		public double exposure(Vec3d center, Box box) {
			return exposure;
		}

		@Override
		public boolean respawnAnchorWorks() {
			return anchorWorks;
		}

		@Override
		public boolean bedWorks() {
			return bedWorks;
		}

		@Override
		public int respawnAnchorCharge(int x, int y, int z) {
			Integer c = anchors.get(new Pos(x, y, z));
			return c == null ? -1 : c;
		}

		@Override
		public double groundBelow(double x, double y, double z, int maxDepth) {
			int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
			for (int yy = (int) Math.floor(y); yy >= (int) Math.floor(y) - maxDepth; yy--) {
				if (isStandable(bx, yy - 1, bz)) return yy;
			}
			return Double.NaN;
		}
	}

	public static ItemDescriptor sword(String material, double dmg) {
		return ItemDescriptor.builder("minecraft:" + material + "_sword").count(1, 1).durability(0, 1000)
				.tags("minecraft:swords").weapon(dmg, 1.6).build();
	}

	public static ItemDescriptor axe(String material, double dmg) {
		return ItemDescriptor.builder("minecraft:" + material + "_axe").count(1, 1).durability(0, 1000)
				.tags("minecraft:axes").weapon(dmg, 1.0).disablesBlocking(5).build();
	}

	public static final ItemDescriptor WATER_BUCKET = ItemDescriptor.builder("minecraft:water_bucket").count(1, 1).build();
	public static final ItemDescriptor LAVA_BUCKET = ItemDescriptor.builder("minecraft:lava_bucket").count(1, 1).build();
	public static final ItemDescriptor BUCKET = ItemDescriptor.builder("minecraft:bucket").count(1, 16).build();
	public static final ItemDescriptor BLOCKS = ItemDescriptor.builder("minecraft:cobblestone").count(64, 64).block().build();
	public static final ItemDescriptor COBWEBS = ItemDescriptor.builder("minecraft:cobweb").count(8, 64).block().build();
	public static final ItemDescriptor SPLASH_HEAL = ItemDescriptor.builder("minecraft:splash_potion").count(1, 1)
			.throwablePotion().effects(new ItemDescriptor.Effect("minecraft:instant_health", 1, 1)).build();

	public static final ItemDescriptor TOTEM = ItemDescriptor.builder("minecraft:totem_of_undying").count(1, 1).totem()
			.build();
	public static final ItemDescriptor SHIELD = ItemDescriptor.builder("minecraft:shield").count(1, 1).durability(0, 336)
			.shield().equip("offhand").build();
	public static final ItemDescriptor GAPPLE = ItemDescriptor.builder("minecraft:golden_apple").count(8, 64).food(4, 9.6)
			.effects(new ItemDescriptor.Effect("minecraft:regeneration", 1, 100),
					new ItemDescriptor.Effect("minecraft:absorption", 0, 2400))
			.build();
	public static final ItemDescriptor STEAK = ItemDescriptor.builder("minecraft:cooked_beef").count(32, 64).food(8, 12.8)
			.build();

	/** Mutable builder for {@link SelfView}. */
	public static final class SelfBuilder {
		public Vec3d pos = new Vec3d(0.5, 64, 0.5), vel = Vec3d.ZERO;
		public double yaw = 0, pitch = 0, health = 20, maxHealth = 20, absorption = 0, armor = 0, toughness = 0;
		public boolean onGround = true, sprinting = false, inWater, inLava, inWeb, screenOpen, spectator, usingItem, onFire;
		public boolean sneaking, onClimbable, passenger, gliding, horizontalCollision;
		public String dimension = "minecraft:overworld";
		public double fallDistance = 0;
		public int food = 20, attackTicker = 100, selected = 0, useTicks = 0, hurtTime = 0;
		public double attackDamage = 7, attackSpeed = 1.6;
		public List<ItemDescriptor> inv = new ArrayList<>();
		public Map<String, Integer> effects = new HashMap<>();
		public Map<String, Double> cooldowns = new HashMap<>();

		public SelfBuilder() {
			for (int i = 0; i < 42; i++) inv.add(ItemDescriptor.EMPTY);
		}

		public SelfBuilder slot(int i, ItemDescriptor d) {
			inv.set(i, d);
			return this;
		}

		public SelfView build() {
			Box box = Box.ofCenterFeet(pos, 0.6, 1.8);
			return new SelfView(pos, vel, box, 1.62, yaw, pitch, onGround, fallDistance, sprinting, sneaking, inWater, inLava,
					inWeb, onClimbable, passenger, gliding, horizontalCollision, health, maxHealth, absorption, food, 5, armor, toughness, attackDamage,
					attackSpeed, 0.1, 3.0, attackTicker, effects, selected, List.copyOf(inv), usingItem, useTicks, false,
					cooldowns, dimension, false, spectator, screenOpen, hurtTime, onFire);
		}
	}

	public static EntityView player(int id, String name, Vec3d pos, double health) {
		return player(id, name, pos, Vec3d.ZERO, health, 0);
	}

	public static EntityView player(int id, String name, Vec3d pos, Vec3d vel, double health, int hurtTime) {
		return new EntityView(id, name, EntityView.Kind.PLAYER, pos, vel, Box.ofCenterFeet(pos, 0.6, 1.8), 1.62, health, 20,
				0, 10, true, false, false, false, false, hurtTime, false, false, ItemDescriptor.EMPTY, ItemDescriptor.EMPTY,
				180, 0);
	}

	public static Snapshot snapshot(long tick, SelfView self, WorldView w, EntityView... others) {
		return new Snapshot(tick, self, List.of(others), w, false, DamageModel.Difficulty.NORMAL);
	}
}
