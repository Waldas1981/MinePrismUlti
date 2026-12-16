package io.github.waldas1981.mineprism.client.control;

import io.github.waldas1981.mineprism.core.agent.ControlIntent;
import io.github.waldas1981.mineprism.core.inventory.InventoryOp;
import io.github.waldas1981.mineprism.core.nav.Pos;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.AttackRange;
import net.minecraft.world.item.component.PiercingWeapon;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Applies a {@link ControlIntent} through the same client paths a player's input takes: the movement input
 * object, the view rotation, {@code KeyMapping} state for held "use", {@code MultiPlayerGameMode} for attacks,
 * item use and block interaction, and {@code handleContainerInput} for inventory clicks. Every attack and block
 * interaction is re-validated against the real crosshair ray (reach, line of sight) before it is sent.
 */
public final class ActionApplier {
	private final AgentInput input = new AgentInput();
	private final CameraDriver camera = new CameraDriver();
	private boolean frameAim = true;
	private boolean holdingUse;
	private BlockPos destroying;
	private String lastResult = "";

	public String lastResult() {
		return lastResult;
	}

	public CameraDriver camera() {
		return camera;
	}

	/** true: the view moves every frame toward each tick's rotation; false: legacy, set once per tick. */
	public void setFrameAim(boolean on) {
		if (!on && frameAim) camera.forget();
		frameAim = on;
	}

	/** Applies one tick of intent. Must be called on the client thread at the start of the client tick. */
	public void apply(Minecraft mc, ControlIntent intent) {
		LocalPlayer p = mc.player;
		if (p == null || mc.gameMode == null) return;
		if (p.input != input) p.input = input;
		input.set(intent);

		if (intent.rotation() != null) {
			if (frameAim) {
				// This tick's actions below use the rotation already reached; the camera moves toward the new one
				// over the frames of this tick (the decision core gates attacks and placements accordingly).
				camera.beginTick(p, intent.rotation().yaw(), intent.rotation().pitch());
			} else {
				p.setYRot((float) intent.rotation().yaw());
				p.setXRot((float) Math.max(-90, Math.min(90, intent.rotation().pitch())));
			}
		} else if (frameAim) {
			camera.idle(p);
		}
		if (intent.respawn() && p.isDeadOrDying()) {
			p.respawn();
			if (mc.gui.screen() instanceof DeathScreen) mc.gui.setScreen(null);
			lastResult = "respawn requested";
			return;
		}
		if (intent.inventoryOp() != null) applyInventory(mc, p, intent.inventoryOp());

		// Held use (eat, drink, draw bow/crossbow/trident, raise shield): vanilla's handleKeybinds starts and
		// continues using while keyUse is down and releases when it goes up.
		if (intent.holdUse() != holdingUse) {
			mc.options.keyUse.setDown(intent.holdUse());
			holdingUse = intent.holdUse();
		} else if (holdingUse) {
			mc.options.keyUse.setDown(true); // re-assert: screens/focus changes release all keys
		}

		boolean interacted = intent.useOnEntity() && interactUnderCrosshair(mc, p);
		if (interacted) {
			// boarded / used the entity: nothing else this tick
		} else if (intent.useOnBlock() != null) {
			useOnBlock(mc, p, intent.useOnBlock(), intent.useOnFace());
		} else if (intent.useOnFluid() != null) {
			useOnFluid(mc, p, intent.useOnFluid());
		} else if (intent.useOnce()) {
			useItem(mc, p);
		}
		if (intent.attackEntity() >= 0) attackEntity(mc, p, intent.attackEntity());
		if (intent.attackBlock() != null) {
			destroyBlock(mc, p, intent.attackBlock());
		} else if (destroying != null) {
			mc.gameMode.stopDestroyBlock();
			destroying = null;
		}
	}

	/** Releases every input the agent may hold and restores the keyboard input. Safe to call repeatedly. */
	public void release(Minecraft mc) {
		camera.forget();
		input.set(ControlIntent.NEUTRAL);
		if (holdingUse) {
			mc.options.keyUse.setDown(false);
			holdingUse = false;
		}
		LocalPlayer p = mc.player;
		if (p != null) {
			if (p.isUsingItem() && mc.gameMode != null && !mc.options.keyUse.isDown()) mc.gameMode.releaseUsingItem(p);
			if (destroying != null && mc.gameMode != null) mc.gameMode.stopDestroyBlock();
			if (p.input == input) p.input = new KeyboardInput(mc.options);
			p.setSprinting(false);
		}
		destroying = null;
	}

	public boolean installed(Minecraft mc) {
		return mc.player != null && mc.player.input == input;
	}

	// ------------------------------------------------------------------------------------------- inventory

