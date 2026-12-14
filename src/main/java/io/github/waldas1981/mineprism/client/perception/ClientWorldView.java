package io.github.waldas1981.mineprism.client.perception;

import io.github.waldas1981.mineprism.core.blocks.BlockKnowledge;
import io.github.waldas1981.mineprism.core.blocks.BlockTraits;
import io.github.waldas1981.mineprism.core.math.Box;
import io.github.waldas1981.mineprism.core.math.Vec3d;
import io.github.waldas1981.mineprism.core.model.WorldView;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * {@link WorldView} over the client level. Only information the client already has is used (loaded chunks,
 * block states, collision shapes). Traits are cached per {@link BlockState} and refreshed on world change.
 */
public final class ClientWorldView implements WorldView {
	/** Maximum explosion-exposure evaluations per tick; beyond it 1.0 (fully exposed, worst case for safety). */
	private static final int EXPOSURE_BUDGET = 24;

	private final BlockKnowledge knowledge;
	private final Map<BlockState, BlockTraits> cache = new IdentityHashMap<>();
	private ClientLevel level;
	private Entity viewer;
	private boolean allowWater = true, allowWebs = false;
	private int exposureCalls;

	public ClientWorldView(BlockKnowledge knowledge) {
		this.knowledge = knowledge;
	}

	/** Called once per tick before the snapshot is used. */
	public void bind(ClientLevel level, Entity viewer, boolean allowWater, boolean allowWebs) {
		if (this.level != level) cache.clear();
		this.level = level;
		this.viewer = viewer;
		this.allowWater = allowWater;
		this.allowWebs = allowWebs;
		this.exposureCalls = 0;
	}

	public void clear() {
		cache.clear();
		level = null;
		viewer = null;
	}

	public int cachedStates() {
		return cache.size();
	}

	/** Measures the raw properties of a block state; also used by the registry scan. */
	public static BlockKnowledge.Measured measure(BlockState s, Level level, BlockPos pos) {
		Block block = s.getBlock();
		FluidState fluid = s.getFluidState();
		Fluid ft = fluid.getType();
		boolean water = ft == Fluids.WATER || ft == Fluids.FLOWING_WATER;
		boolean lava = ft == Fluids.LAVA || ft == Fluids.FLOWING_LAVA;
		boolean hasCollision = !s.getCollisionShape(level, pos).isEmpty();
		boolean full = hasCollision && s.isCollisionShapeFullBlock(level, pos);
		return new BlockKnowledge.Measured(BuiltInRegistries.BLOCK.getKey(block).toString(), hasCollision, full,
				block.getExplosionResistance(), block.getFriction(), block.getSpeedFactor(), block.getJumpFactor(), water,
				lava, s.canBeReplaced(), s.getDestroySpeed(level, pos), block.builtInRegistryHolder().is(BlockTags.CLIMBABLE),
				block.builtInRegistryHolder().is(BlockTags.FIRE));
	}

	private BlockTraits traits(BlockState s, BlockPos pos) {
		BlockTraits t = cache.get(s);
		if (t == null) {
			t = knowledge.classify(measure(s, level, pos));
			cache.put(s, t);
		}
		return t;
	}

	@Override
	public BlockTraits traitsAt(int x, int y, int z) {
		if (level == null) return BlockTraits.AIR;
		BlockPos pos = new BlockPos(x, y, z);
		return traits(level.getBlockState(pos), pos);
	}

	@Override
	public boolean waterEvaporates(int x, int y, int z) {
		if (level == null) return false;
		return level.environmentAttributes().getValue(EnvironmentAttributes.WATER_EVAPORATES, new BlockPos(x, y, z));
	}

	@Override
	public boolean fluidCanReplace(int x, int y, int z, boolean water) {
		if (level == null) return false;
		BlockState st = level.getBlockState(new BlockPos(x, y, z));
		return !st.isAir() && st.getFluidState().isEmpty() && st.canBeReplaced(water ? Fluids.WATER : Fluids.LAVA);
	}

	@Override
	public boolean fluidWashesAway(int x, int y, int z) {
		if (level == null) return false;
		// FlowingFluid#canHoldAnyFluid (26.3): fluid containers excepted, flow destroys exactly the tagged blocks.
		return level.getBlockState(new BlockPos(x, y, z)).is(BlockTags.WASHED_AWAY_BY_FLUIDS);
	}

	@Override
	public boolean fluidSource(int x, int y, int z) {
		if (level == null) return false;
		FluidState f = level.getFluidState(new BlockPos(x, y, z));
		return !f.isEmpty() && f.isSource();
	}

