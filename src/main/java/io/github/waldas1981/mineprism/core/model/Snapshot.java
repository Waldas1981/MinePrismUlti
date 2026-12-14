package io.github.waldas1981.mineprism.core.model;

import io.github.waldas1981.mineprism.core.combat.DamageModel;
import java.util.List;

/** Everything the agent perceives in one client tick. Built on the client thread; immutable afterwards. */
public record Snapshot(long tick, SelfView self, List<EntityView> entities, WorldView world, boolean multiplayer,
		DamageModel.Difficulty difficulty) {

	public EntityView entity(int id) {
		for (EntityView e : entities) if (e.id() == id) return e;
		return null;
	}
}
