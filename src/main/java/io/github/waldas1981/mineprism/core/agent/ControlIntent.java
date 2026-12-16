package io.github.waldas1981.mineprism.core.agent;

import io.github.waldas1981.mineprism.core.aim.AimController.Rotation;
import io.github.waldas1981.mineprism.core.inventory.InventoryOp;
import io.github.waldas1981.mineprism.core.nav.Pos;

/**
 * Everything the agent wants the client to do this tick. The Minecraft layer applies it through the same
 * paths a player uses (movement input, view rotation, attack/use through {@code MultiPlayerGameMode}).
 *
 * @param rotation    view rotation to apply this tick, or null to leave the view alone
 * @param attackEntity entity id to attack this tick if the crosshair is on it, or -1
 * @param holdUse     keep the use action active (eat, drink, draw bow, raise shield)
 * @param useOnce     perform a single use action this tick (throw pearl/potion, place crystal via {@code useOn})
 * @param useOnBlock  block to use the held item on (crystal on obsidian, anchor charge), or null
 * @param useOnFace   face index (0=down,1=up,2=north,3=south,4=west,5=east) for {@code useOnBlock}
 * @param attackBlock block to start/continue breaking (cobweb escape), or null
 * @param useOnFluid  fluid source to pick up with the held empty bucket (the crosshair must be on it), or null
 * @param useOnEntity interact (right-click) with the non-living entity under the crosshair, e.g. board a boat; when
 *                    it succeeds, {@code useOnce} is skipped this tick
 */
public record ControlIntent(boolean forward, boolean back, boolean left, boolean right, boolean jump, boolean sneak,
		boolean sprint, Rotation rotation, int attackEntity, boolean holdUse, boolean useOnce, Pos useOnBlock,
		int useOnFace, Pos attackBlock, InventoryOp inventoryOp, boolean respawn, String label, Pos useOnFluid,
		boolean useOnEntity) {

	public static final ControlIntent NEUTRAL = new ControlIntent(false, false, false, false, false, false, false, null,
			-1, false, false, null, 1, null, null, false, "idle", null, false);

	public boolean isNeutral() {
		return !forward && !back && !left && !right && !jump && !sneak && !sprint && rotation == null && attackEntity < 0
				&& !holdUse && !useOnce && useOnBlock == null && attackBlock == null && inventoryOp == null && !respawn
				&& useOnFluid == null && !useOnEntity;
	}

	public static Builder builder() {
		return new Builder();
	}

	/** Mutable builder used by tactics. */
	public static final class Builder {
		public boolean forward, back, left, right, jump, sneak, sprint, holdUse, useOnce, respawn, useOnEntity;
		public Rotation rotation;
		public int attackEntity = -1;
		public Pos useOnBlock, attackBlock, useOnFluid;
		public int useOnFace = 1;
		public InventoryOp inventoryOp;
		public String label = "";

		public Builder label(String l) {
			label = l;
			return this;
		}

		public ControlIntent build() {
			if (forward && back) forward = back = false;
			if (left && right) left = right = false;
			if (sprint && !forward) sprint = false;
			if (sneak) sprint = false;
			return new ControlIntent(forward, back, left, right, jump, sneak, sprint, rotation, attackEntity, holdUse,
					useOnce, useOnBlock, useOnFace, attackBlock, inventoryOp, respawn, label, useOnFluid, useOnEntity);
		}
	}
}