	@Override
	public boolean isPassable(int x, int y, int z) {
		return traitsAt(x, y, z).passable();
	}

	@Override
	public boolean isStandable(int x, int y, int z) {
		BlockTraits t = traitsAt(x, y, z);
		return t.collision() > 0 && !t.lava() && !t.fire();
	}

	@Override
	public double hazardCost(int x, int y, int z) {
		BlockTraits feet = traitsAt(x, y, z);
		BlockTraits below = traitsAt(x, y - 1, z);
		double c = BlockKnowledge.pathCost(feet, allowWater, allowWebs);
		if (below.damagePerTick() > 0) c += below.lava() ? Double.POSITIVE_INFINITY : 6.0; // magma, cactus edge
		return c;
	}

	@Override
	public boolean isLoaded(int x, int z) {
		if (level == null) return false;
		int y = viewer != null ? viewer.blockPosition().getY() : 64;
		return level.isLoaded(new BlockPos(x, y, z));
	}

	@Override
	public boolean lineOfSight(Vec3d from, Vec3d to) {
		if (level == null) return false;
		HitResult r = level.clip(new ClipContext(vec(from), vec(to), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
				viewer));
		return r.getType() == HitResult.Type.MISS;
	}

	/** Same sampling as vanilla {@code ServerExplosion.getSeenPercent}: a grid over the box, rays to the centre. */
	@Override
	public double exposure(Vec3d center, Box box) {
		if (level == null) return 1.0;
		if (++exposureCalls > EXPOSURE_BUDGET) return 1.0;
		double sx = 1.0 / ((box.maxX() - box.minX()) * 2.0 + 1.0);
		double sy = 1.0 / ((box.maxY() - box.minY()) * 2.0 + 1.0);
		double sz = 1.0 / ((box.maxZ() - box.minZ()) * 2.0 + 1.0);
		double xOff = (1.0 - Math.floor(1.0 / sx) * sx) / 2.0;
		double zOff = (1.0 - Math.floor(1.0 / sz) * sz) / 2.0;
		if (sx < 0 || sy < 0 || sz < 0) return 0;
		int hits = 0, total = 0;
		Vec3 c = vec(center);
		for (double xx = 0; xx <= 1.0; xx += sx) {
			for (double yy = 0; yy <= 1.0; yy += sy) {
				for (double zz = 0; zz <= 1.0; zz += sz) {
					double x = lerp(xx, box.minX(), box.maxX()) + xOff;
					double y = lerp(yy, box.minY(), box.maxY());
					double z = lerp(zz, box.minZ(), box.maxZ()) + zOff;
					HitResult r = level.clip(new ClipContext(new Vec3(x, y, z), c, ClipContext.Block.COLLIDER,
							ClipContext.Fluid.NONE, viewer));
					if (r.getType() == HitResult.Type.MISS) hits++;
					total++;
				}
			}
		}
		return total == 0 ? 0 : (double) hits / total;
	}

	private static double lerp(double t, double a, double b) {
		return a + t * (b - a);
	}

	/**
	 * Vanilla: anchors only set spawn where the {@code RESPAWN_ANCHOR_WORKS} environment attribute is true (the
	 * Nether by default). The client reads the dimension key; custom dimensions are treated like the Overworld.
	 */
	@Override
	public boolean respawnAnchorWorks() {
		return level != null && level.dimension() == Level.NETHER;
	}

	/** Vanilla beds explode in the Nether and the End ({@code BED_RULE}); same dimension-based reading. */
	@Override
	public boolean bedWorks() {
		return level != null && level.dimension() != Level.NETHER && level.dimension() != Level.END;
	}

	@Override
	public int respawnAnchorCharge(int x, int y, int z) {
		if (level == null) return -1;
		BlockState s = level.getBlockState(new BlockPos(x, y, z));
		if (!(s.getBlock() instanceof RespawnAnchorBlock)) return -1;
		return s.getValue(RespawnAnchorBlock.CHARGE);
	}

	@Override
	public double groundBelow(double x, double y, double z, int maxDepth) {
		int bx = (int) Math.floor(x), bz = (int) Math.floor(z), by = (int) Math.floor(y);
		for (int yy = by; yy >= by - maxDepth; yy--) {
			if (isStandable(bx, yy - 1, bz)) return yy;
		}
		return Double.NaN;
	}

	static Vec3 vec(Vec3d v) {
		return new Vec3(v.x(), v.y(), v.z());
	}
}