	private void applyInventory(Minecraft mc, LocalPlayer p, InventoryOp op) {
		int menu = p.inventoryMenu.containerId;
		switch (op) {
			case InventoryOp.Select s -> p.getInventory().setSelectedSlot(s.hotbar());
			case InventoryOp.Swap s -> mc.gameMode.handleContainerInput(menu, InventoryOp.menuSlot(s.from()),
					InventoryOp.swapButton(s.hotbarOr40()), ContainerInput.SWAP, p);
			case InventoryOp.QuickMove q -> mc.gameMode.handleContainerInput(menu, InventoryOp.menuSlot(q.from()), 0,
					ContainerInput.QUICK_MOVE, p);
			case InventoryOp.Exchange x -> {
				int a = InventoryOp.menuSlot(x.a()), b = InventoryOp.menuSlot(x.b());
				mc.gameMode.handleContainerInput(menu, a, 0, ContainerInput.PICKUP, p);
				mc.gameMode.handleContainerInput(menu, b, 0, ContainerInput.PICKUP, p);
				mc.gameMode.handleContainerInput(menu, a, 0, ContainerInput.PICKUP, p);
			}
		}
		lastResult = "inventory " + op;
	}

	// ---------------------------------------------------------------------------------------------- combat

	private void attackEntity(Minecraft mc, LocalPlayer p, int id) {
		if (mc.missTime > 0 || p.isHandsBusy() || mc.level == null) return;
		Entity e = mc.level.getEntity(id);
		if (e == null || !e.isAlive()) return;
		ItemStack held = p.getItemInHand(InteractionHand.MAIN_HAND);
		if (p.cannotAttackWithItem(held, 0)) return;
		// Crosshair validation: the view ray must hit the entity's box within reach, before any block.
		Vec3 eye = p.getEyePosition();
		double reach = p.entityInteractionRange();
		Vec3 end = eye.add(p.getViewVector(1f).scale(reach));
		var hit = e.getBoundingBox().clip(eye, end);
		if (hit.isEmpty()) return;
		BlockHitResult block = mc.level.clip(new ClipContext(eye, hit.get(), ClipContext.Block.COLLIDER,
				ClipContext.Fluid.NONE, p));
		if (block.getType() != HitResult.Type.MISS) return;
		AttackRange range = held.get(DataComponents.ATTACK_RANGE);
		if (range != null && !range.isInRange(p, hit.get())) return;
		PiercingWeapon piercing = held.get(DataComponents.PIERCING_WEAPON);
		if (piercing != null) {
			mc.gameMode.piercingAttack(held.getAttackAnimation(), piercing);
			lastResult = "piercing attack";
			return;
		}
		mc.gameMode.attack(p, e);
		p.swing(InteractionHand.MAIN_HAND, held.getAttackAnimation(), false);
		p.connection.send(ServerboundPunchPacket.INSTANCE);
		lastResult = "attack " + e.getName().getString();
	}

	/**
	 * Right-clicks the nearest non-living, pickable entity (boat, minecart...) on the view ray within the entity
	 * interaction range, if no block is in the way, through {@code MultiPlayerGameMode.interact} like a player's
	 * use click on it. Returns true when the interaction succeeded.
	 */
	private boolean interactUnderCrosshair(Minecraft mc, LocalPlayer p) {
		if (p.isHandsBusy() || mc.level == null) return false;
		Vec3 eye = p.getEyePosition();
		Vec3 look = p.getViewVector(1f);
		double reach = p.entityInteractionRange();
		Vec3 end = eye.add(look.scale(reach));
		AABB area = p.getBoundingBox().expandTowards(look.scale(reach)).inflate(1.0);
		Entity best = null;
		Vec3 bestHit = null;
		double bestD = Double.MAX_VALUE;
		for (Entity e : mc.level.getEntities(p, area, x -> !(x instanceof LivingEntity) && x.isPickable())) {
			var hit = e.getBoundingBox().inflate(e.getPickRadius()).clip(eye, end);
			if (hit.isEmpty()) continue;
			double d = eye.distanceToSqr(hit.get());
			if (d < bestD) {
				bestD = d;
				best = e;
				bestHit = hit.get();
			}
		}
		if (best == null) return false;
		BlockHitResult block = mc.level.clip(new ClipContext(eye, bestHit, ClipContext.Block.COLLIDER,
				ClipContext.Fluid.NONE, p));
		if (block.getType() != HitResult.Type.MISS) return false;
		InteractionResult r = mc.gameMode.interact(p, best, new EntityHitResult(best, bestHit), InteractionHand.MAIN_HAND);
		lastResult = "interact " + best.getName().getString() + ": " + r;
		return r instanceof InteractionResult.Success;
	}

