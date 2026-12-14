package io.github.waldas1981.mineprism.client.perception;

import io.github.waldas1981.mineprism.core.blocks.BlockKnowledge;
import io.github.waldas1981.mineprism.core.blocks.BlockTraits;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

/**
 * Classifies the default state of every registered block (vanilla and modded) once per world join. Blocks whose
 * measured properties look movement- or damage-relevant but are not in the curated table are reported as
 * "unknown" and get the conservative path cost from {@link BlockKnowledge#pathCost}.
 */
public final class BlockRegistryScan {
	public record Report(int total, int curated, int unknown, int hazardous, int slowing, List<String> unknownSample) {
		public String summary() {
			return "blocks=" + total + " curated=" + curated + " unknown=" + unknown + " hazardous=" + hazardous
					+ " slowing=" + slowing;
		}
	}

	private BlockRegistryScan() {
	}

	public static Report scan(BlockKnowledge knowledge, Level level) {
		int total = 0, curated = 0, unknown = 0, hazardous = 0, slowing = 0;
		List<String> sample = new ArrayList<>();
		BlockPos probe = BlockPos.ZERO;
		for (Block block : BuiltInRegistries.BLOCK) {
			total++;
			BlockKnowledge.Measured m;
			try {
				m = ClientWorldView.measure(block.defaultBlockState(), level, probe);
			} catch (RuntimeException e) {
				// Some modded blocks need real neighbours/block entities to compute shapes: stay conservative.
				unknown++;
				if (sample.size() < 20) sample.add(BuiltInRegistries.BLOCK.getKey(block) + " (shape error)");
				continue;
			}
			BlockTraits t = knowledge.classify(m);
			if (knowledge.isCurated(m.id())) curated++;
			if (t.unknown()) {
				unknown++;
				if (sample.size() < 20) sample.add(m.id());
			}
			if (t.hazardous()) hazardous++;
			if (t.slowFactor() < 1) slowing++;
		}
		return new Report(total, curated, unknown, hazardous, slowing, List.copyOf(sample));
	}
}