	private void useItem(Minecraft mc, LocalPlayer p) {
		if (p.isHandsBusy()) return;
		ItemStack held = p.getItemInHand(InteractionHand.MAIN_HAND);
		if (held.isEmpty()) return;
		InteractionResult r = mc.gameMode.useItem(p, InteractionHand.MAIN_HAND);
		if (r instanceof InteractionResult.Success s && s.swingSource() == InteractionResult.SwingSource.PREDICTED) {
			p.swing(InteractionHand.MAIN_HAND, held.getInteractAnimation(), false);
		}
		lastResult = "use " + r;
	}

	private void useOnBlock(Minecraft mc, LocalPlayer p, Pos pos, int face) {
		if (p.isHandsBusy() || mc.level == null) return;
		BlockPos bp = new BlockPos(pos.x(), pos.y(), pos.z());
		BlockHitResult view = viewRay(mc, p, p.blockInteractionRange());
		// Only interact with the block the crosshair is actually on (as a player would).
		if (view.getType() != HitResult.Type.BLOCK || !view.getBlockPos().equals(bp)) {
			lastResult = "use on " + str(bp) + " skipped: crosshair on "
					+ (view.getType() == HitResult.Type.BLOCK ? str(view.getBlockPos()) + " " + view.getDirection() : "nothing");
			return;
		}
		ItemStack held = p.getItemInHand(InteractionHand.MAIN_HAND);
		InteractionResult r = mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, view);
		if (r instanceof InteractionResult.Success s && s.swingSource() == InteractionResult.SwingSource.PREDICTED) {
			p.swing(InteractionHand.MAIN_HAND, held.getInteractAnimation(), false);
		}
		lastResult = "use on " + str(bp) + " face " + Direction.from3DDataValue(face) + ": " + r;
		// Like vanilla Minecraft.startUseItem: when the block and the item's useOn both pass (buckets do not
		// override useOn; they place from their own view raycast in use()), fall through to using the item.
		if (!(r instanceof InteractionResult.Success) && !(r instanceof InteractionResult.Fail) && !held.isEmpty()) {
			useItem(mc, p);
			lastResult = "use on " + str(bp) + " passed → " + lastResult;
		}
	}

	/**
	 * Picks up a fluid source with the held empty bucket. Vanilla's bucket raycasts with SOURCE_ONLY from the
	 * player's view, so this only fires when that same ray currently ends at the planned source.
	 */
	private void useOnFluid(Minecraft mc, LocalPlayer p, Pos pos) {
		if (p.isHandsBusy() || mc.level == null) return;
		ItemStack held = p.getItemInHand(InteractionHand.MAIN_HAND);
		if (!held.is(net.minecraft.world.item.Items.BUCKET)) return;
		BlockPos bp = new BlockPos(pos.x(), pos.y(), pos.z());
		Vec3 eye = p.getEyePosition();
		Vec3 end = eye.add(p.getViewVector(1f).scale(p.blockInteractionRange()));
		BlockHitResult view = mc.level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE,
				ClipContext.Fluid.SOURCE_ONLY, p));
		if (view.getType() != HitResult.Type.BLOCK || !view.getBlockPos().equals(bp)) {
			lastResult = "pickup " + str(bp) + " not under crosshair";
			return;
		}
		useItem(mc, p);
		lastResult = "pickup " + str(bp) + ": " + lastResult;
	}

	private void destroyBlock(Minecraft mc, LocalPlayer p, Pos pos) {
		BlockPos bp = new BlockPos(pos.x(), pos.y(), pos.z());
		BlockHitResult view = viewRay(mc, p, p.blockInteractionRange());
		if (view.getType() != HitResult.Type.BLOCK || !view.getBlockPos().equals(bp)) {
			if (destroying != null) {
				mc.gameMode.stopDestroyBlock();
				destroying = null;
			}
			return;
		}
		ItemStack held = p.getItemInHand(InteractionHand.MAIN_HAND);
		if (!bp.equals(destroying)) {
			mc.gameMode.startDestroyBlock(bp, view.getDirection());
			destroying = bp;
		} else {
			mc.gameMode.continueDestroyBlock(bp, view.getDirection());
		}
		p.swing(InteractionHand.MAIN_HAND, held.getAttackAnimation(), false);
		lastResult = "breaking " + str(bp);
	}

	private static String str(BlockPos p) {
		return p.getX() + "," + p.getY() + "," + p.getZ();
	}

	private static BlockHitResult viewRay(Minecraft mc, LocalPlayer p, double reach) {
		Vec3 eye = p.getEyePosition();
		Vec3 end = eye.add(p.getViewVector(1f).scale(reach));
		return mc.level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
	}
}
